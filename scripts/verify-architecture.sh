#!/bin/sh

set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cd "$ROOT"

fail_if_matches() {
    message=$1
    shift
    matches=$("$@" || true)
    if [ -n "$matches" ]; then
        printf '%s\n%s\n' "$message" "$matches" >&2
        exit 1
    fi
}

fail_if_matches \
    "Architecture violation: common modules must not depend on business implementation modules." \
    find bixi-common -name pom.xml -type f -exec grep -Hn '<artifactId>bixi-.*-biz</artifactId>' {} +

fail_if_matches \
    "Architecture violation: API contract modules must not depend on business implementations or deployment entries." \
    find bixi-module -path '*-api/pom.xml' -type f -exec grep -EHn \
        '<artifactId>bixi-(.*-biz|single|auth|gateway|generator|monitor|quartz)</artifactId>' {} +

fail_if_matches \
    "Architecture violation: business modules must not depend on deployment entries." \
    find bixi-module -mindepth 2 -maxdepth 2 -name pom.xml -type f -exec grep -EHn \
        '<artifactId>bixi-(single|auth|gateway)</artifactId>' {} +

fail_if_matches \
    "Architecture violation: consumers must use transport-neutral UPMS and workflow contracts, not Feign types." \
    sh -c "find bixi-auth bixi-common bixi-module bixi-single -type f -path '*/src/main/java/*' -name '*.java' -exec grep -EHn 'import com.lotus.bixi.(upms|workflow).api.feign.Remote.*Service;' {} + | grep -Ev '/(upms|workflow)/api/feign/Remote'"

fail_if_matches \
    "Architecture violation: single mode must not use localhost Feign loopback." \
    grep -R -En 'https?://(localhost|127\.0\.0\.1)|127\.0\.0\.1.*server\.port|BASE_URL.*127\.0\.0\.1' \
        bixi-common/bixi-common-feign/src/main/java bixi-single/src/main/java

fail_if_matches \
    "Architecture violation: bixi-single is a composition root and must not duplicate business layers." \
    find bixi-single/src/main/java -type f \( \
        -path '*/controller/*' -o -path '*/service/*' -o -path '*/mapper/*' -o -path '*/entity/*' \
    \) -print

# ---------------------------------------------------------------------------
# P1 补充检查：biz→biz 主依赖、部署入口业务代码、API 层实现、acceptance 影子域
#
# 违规统一写成 `<规则>|<路径>|<细节>`，命中 allowlist 的在报告中单列原因，其余失败。
# ---------------------------------------------------------------------------

TMP_DIR=$(mktemp -d)
trap 'rm -rf "$TMP_DIR"' EXIT HUP INT TERM
VIOLATIONS="$TMP_DIR/violations"
ALLOWLIST="$TMP_DIR/allowlist"
: >"$VIOLATIONS"

# 每条：<规则>|<相对路径>|<原因>。只允许这里列出，新增必须写清为什么不能修。
# 当前为空：acceptance 影子域已改为 @AutoConfiguration 按开关装配，组合根不再引用它。
cat >"$ALLOWLIST" <<'EOF'
EOF

business_modules() {
    for directory in bixi-module/*/; do
        module=$(basename "$directory")
        case "$module" in
            *-api) continue ;;
        esac
        [ -d "$directory/src/main/java" ] || continue
        printf '%s\n' "$module"
    done
}

BIZ_MODULES=$(business_modules)
BIZ_LIST=" $(printf '%s ' $BIZ_MODULES)"

record() {
    printf '%s|%s|%s\n' "$1" "$2" "$3" >>"$VIOLATIONS"
}

# 规则 1：业务实现模块之间只允许 test 作用域依赖，防止共享实现被拆成网状耦合。
for module in $BIZ_MODULES; do
    pom="bixi-module/$module/pom.xml"
    [ -f "$pom" ] || continue
    awk -v self="$module" -v biz="$BIZ_LIST" '
        /<dependencyManagement>/ { management = 1 }
        /<\/dependencyManagement>/ { management = 0 }
        /<dependency>/ { artifact = ""; scope = ""; in_dependency = 1 }
        /<\/dependency>/ {
            if (in_dependency && !management && artifact != "" && artifact != self \
                && index(biz, " " artifact " ") > 0 && scope != "test") {
                printf "biz-to-biz|%s|main-scope dependency on %s (scope=%s)\n", FILENAME, artifact, (scope == "" ? "compile" : scope)
            }
            in_dependency = 0
        }
        in_dependency && /<artifactId>/ {
            line = $0
            sub(/.*<artifactId>/, "", line)
            sub(/<\/artifactId>.*/, "", line)
            artifact = line
        }
        in_dependency && /<scope>/ {
            line = $0
            sub(/.*<scope>/, "", line)
            sub(/<\/scope>.*/, "", line)
            scope = line
        }
    ' "$pom" >>"$VIOLATIONS"
done

# 规则 2：auth/gateway 只是认证与网关入口，不得出现业务分层代码。
for entry in bixi-auth bixi-gateway; do
    [ -d "$entry/src/main/java" ] || continue
    find "$entry/src/main/java" -type f -name '*.java' \( \
        -path '*/controller/*' -o -path '*/mapper/*' -o -path '*/entity/*' \
        -o -path '*/service/impl/*' -o -path '*/repository/*' \
        -o -name '*Mapper.java' -o -name '*ServiceImpl.java' \
        -o -name 'Sys*Service.java' -o -name 'Sys*Controller.java' \
    \) -print | while read -r file; do
        record "entry-business-code" "$file" "认证/网关入口出现业务分层代码"
    done
done

# 规则 3：*-api 只放契约，不得出现实现（Spring 组件、Mapper、ServiceImpl）。
for api in bixi-module/*-api; do
    [ -d "$api/src/main/java" ] || continue
    find "$api/src/main/java" -type f -name '*.java' \( -name '*ServiceImpl.java' -o -name '*Mapper.java' \) \
        -print | while read -r file; do
            record "api-implementation" "$file" "API 契约模块内出现实现类"
        done
    grep -rlE '@(Service|Component|Repository|Controller|RestController|Mapper)([^A-Za-z]|$)' \
        --include='*.java' "$api/src/main/java" 2>/dev/null | while read -r file; do
            record "api-implementation" "$file" "API 契约模块内出现 Spring/MyBatis 组件注解"
        done
done

# 规则 4a：acceptance 影子域只能留在 upms-api（契约）与 upms-biz（实现）内，
# 不得扩散到 auth/gateway/single/common/workflow/ai/generator 等模块。
find . -path '*/src/*/java/com/lotus/bixi/acceptance/*' -name '*.java' \
    -not -path './bixi-module/bixi-upms-api/*' -not -path './bixi-module/bixi-upms-biz/*' \
    -not -path './.git/*' -print | while read -r file; do
        record "acceptance-location" "$file" "acceptance 影子域出现在 upms-api/upms-biz 之外"
    done

# 规则 4b：影子域不得被业务代码引用（组合根的扫描声明见 allowlist）。
find bixi-auth/src/main bixi-gateway/src/main bixi-single/src/main bixi-common bixi-module \
    -type f -path '*/src/main/java/*' -name '*.java' -exec grep -l 'com\.lotus\.bixi\.acceptance' {} + 2>/dev/null \
    | grep -v '/com/lotus/bixi/acceptance/' | while read -r file; do
        record "acceptance-reference" "$file" "主代码引用 acceptance 影子域"
    done

# 规则 4c：影子域与控制器的请求前缀不得重复，否则会遮蔽生产接口。
acceptance_mappings=$(grep -rhoE '@RequestMapping\("[^"]+"\)' \
    bixi-module/bixi-upms-biz/src/main/java/com/lotus/bixi/acceptance/controller 2>/dev/null \
    | sed 's/.*("//; s/")$//' | sort -u)
if [ -n "$acceptance_mappings" ]; then
    production_mappings=$(find bixi-module bixi-auth -type f -path '*/src/main/java/*' -name '*Controller.java' \
        -not -path '*/acceptance/*' -exec grep -hoE '@RequestMapping\("[^"]+"\)' {} + 2>/dev/null \
        | sed 's/.*("//; s/")$//' | sort -u)
    for mapping in $acceptance_mappings; do
        if printf '%s\n' "$production_mappings" | grep -qx -- "$mapping"; then
            record "acceptance-mapping" "acceptance/controller" "请求前缀 $mapping 与生产控制器重复"
        fi
    done
fi

# 过滤 allowlist 并输出报告。allowlist 为空时 `NR == FNR` 会把第一条违规当成白名单吞掉，
# 因此改为在 BEGIN 里显式读取 allowlist（空文件也不会漏报第一条违规）。
awk -F'|' -v allowfile="$ALLOWLIST" '
    BEGIN {
        while ((getline line < allowfile) > 0) {
            if (line == "") continue;
            split(line, parts, "|");
            allowed[parts[1] "|" parts[2]] = parts[3];
        }
    }
    { key = $1 "|" $2; if (key in allowed) { printf "ALLOWED|%s|%s|%s\n", $1, $2, allowed[key] } else { printf "FAILED|%s|%s|%s\n", $1, $2, $3 } }
' "$VIOLATIONS" | sort >"$TMP_DIR/report"

allowed_count=$(grep -c '^ALLOWED|' "$TMP_DIR/report" || true)
failed_count=$(grep -c '^FAILED|' "$TMP_DIR/report" || true)

printf '%s\n' "P1 architecture checks: ${failed_count} violation(s), ${allowed_count} allowlisted."
if [ "$allowed_count" != "0" ]; then
    grep '^ALLOWED|' "$TMP_DIR/report" | while IFS='|' read -r _ rule path reason; do
        printf '  allowlisted [%s] %s\n    原因：%s\n' "$rule" "$path" "$reason"
    done
fi
if [ "$failed_count" != "0" ]; then
    grep '^FAILED|' "$TMP_DIR/report" | while IFS='|' read -r _ rule path detail; do
        printf '  violation [%s] %s\n    细节：%s\n' "$rule" "$path" "$detail" >&2
    done
    printf '%s\n' "Architecture violation: 新增检查未通过，见上方清单。" >&2
    exit 1
fi

printf '%s\n' "Validating Maven reactor graphs for cloud and single profiles."
mvn -q -Pcloud -DskipTests validate
mvn -q -Psingle -DskipTests validate

printf '%s\n' "Architecture checks passed."
