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
| `bixi-common-seata` | 1 | 18 | **0** | **否** | 是（永不被加载） | **删除候选（P0）** |
| `bixi-common-bom` | 0 | 0 | 1（根 pom import） | — | — | 保留 |

## 2. 唯一的确定性结论：`bixi-common-seata` 应当删除

证据：

- **零消费者**：全仓 `grep -rn '<artifactId>bixi-common-seata</artifactId>' --include=pom.xml` 只命中它自己的 `pom.xml` 与 `bixi-common/pom.xml` 的 `<modules>`。
- **不在 BOM 里**：`bixi-common/bixi-common-bom/pom.xml` 的 `dependencyManagement` 列出 core/datasource/log/mybatis/oss/security/feign/swagger/xss/mq/ai/workflow，**没有 seata**。也就是说任何模块想用它都必须自己写死版本，实际上等于不可用。
- **自动配置永远不会生效**：`bixi-common-seata/src/main/resources/META-INF/spring/...AutoConfiguration.imports` 声明了 `SeataAutoConfiguration`，但没有人依赖这个 jar，`spring.factories` 机制不会加载它。
- **18 行代码 + 1 份 `seata-config.yml`（内含 `bixi-seata:8091` 地址与 `bixi_tx_group`）**：既不参与运行，也不参与构建产物，纯粹是"文档里看着有分布式事务"的装饰。
- 它把 `spring-cloud-starter-alibaba-seata` 留在 reactor 里参与依赖解析，增加构建面但不提供服务。

删除需要同步的位置（4 处文档 + 2 处 pom）：

| 位置 | 说明 |
| --- | --- |
| `bixi-common/pom.xml:25` | `<module>bixi-common-seata</module>` |
| `bixi-common/bixi-common-seata/` | 整个目录（含 `seata-config.yml`） |
| `README.md:143` | 模块树里标注"Seata 公共配置（可选）" |
| `docs/1_ARCHITECTURE.md:61` | 分层图 |
| `docs/1_ARCHITECTURE.md:99` | 模块职责映射表 |
| `docs/modules/bixi-common/README.md:19`、`docs/modules/bixi-common/bixi-common-seata/README.md` | 模块文档 |

替代建议：若将来真的需要分布式事务，按当时的 Seata 版本与 Spring Boot 3.4 的兼容性重建，并**先在 BOM 里登记版本**；不要保留一个不可用的半成品。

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

1. **P0**：删除 `bixi-common-seata`（+ 同步 6 处文档/pom），`make architecture-check` 与 `make backend-cloud-ci` / `backend-single-ci` 复验。
2. **P1**：`bixi-common-ai` / `bixi-common-workflow` 设 6 个月观察期，写进 `docs/3_ROADMAP.md`，到期按消费者数量决定合并。
3. **不做**：其余 11 个模块维持现状。模块数量不是问题，**"有模块但没人用、也没在 BOM 里"才是问题**，当前只有 seata 属于这一类。

## 6. 复现命令

```bash
# 每个模块的规模与消费者（消费者已排除 bom）
for d in bixi-common/*/; do m=$(basename "$d"); \
  loc=$(find "$d/src/main" -name '*.java' | xargs wc -l | tail -1 | awk '{print $1}'); \
  users=$(grep -rl "<artifactId>$m</artifactId>" --include=pom.xml . | grep -v "^./$d" | grep -v bixi-common-bom | wc -l); \
  printf '%-24s loc=%-6s consumers=%s\n' "$m" "$loc" "$users"; done

# 确认 seata 不在 BOM
grep -c 'bixi-common-seata' bixi-common/bixi-common-bom/pom.xml   # 期望 0
```
