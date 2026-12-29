# P1 — 安全与架构补口（审计日志 / 短信限流 / 架构门禁）

## 1. 基线

- 分支：`ai/p1-security`（从 `ai/s3-guardrails` 的 `da85d0d` 切出）
- 工作树：开始前干净
- 工具链：`node v22.23.4`、`bash`、`python3`、`git`；**无 `java` / `mvn` / `make` / `docker`**
- 范围：给 4 个敏感写接口补 `@SysLog`；给匿名短信加 IP 与租户全局两个窗口限流；扩展 `scripts/verify-architecture.sh` 增加 4 类边界检查
- 明确不做：不改短信验证码的存储与校验逻辑；不引入新的第三方依赖；不放宽既有权限校验

## 2. 审计日志

| 接口 | 位置 | 标题（动作+资源） |
| --- | --- | --- |
| `DELETE /log` | `SysLogController#removeByIds` | 删除操作日志 |
| `PUT /user/password` | `SysUserController#password` | 修改用户密码 |
| `PUT /user/lock/{username}` | `SysUserController#lockUser` | 锁定用户账号 |
| `PUT /user/unlock/{username}` | `SysUserController#unlockUser` | 解锁用户账号 |

- 锁定/解锁是 `@Inner` 接口（由认证服务在登录失败/解锁时调用），日志切面对匿名与本地调用均做了空值保护：`SysLogUtils#currentActorId` 在无认证时返回 `null`，`getSysLog` 在无 Servlet 请求时退化为 `LOCAL` 记录，因此补注解不会让登录链路抛异常。
- 新增 `bixi-module/bixi-upms-biz/src/test/java/com/lotus/bixi/upms/controller/SysLogAuditAnnotationTest.java`：反射断言四个方法的 `@SysLog` 存在、标题精确匹配，且标题符合 `动作 + 资源` 形态（动词白名单 + 不允许依赖 SpEL `expression`）。

## 3. 匿名短信限流

### 3.1 维度与顺序

`SysMobileService#sendSmsCode(mobile, clientIp)` 的顺序：

1. 手机号格式校验（不变）
2. 短信通道是否配置（不变）
3. **来源 IP 窗口**（新增，仅在能识别可信直连客户端时生效）
4. **租户全局窗口**（新增）
5. 号码级 60 秒冷却（不变）
6. 查用户、异步投递（不变）

第 3、4 步放在号码冷却之前：否则攻击流量可以先把受害号码的 60 秒冷却占满，把「防刷」变成「拒绝服务」。两个窗口各自用单键 Lua 完成「自增 + 首次设置过期 + 比阈值」，单次请求最多两次 Redis 调用，不做跨键脚本（避免 Redis Cluster 的 CROSSSLOT 限制）。

### 3.2 阈值（`bixi.sms.rate-limit.*`）

| 配置键 | 环境变量 | 默认值 | 含义 |
| --- | --- | --- | --- |
| `ip-max-per-window` | `SMS_RATE_LIMIT_IP_MAX` | 10 | 单 IP 窗口内允许次数 |
| `ip-window-seconds` | `SMS_RATE_LIMIT_IP_WINDOW_SECONDS` | 600 | IP 窗口长度 |
| `global-max-per-window` | `SMS_RATE_LIMIT_GLOBAL_MAX` | 300 | 单租户窗口内允许次数 |
| `global-window-seconds` | `SMS_RATE_LIMIT_GLOBAL_WINDOW_SECONDS` | 600 | 全局窗口长度 |
| `honor-forwarded-for` | `SMS_RATE_LIMIT_HONOR_FORWARDED_FOR` | false | 是否信任 `X-Forwarded-For` 最后一跳 |

默认值写进 `SmsRateLimitProperties`，同时落到 `bixi-single` 与 `bixi-upms-biz` 的 `application.yml` 和 `.env.example`，两种部署形态都能用环境变量覆盖。构造函数校验四个阈值必须为正，配错直接启动失败。

### 3.3 IP 维度怎么取地址（关键取舍）

- 默认**只看 TCP 对端地址**，不读任何请求头：允许读 `X-Forwarded-For` 等于把限流键交给调用方，攻击者每次换一个伪造 IP 就能绕过。
- 对端是回环/私网地址时**跳过 IP 维度**：cloud 模式下 UPMS 看到的是网关地址，single 模式经 nginx 反代时看到的是 127.0.0.1，这类地址代表整片用户，按它计数会让第 11 个正常登录被拒。此时只保留租户全局维度兜底。
- 部署在可信网关/反代之后且需要真正的按客户端限流时，打开 `honor-forwarded-for`，取 `X-Forwarded-For` 的**最后一跳**（最近一跳代理追加的地址），并在网关侧剥离调用方自带的值。

### 3.4 失败策略

计数不可用（Redis 异常、脚本返回 `null`）时**拒绝发送**。理由：验证码本身存在 Redis，计数失败说明基础依赖已不可用，放行只会把失败推迟到更贵的短信通道；且拒绝与「号码冷却中」返回同一句「验证码发送过于频繁，请稍后再试」，不泄露号码是否注册。

### 3.5 代码与测试

| 文件 | 变更 |
| --- | --- |
| `bixi-common-core` `CacheConstants` | 新增 `SMS_IP_RATE_LIMIT_KEY`、`SMS_GLOBAL_RATE_LIMIT_KEY`（均按租户隔离） |
| `upms/config/SmsRateLimitProperties` | 新增：阈值、默认值、IP 判定说明 |
| `upms/config/SmsRateLimitConfiguration` | 新增：`@EnableConfigurationProperties` + 限流器 Bean |
| `upms/service/impl/SmsSendRateLimiter` | 新增：两个维度的窗口计数、失败拒绝、阈值校验 |
| `upms/service/SysMobileService` + `impl` | 方法签名加 `clientIp`，在号码冷却前调用限流器 |
| `upms/controller/SysMobileController` | 解析客户端 IP（默认不信任请求头，私网/回环视为代理） |
| `upms/service/impl/SmsMobileServiceImplTest` | 15 处调用点、5 处构造点适配；新增 2 个用例 |
| `upms/service/impl/SmsSendRateLimiterTest` | 新增 8 个用例 |

新增/调整的测试覆盖：窗口内放行、超阈值拒绝、计数不可用与 Redis 异常均拒绝、IP 与全局的键与参数（租户前缀、毫秒窗口）、无法识别客户端时只打全局、非正阈值启动失败，以及「配额拒绝发生在号码冷却与用户查询之前」「配额拒绝与号码冷却返回同一句提示」。

现网兼容性：`scripts/acceptance.mjs` 的短信流程只发 2 条（1 条未注册探针 + 1 条登录码），远低于默认 IP 10 次/10 分钟与全局 300 次/10 分钟，`scripts/acceptance-sms.test.mjs` 静态契约测试通过。

## 4. 架构门禁扩展

`scripts/verify-architecture.sh` 保留原有 6 条检查（common 反向依赖、api 依赖实现、业务模块依赖入口、Feign 类型外泄、single 回环、single 复制业务层），新增 4 类规则，违规统一为 `<规则>|<路径>|<细节>` 并支持显式 allowlist（`<规则>|<路径>|<原因>`）：

| 规则 | 检查 | 现有违规 |
| --- | --- | --- |
| `biz-to-biz` | `bixi-module` 业务实现模块之间只允许 `<scope>test</scope>` 依赖 | 0（唯一一条 `bixi-workflow-biz -> bixi-upms-biz` 是 test 作用域，注释写明只用于跨 owner 集成测试） |
| `entry-business-code` | `bixi-auth`、`bixi-gateway` 主代码不得出现 `controller/mapper/entity/service/impl/repository` 或 `*ServiceImpl`/`Sys*Service`/`Sys*Controller` | 0（`bixi-auth` 的 `endpoint`、`service/LocalTokenManagementService` 属于认证自身的 Token 权威与本地适配器，保留） |
| `api-implementation` | `bixi-module/*-api` 不得出现 `@Service`/`@Component`/`@Repository`/`@Controller`/`@RestController`/`@Mapper` 与 `*ServiceImpl`/`*Mapper` | 0 |
| `acceptance-*` | `com.lotus.bixi.acceptance` 影子域只能存在于 `bixi-upms-api`（契约）与 `bixi-upms-biz`（实现）；主代码不得引用；请求前缀不得与生产控制器重复 | 1 条 allowlist：`BixiUPMSApplication`（组合根必须扫描影子域，否则验收契约应用无法装配） |

当前运行结果：`0 violation(s), 1 allowlisted`。

被检查出的结构性事实（不是新增违规，是之前没有门禁记录）：

1. acceptance 影子域横跨 `bixi-upms-api`（entity/DTO/VO/service 契约，23 个类）与 `bixi-upms-biz`（controller/mapper/service.impl，7 个类），共用 `sys_dict`、`sys_public_param` 两张表。本次把「只能留在这两个模块」固化成规则，防止继续扩散。
2. 组合根 `BixiUPMSApplication` 用 `@ComponentScan`/`@MapperScan` 显式注册影子域，是唯一无法消除的引用（要消除得把 acceptance 改成自动配置或独立部署入口），记入 allowlist 并写明原因。
3. 影子域请求前缀 `/dictAggregate`、`/publicParam` 与生产 `/dict`、`/param` 不冲突——这条原来没有任何脚本保证，现在有。

## 5. 命令与退出码

| 命令 | 退出码 | 结果 |
| --- | --- | --- |
| `sh -n scripts/verify-architecture.sh` | 0 | 语法通过 |
| `PATH=<fake mvn>:… sh scripts/verify-architecture.sh` | 0 | `0 violation(s), 1 allowlisted`（本机无 Maven，用桩 `mvn` 跳过 reactor 校验） |
| `node scripts/check-permission-consistency.mjs` | 0 | S3 门禁未回归 |
| `node scripts/check-menu-pages.mjs` | 0 | 同上 |
| `node scripts/check-schema-docs.mjs` | 0 | 同上 |
| `node scripts/acceptance-controller-contract.test.mjs` | 0 | pass 2 |
| `node scripts/acceptance-sms.test.mjs` | 0 | pass（短信静态契约未被改坏） |
| `node scripts/ops-contract-regression.test.mjs` | 0 | pass |
| `node scripts/test-notice-ui.mjs` / `test-quartz-ui.mjs` | 0 | 未受影响 |
| `node bixi-ui/tests/gen-design-removed.test.mjs` / `frontend-fixes.test.mjs` | 0 | 未受影响 |
| `git diff --check` | 0 | 无空白错误 |

### 5.1 架构门禁反证（每条规则都验证过会失败）

| 制造的问题 | 命中规则 | 退出码 |
| --- | --- | --- |
| 给 `bixi-generator/pom.xml` 加 compile 作用域的 `bixi-ai-biz` | `biz-to-biz`（`main-scope dependency on bixi-ai-biz (scope=compile)`） | 1 |
| 在 `bixi-auth` 下新建 `controller/ProbeController.java` | `entry-business-code` | 1 |
| 在 `bixi-upms-api` 下新建带 `@Service` 的 `ProbeService` | `api-implementation` | 1 |
| 在 `upms/controller/SysDictController` 引入 `com.lotus.bixi.acceptance` | `acceptance-reference` | 1 |
| 把 acceptance 字典控制器映射改成 `/dict` | `acceptance-mapping`（与生产 `/dict` 重复） | 1 |

每次反证后都还原改动并重跑，结果为 `0 violation(s), 1 allowlisted`。

## 6. 未执行项

| 项 | 原因 |
| --- | --- |
| `mvn -pl bixi-module/bixi-upms-biz -am test`（含 3 个新增/改动的测试类） | 环境无 `java`/`mvn`，Java 改动只做了静态复核（括号/import/签名一致性），未经编译 |
| `make architecture-check`（含真实 `mvn validate`） | 无 `make`、无 Maven；静态部分已用桩 `mvn` 跑通 |
| `make verify-cloud` / `verify-single`、短信登录端到端 | 无 `docker`，无法起 MySQL/Redis/Gateway |
| 前端构建与 UI 回归 | 无 `bixi-ui/node_modules` |

可复现命令：

```bash
mvn -pl bixi-module/bixi-upms-biz -am -Dtest='SysMobileServiceImplTest,SmsSendRateLimiterTest,SysLogAuditAnnotationTest' -Dsurefire.failIfNoSpecifiedTests=false test
make architecture-check
make verify-cloud
```

## 7. 已知限制与未完成项

1. **Java 改动未经编译**：本机没有 JDK/Maven，`SysMobileServiceImpl`、控制器、限流器、3 个测试类都只做了人工复核（括号配对、import、构造点与调用点全部改到）。第一次 CI 或本地 `mvn test` 可能暴露编译细节问题，需要优先跑第 6 节第一条命令。
2. **IP 维度在 cloud 默认不生效**：UPMS 看到的是网关私网地址，按设计跳过 IP 维度、只保留租户全局 300 次/10 分钟。要真正按客户端限流，必须在可信网关后打开 `SMS_RATE_LIMIT_HONOR_FORWARDED_FOR=true`，并确认网关会覆盖而不是透传调用方的 `X-Forwarded-For`（gateway 当前没有该剥离逻辑，属于待办）。
3. **全局维度按租户计数**：同一租户被刷时全租户短信一起受限。这是有意的成本兜底，但阈值 300/10 分钟是按「小租户」估的，上线前需要用真实流量校准；大租户可能需要在配置中心按租户覆盖。
4. **计数键无上限清理策略**：每个「IP + 租户」一个键，10 分钟 TTL 自然过期；若 Redis 使用 `maxmemory-policy noeviction` 且遭遇大量伪造来源，仍可能挤占内存。当前先依赖 TTL，未加布隆/布谷鸟过滤。
5. **限流器不是原子多键脚本**：IP 与全局是两次调用，两者之间进程崩溃可能只消耗其中一个计数；对防刷目标可接受，换来的是 Redis Cluster 兼容与可测性。
6. **架构门禁的 allowlist 只按 `<规则>|<路径>` 匹配**：同一文件若在别的规则上违规仍会失败（不会因为进过一次 allowlist 就整文件豁免），新增例外必须写原因并在评审中说明。
7. **acceptance 影子域仍是「第二套业务域」**：本次只固定边界（位置、引用、路径冲突），没有把 23 个契约类与 7 个实现类合并回主域。合并意味着改验收契约与菜单 SQL，属于结构性重构，列为后续项。
8. **`@SysLog` 对 `@Inner` 接口的落库归属**：日志以 `create_by = null`（匿名/服务调用）写入，`service_id` 标明来源。若后续要求「谁触发了锁定」必须能追溯，需要在 auth 侧透传操作者身份，本轮未做。
