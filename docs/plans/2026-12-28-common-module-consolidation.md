# 提案：低频 `bixi-common-*` 模块的保留 / 合并 / 删除

- 目的：给"14 个 common 模块是不是太多"一个可执行的答案，而不是感觉
- 范围：只评估，**本轮不执行任何合并或删除**
- 数据口径：`bixi-common/*/src/main` 的主源码文件数与行数；"消费者"指 `pom.xml` 里 `<artifactId>` 直接引用该模块的模块，**已排除 `bixi-common-bom` 的版本管理条目**

## 1. 实测

| 模块 | 主源码文件 | 行数 | 直接消费者 | 在 BOM 中 | 自动配置 | 结论 |
| --- | --- | --- | --- | --- | --- | --- |
| `bixi-common-core` | 40 | 2990 | 15 | 是 | 无 | 保留 |
| `bixi-common-security` | 36 | 2460 | 7 | 是 | 是 | 保留 |
| `bixi-common-mq` | 25 | 2497 | 2（upms-biz、workflow-biz） | 是 | 是 | 保留 |
| `bixi-common-mybatis` | 17 | 1432 | 5 | 是 | 是 | 保留 |
| `bixi-common-xss` | 16 | 1046 | 2（upms-biz、generator） | 是 | 是 | 保留 |
| `bixi-common-feign` | 12 | 1013 | 6 | 是 | 是 | 保留 |
| `bixi-common-oss` | 10 | 866 | 1（upms-biz） | 是 | 是 | 保留 |
| `bixi-common-log` | 11 | 803 | 6 | 是 | 是 | 保留 |
| `bixi-common-workflow` | 6 | 523 | 1（workflow-biz） | 是 | 是 | 保留（观察） |
| `bixi-common-datasource` | 9 | 451 | 5 | 是 | 是 | 保留 |
| `bixi-common-swagger` | 5 | 278 | 6 | 是 | 是 | 保留 |
| `bixi-common-ai` | 5 | 236 | 1（ai-biz） | 是 | 是 | 保留（观察） |
| `bixi-common-seata` | 1 | 18 | **0** | **否** | 是（未接入，永不加载） | **保留（能力就绪，默认关闭）** |
| `bixi-common-bom` | 0 | 0 | 1（根 pom import） | — | — | 保留 |

## 2. `bixi-common-seata`：保留为能力就绪模块，默认关闭

**决策（用户 2026-12-28 拍板）**：不删除。它被保留为"分布式事务能力已就绪、产品默认不接入"的模块，按本文 §2.2 的就绪条件维护。

### 2.1 当前事实（保留的前提，必须如实记录）

- **零消费者**：全仓 `grep -rn '<artifactId>bixi-common-seata</artifactId>' --include=pom.xml` 只命中它自己的 `pom.xml` 与 `bixi-common/pom.xml` 的 `<modules>`。因此**当前等价于默认关闭**：没有任何应用类路径上有这个 jar。
- **不在 BOM 里**：`bixi-common/bixi-common-bom/pom.xml` 的 `dependencyManagement` 没有 seata 条目。这是就绪条件之一（见 §2.2 第 ①）。
- **自动配置只在该 jar 进入类路径时生效**：`SeataAutoConfiguration` 通过 `AutoConfiguration.imports` 注册，当前不会被加载；`seata-config.yml` 里 `seata.enabled: true` 也只在模块被依赖时才起作用——这正是 §2.2 第 ② 要修的隐患。
- **`spring-cloud-starter-alibaba-seata` 仍参与 reactor 构建**：只增加构建面，不影响任何应用运行。

### 2.2 就绪条件（满足后才允许接入产品）

| # | 条件 | 现状 | 验收方式 |
| --- | --- | --- | --- |
| ① | 在 `bixi-common-bom` 登记 `bixi-common-seata` 与 `seata.version` | 未登记（`seata.version` 有，模块条目没有） | `grep bixi-common-seata bixi-common/bixi-common-bom/pom.xml` 有命中 |
| ② | 默认关闭：`seata.enabled` 改为 `false`，并给 `SeataAutoConfiguration` 加 `@ConditionalOnProperty(prefix="seata", name="enabled", havingValue="true")` | 当前 `seata.enabled: true`，自动配置无条件 | 引入依赖后启动，日志无 Seata 客户端、`/actuator/health` 不受影响 |
| ③ | 与当前 Spring Boot 3.4 / Spring Cloud 2024 的客户端兼容性实测 | 未验证 | 按官方兼容矩阵升级客户端并留启动日志 |
| ④ | 至少一个跨服务事务用例（cloud 双服务 + TC）通过并留证据 | 无 | `docs/evidence/<scope>/README.md` + `docs/control/EVIDENCE-INDEX.md` 索引行 |

在上表全部打勾之前：**不接入任何部署入口、不在 `bixi-common-bom` 之外引用、不在文档里宣称"支持分布式事务"**。

### 2.3 为什么保留而不是删除

1. 用户的判断优先：Seata 是既有能力资产，删掉等于放弃"分布式事务"这条路，重建成本高于保留成本。
2. 保留成本可控：它不进入任何应用类路径，不改变启动时间、依赖树与体检结果；构建期只多一次 jar 打包。
3. 台账可见：`docs/control/FEATURE-INVENTORY.md` §3「能力就绪模块」已登记它的状态、默认行为与就绪条件，避免"看着有、其实是死代码"的误解。

维护动作：任何关于 Seata 的改动（升级、接入、开关）都必须先更新 §2.2 表格与本条台账，再动代码。

## 3. 两个"只有 1 个消费者"的模块：建议保留，设观察期

`bixi-common-ai`（236 行）与 `bixi-common-workflow`（523 行）都只有一个消费者，看起来是典型的合并候选。不建议现在合并，理由：

1. 它们的作用是**依赖隔离层**：`bixi-common-ai` 承担 Spring AI Alibaba 的版本与自动配置，`bixi-common-workflow` 承担 Flowable 的 `BaseExecutionListener`/`BaseTaskListener`/`WorkflowUtils`。合并进 `bixi-ai-biz` / `bixi-workflow-biz` 后，这两个能力以后想给第二个模块用（例如让 upms 直接使用工作流工具类，当前只通过 `bixi-workflow-api` 的 `@ConditionalOnWorkflowEnabled`），就要再做一次拆分。
2. 两者都带 `AutoConfigurationImportFilter`，属于"可选能力开关"的实现载体；搬进 biz 后自动配置的装配顺序与过滤时机都会变，需要运行级验证，收益（-2 个 jar、-759 行）与风险不成比例。
3. 判断标准写在《编码与文档规范》里：简单、正确、可维护。这两个模块现在**不增加认知负担**（各自职责单一、名字即职责）。

再评估条件：如果 6 个月内 `bixi-common-ai` 与 `bixi-common-workflow` 的消费者仍为 1 个，且期间没有新增使用方，则合并进对应 `*-biz`，同时把 Flowable / Spring AI 依赖下沉到 biz 的 pom 并重新跑双模验收。

## 4. 明确"不要合并"的几个组合

| 组合 | 为什么不做 |
| --- | --- |
| `mq` → `core` | `core` 有 15 个消费者，把 AMQP/可靠投递带进 `core` 等于让 gateway、api、generator 全部传递依赖消息队列 |
| `datasource` → `mybatis` | 两者消费者的集合不同（`datasource` 含 upms-biz/quartz，`mybatis` 含三个 api 模块）；合并会让 `*-api` 传递依赖 Druid |
| `swagger` → `core` | `swagger` 只有 278 行，但 `core` 被 `bixi-gateway` 依赖；合并会把 SpringDoc 带进网关 |
| `log` → `security` | 日志切面与权限模型无关，`auth` 同时依赖两者但依赖方向不同 |
| `oss` → `upms-biz` | `oss` 有独立的 Nacos 配置（`deploy/nacos/bixi-common-oss-dev.yml`、`deploy/native/nacos/bixi-common-oss-prod.yml`）与 S3 兼容语义，未来文件能力可能被其他模块复用 |

## 5. 建议执行顺序

1. **P0（已决策，待落地）**：`bixi-common-seata` 保留，但按 §2.2 补齐"能力就绪"条件——先在 BOM 登记、再把默认值改为关闭并加条件装配。**不做删除**。
2. **P1**：`bixi-common-ai` / `bixi-common-workflow` 设 6 个月观察期，写进 `docs/3_ROADMAP.md`，到期按消费者数量决定合并。
3. **不做**：其余 11 个模块维持现状。模块数量不是问题；问题只有两类——**"有模块但没人用、也没在 BOM 里"**（seata，按 §2 处理）与**"单消费者但承担依赖隔离"**（ai/workflow，观察期处理）。

## 6. 复现命令

```bash
# 每个模块的规模与消费者（消费者已排除 bom）
for d in bixi-common/*/; do m=$(basename "$d"); \
  loc=$(find "$d/src/main" -name '*.java' | xargs wc -l | tail -1 | awk '{print $1}'); \
  users=$(grep -rl "<artifactId>$m</artifactId>" --include=pom.xml . | grep -v "^./$d" | grep -v bixi-common-bom | wc -l); \
  printf '%-24s loc=%-6s consumers=%s\n' "$m" "$loc" "$users"; done

# 确认 seata 仍未登记到 BOM（就绪条件 ① 未满足时为 0）
grep -c 'bixi-common-seata' bixi-common/bixi-common-bom/pom.xml
```
