#!/usr/bin/env bash
# Flyway 接管后的可复现验收脚本（S2）。
#
# 用法：
#   scripts/verify-flyway.sh sql              只校验基线 SQL 能否在空库顺序执行（不需要 JVM）
#   scripts/verify-flyway.sh single           single 模式端到端：空库全量 + 二次启动 validate
#   scripts/verify-flyway.sh cloud            cloud 模式端到端：空库全量 + 二次启动 validate
#
# 前置：Docker 24+ 与 Docker Compose v2.24+；端到端模式还要求 `make init-env` 可用的 JDK/Maven。
# 本脚本只操作可丢弃的本地资源，不会连接任何共享数据库。
set -euo pipefail

ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
MODE="${1:-sql}"
MYSQL_IMAGE="${BIXI_FLYWAY_TEST_MYSQL_IMAGE:-mysql:8.4.3}"
CONTAINER="bixi-flyway-verify-$$"
DATABASE=bixi_flyway_verify

fail() { echo "verify-flyway: $*" >&2; exit 1; }
info() { echo "verify-flyway: $*"; }

command -v docker >/dev/null 2>&1 || fail 'docker 不可用，无法执行；本环境未安装 Docker，请在有 Docker 的机器上运行'

mysql_exec() {
    docker exec -i "${CONTAINER}" sh -c "MYSQL_PWD=bixi-verify mysql --protocol=socket -uroot ${DATABASE}" "$@"
}

cleanup() {
    docker rm -f "${CONTAINER}" >/dev/null 2>&1 || true
}

start_mysql() {
    docker run -d --name "${CONTAINER}" \
        -e MYSQL_ROOT_PASSWORD=bixi-verify -e MYSQL_DATABASE="${DATABASE}" \
        "${MYSQL_IMAGE}" >/dev/null
    for _ in $(seq 1 60); do
        if docker exec "${CONTAINER}" sh -c \
            'MYSQL_PWD=bixi-verify mysqladmin ping -h 127.0.0.1 -uroot --silent' >/dev/null 2>&1; then
            return 0
        fi
        sleep 1
    done
    fail '临时 MySQL 未在 60 秒内就绪'
}

apply_baseline() {
    for file in V1__schema.sql V2__seed.sql V3__constraints.sql V4__indexes.sql; do
        info "applying ${file}"
        docker exec -i "${CONTAINER}" sh -c "MYSQL_PWD=bixi-verify mysql --protocol=socket -uroot ${DATABASE}" \
            < "${ROOT}/sql/migrations/${file}"
    done
}

assert_baseline_state() {
    local tables flowable users menus
    tables="$(mysql_exec -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='${DATABASE}'")"
    flowable="$(mysql_exec -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='${DATABASE}' AND (table_name LIKE 'ACT\_%' OR table_name LIKE 'FLW\_%')")"
    users="$(mysql_exec -e "SELECT COUNT(*) FROM sys_user")"
    menus="$(mysql_exec -e "SELECT COUNT(*) FROM sys_menu")"
    info "tables=${tables} flowable=${flowable} sys_user=${users} sys_menu=${menus}"
    [[ "${tables}" == 99 ]] || fail "期望 99 张表，实际 ${tables}"
    [[ "${flowable}" == 32 ]] || fail "期望 32 张 Flowable 引擎表，实际 ${flowable}"
    [[ "${users}" -ge 1 ]] || fail 'V2 未写入 sys_user 种子'
    [[ "${menus}" -ge 1 ]] || fail 'V2 未写入 sys_menu 种子'
}

verify_sql() {
    start_mysql
    apply_baseline
    assert_baseline_state
    info 'sql 模式通过：V1-V4 可在空库顺序执行'
}

compose_mode() {
    local profile="$1" service="$2" volume
    volume="$(grep -E '^name:' "${ROOT}/compose.yaml" | head -1 | awk '{print $2}')_mysql-data"
    info "compose 模式：${profile}，将重建可丢弃卷 ${volume}"
    make -C "${ROOT}" stop >/dev/null 2>&1 || true
    docker volume rm "${volume}" >/dev/null 2>&1 || true
    make -C "${ROOT}" "start-${profile}"

    local first_count
    first_count="$(compose_mysql "SELECT COUNT(*) FROM flyway_schema_history WHERE success=1")"
    [[ "${first_count}" == 4 ]] || fail "首次启动后 flyway_schema_history 成功记录应为 4，实际 ${first_count}"
    compose_mysql "SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank" >&2

    info '重启执行者，验证 validate-on-migrate 与幂等'
    docker compose --env-file "${ROOT}/.env" -f "${ROOT}/compose.yaml" \
        --profile "${profile}" restart "${service}" >/dev/null
    make -C "${ROOT}" "verify-${profile}"

    local second_count
    second_count="$(compose_mysql "SELECT COUNT(*) FROM flyway_schema_history")"
    [[ "${second_count}" == "${first_count}" ]] \
        || fail "二次启动后迁移记录数变化（${first_count} -> ${second_count}），说明有重复执行"
    info "compose 模式 ${profile} 通过：首轮 4 个迁移、二次启动无重复执行"
}

compose_mysql() {
    local query="$1"
    docker compose --env-file "${ROOT}/.env" -f "${ROOT}/compose.yaml" exec -T mysql \
        sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --protocol=socket -uroot "$MYSQL_DATABASE" --batch --skip-column-names -e "$1"' \
        sh "${query}"
}

trap cleanup EXIT

case "${MODE}" in
    sql) verify_sql ;;
    single) compose_mode single single ;;
    cloud) compose_mode cloud upms ;;
    *) fail "未知模式 ${MODE}；支持 sql | single | cloud" ;;
esac
