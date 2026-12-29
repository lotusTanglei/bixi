# 微信模块需求文档（公众号/服务号 + 小程序）

| 项 | 内容 |
| --- | --- |
| 文档编号 | REQ-WX-001 |
| 版本 | v3 草案（待评审） |
| 日期 | 2026-12-29 |
| 角色 | 需求分析师 |
| 基线 | 分支 `trae/agent-993743cf39363b04`，commit `a2e4398` |
| 状态 | 草案；**未改仓库、未建表、未写代码** |
| 相关文档 | [1_ARCHITECTURE.md](file:///workspace/bixi-3orx57zi/docs/1_ARCHITECTURE.md)、[FEATURE-INVENTORY.md](file:///workspace/bixi-3orx57zi/docs/control/FEATURE-INVENTORY.md)、[CHANGE-POLICY.md](file:///workspace/bixi-3orx57zi/docs/control/CHANGE-POLICY.md)、[PROVIDER_CONTRACT.md](file:///workspace/bixi-3orx57zi/docs/notification/PROVIDER_CONTRACT.md)、[3_ROADMAP.md](file:///workspace/bixi-3orx57zi/docs/3_ROADMAP.md) |

---

## 1. 背景

bixi 是 Java 17 + Spring Boot 3 + Vue 3 的企业级脚手架，同一套业务实现同时支撑 cloud（Gateway/Nacos/Feign）与 single（单体）两种部署形态，已具备 UPMS 多租户、RBAC、菜单、审计日志、Quartz、通知中心、工作流与 AI 模块。

微信生态当前的真实状态是：

1. **没有微信业务模块**。`bixi-module` 下只有 upms/ai/workflow/generator/quartz/monitor 六个模块（`bixi-module/` 目录现状）。
2. **只有一个"假"微信渠道**。通知中心的 `NoticeChannel.WECHAT` 实现 [WechatNoticeChannelSender.java](file:///workspace/bixi-3orx57zi/bixi-module/bixi-upms-biz/src/main/java/com/lotus/bixi/upms/notification/WechatNoticeChannelSender.java) 是 provider-neutral 的 JSON HTTP 适配器，向配置的 `endpoint` POST 通用载荷，**不调用微信官方 API**，也不处理 openid 与 access_token。
3. **只有两个孤立字段**。`sys_user.wx_openid` / `sys_user.mini_openid`（[V1__schema.sql#L444-L445](file:///workspace/bixi-3orx57zi/sql/migrations/V1__schema.sql#L444-L445)）没有对应账号表、绑定表、回调入口和 token 管理。
4. **路线图归属明确**。「微信公众号管理」「微信支付收单」被排在第三阶段 A（[3_ROADMAP.md#L83](file:///workspace/bixi-3orx57zi/docs/3_ROADMAP.md#L83)），而第一阶段（租户/权限/审计底座）尚未定版（[3_ROADMAP.md#L34-L38](file:///workspace/bixi-3orx57zi/docs/3_ROADMAP.md#L34-L38)）。

用户已拍板：**公众号/服务号与小程序两条线一起做**。因此本期的核心矛盾不是"做多少功能"，而是**在租户、审计、幂等这三个底座尚未定版的前提下，如何把微信做成一个不返工、可独立启停的可选模块**。

---

## 2. 目标

### 2.1 必须达成的目标

| 编号 | 目标 | 判定方式 |
| --- | --- | --- |
| G1 | 让 bixi 能以多租户方式接入多个公众号/小程序账号，密钥安全可管 | 后台可增删改查账号，AppSecret 永不回显 |
| G2 | 让微信的入站消息与事件成为一个**可验证、可追溯、幂等**的入口 | 重复推送不产生第二条记录；验签失败不落库 |
| G3 | 打通微信身份与 bixi 身份的绑定，使"微信用户"可以变成"系统用户" | openid/unionid 与 `sys_user` 的唯一绑定关系可验证 |
| G4 | 让 bixi 的现有通知能力能真正通过微信送达 | 下发有台账、有状态、有重试、有脱敏错误 |
| G5 | 与 cloud/single 双模一致，模块可独立关闭且关闭后核心系统行为不变 | 双模各自跑通同一套验收脚本；开关关闭时端点 404 |

### 2.2 明确不作为目标（Non-goals）

- 不做微信支付、企业微信、第三方平台代运营、小程序前端工程、图文群发、多客服（见 §3.2，含触发条件）。
- 不把微信能力做成 bixi 启动的硬依赖。
- 不在本期解决 bixi 第一阶段遗留的租户/幂等/私密文件缺陷，只要求微信模块**不扩大**这些缺陷面。

---

## 3. 范围

### 3.1 本期做（In scope）

1. `bixi-wechat-api` / `bixi-wechat-biz` 模块骨架与 cloud/single 双模装配。
2. 微信账号（公众号/服务号 + 小程序）接入与密钥管理。
3. 统一回调入口：验签、AES 解密、去重、异步处理。
4. 入站消息与事件的落库、查询页面、事件分发扩展点。
5. 网页授权（公众号）与 `code2session`（小程序）两条身份链，以及 openid/unionid 绑定。
6. 下行消息：公众号模板消息/订阅通知、小程序订阅消息，含投递台账与重试。
7. 运营工具：自定义菜单管理与发布、带参二维码。
8. 权限、菜单、审计、租户隔离、配置与密钥、双模部署、验收脚本与证据。

### 3.2 本期不做（Out of scope）与触发条件

| 不做项 | 为什么不放在本期 | 重新纳入的触发条件 |
| --- | --- | --- |
| 微信支付（下单/回调/退款/对账） | 必须有真实商户号与 APIv3 证书才能验收，否则只能标"未验证"；会引入订单/退款/对账状态机与资损风险；其依赖的通用幂等仍是路线图"部分完成"项（[3_ROADMAP.md#L118](file:///workspace/bixi-3orx57zi/docs/3_ROADMAP.md#L118) 第 14 项） | ① 提供真实商户号与证书；② 通用幂等底座落地；③ 有隔离环境可跑真实回调与日对账 |
| 企业微信（扫码登录/通讯录/应用消息） | 与自有组织模型冲突（`sys_dept` 是主数据，企微通讯录是另一套），同步方向未定必双写；企微扫码登录属于认证模型变更，按 [CHANGE-POLICY §5.5](file:///workspace/bixi-3orx57zi/docs/control/CHANGE-POLICY.md) 必须先出方案 | ① 明确"以企微为组织主数据"或"仅单向只读同步"；② 登录方案通过架构评审 |
| 第三方平台（代公众号运营） | 需全网发布审核、`component_verify_ticket` 常驻公网回调、代公众号 token 与加解密托管；bixi 是脚手架而非对外 SaaS | 用户要做多客户代运营 SaaS，且具备公网高可用回调能力 |
| 小程序前端工程（uni-app/Taro/原生） | 引入第二套前端技术栈与独立发布链路（开发者工具/审核/体验版），而 `make frontend-ci` 只覆盖 `bixi-ui`；会破坏"双模共用一套前端实现"的验收口径 | 用户提供小程序工程与发布流程，或明确本项目只交付服务端 API |
| 图文群发 / 多客服工作台 | 群发不可撤回且必须接内容安全检测，合规责任在平台方；多客服要实时会话、坐席状态、转接，本质是独立产品 | ① 有内容运营与审核流程；② 有明确坐席/转接需求 |
| 微信 JS-SDK 签名 | 只在需要微信内 H5 页面时才有价值，依赖尚未存在的前端工程 | 小程序前端工程或微信内 H5 页面纳入范围 |
| 粉丝/标签同步到 `sys_user` | 粉丝是"潜在用户"，自动建号会污染用户体系（密码策略、状态、租户配额） | 明确"粉丝自动建号"策略与配额规则 |

**推迟不等于预留接口。** 本期对下列推迟项**零代码、零抽象、零占位**；将来接入时按当时需求重新设计，不承诺为今天的结构留兼容：

- 账号表 `account_type` 只用 `MP` / `MINI` 两个值，不预留 `OA` 之类占位枚举。
- 回调入口只实现本期需要的事件类型，**不建通用分发 SPI**（需要新增类型时改一个方法即可）。
- 下行消息**优先复用**现有通知台账 `sys_notice_delivery_ledger`，不新建"未来可挂支付"的通用模型。
- 前端页面目录固定 `bixi-ui/src/views/wechat/`，小程序端将来独立，不复用该目录。
- 模块开关固定 `BIXI_WECHAT_ENABLED`，不预先派生子开关。
- 支付、企微、第三方平台等推迟项不建任何表、接口、枚举或配置项。

---

## 4. 角色与场景

| 角色 | 场景 | 关键诉求 |
| --- | --- | --- |
| 平台运维（租户管理员） | 在后台录入某个公众号的 AppID/AppSecret/Token/EncodingAESKey，然后去微信后台粘贴回调地址完成校验 | 密钥不泄露、配置错了要能看出错在哪 |
| 租户运营 | 维护公众号菜单、生成带参二维码投放到线下物料 | 发布结果可见、能回滚、扫码来源可追踪 |
| 业务开发（使用脚手架的开发者） | 订阅"用户关注""菜单点击"事件，挂自己的业务逻辑 | 有稳定扩展点，不用改微信模块内部 |
| 终端用户（微信侧） | 扫码关注 / 点击菜单 / 打开网页授权 / 使用小程序 | 5 秒内得到响应，不因后端慢而报错 |
| 系统管理员 | 查看入站事件与下发台账，排查"为什么用户没收到消息" | 有查询、有状态、有脱敏错误分类 |
| AI 客服（进阶） | 用户在公众号发消息，由 AI 模块生成回复 | 异步回复走客服消息，不阻塞被动回复 |

**主场景（本期必须闭环）：**

1. 运维接入账号 → 微信后台校验通过 → 后台看到"已接入"。
2. 用户扫码关注 → 回调验签通过 → 入站记录落库 → 后台可查到该事件。
3. 用户点击菜单打开网页 → 网页授权拿到 openid → 与系统账号绑定 → 后台可见绑定关系。
4. 系统发一条待办通知 → 经模板消息/订阅消息下发 → 台账显示 `SENT` 或明确 `FAILED` 原因。

---

## 5. 功能清单与验收标准

标注：**MVP** = 本期必须交付；**进阶** = 本期不承诺，但结构上要留位。编号用于任务拆分与证据对齐。

MVP 数量说明：上一版按"只做公众号"口径为 8 项；本期合并小程序服务端两项后为 **10 项业务 MVP + 5 项工程必备**。工程必备项不产生独立菜单，但缺任何一项都会导致业务 MVP 无法验收。

### 5.1 A 组：账号与接入

| 编号 | 功能 | 级别 | 验收标准 |
| --- | --- | --- | --- |
| WX-01 | 微信账号接入与密钥管理（公众号/服务号、小程序） | MVP | ① 可新增/编辑/停用账号，字段含 `app_id`、`app_secret`、`token`、`encoding_aes_key`、`account_type`、`verified`；② 保存后任何查询接口只返回掩码（如 `abcd****wxyz`），AppSecret 明文不出现在响应、日志、异常、`toString` 中；③ 同租户内 `app_id` 唯一，跨租户可重复；④ 停用账号的回调请求被明确拒绝且不落库；⑤ 无 `wechat_account_view/add/edit/del` 权限的 token 调用接口返回 403；⑥ 每个写操作有 `@SysLog` 记录 |
| WX-02 | access_token / 会话密钥集中管理 | 工程必备（MVP 前置） | ① 同一 `(tenant, app_id)` 全局只持有一个有效 access_token，多实例并发刷新只发生一次（分布式锁）；② 刷新失败不影响回调入站落库；③ token 值不出现在日志与接口响应；④ 有效期余量耗尽前主动刷新，失败有可观测计数 |
| WX-03 | 账号健康检查与状态看板 | 进阶 | ① 可手动触发一次"连通性检查"（拉取账号基本信息）；② 结果（成功/错误码/耗时）可见且有审计；③ 连续失败在列表中标记异常状态 |

### 5.2 B 组：回调与入站

| 编号 | 功能 | 级别 | 验收标准 |
| --- | --- | --- | --- |
| WX-04 | 统一回调入口（验签 + AES 解密） | MVP | ① 微信后台"服务器配置"校验通过：GET 请求按 `signature/timestamp/nonce/echostr` 校验后原样返回 `echostr`；② 明文模式与安全模式（`msg_signature` + AES）都支持；③ 签名错误、时间戳超窗、`nonce` 缺失、正文过大一律拒绝且**不写任何业务数据**；④ 回调请求不携带 bixi token 也能进入，且不被网关 token 校验拦截；⑤ 拒绝时不返回内部异常堆栈与密钥信息 |
| WX-05 | 入站消息与事件落库与去重 | MVP | ① 至少覆盖文本消息、关注、取关、菜单点击、扫码 5 类；② 同一 `MsgId`（事件无 MsgId 时用稳定组合键）重复推送只产生一条记录，重复请求返回与首次一致的响应；③ 并发重复推送不产生第二条（数据库唯一约束兜底）；④ 记录含租户、账号、事件类型、来源 openid、原始报文摘要、处理状态；⑤ 原始报文中的敏感字段（如手机号）按既有脱敏规则处理 |
| WX-06 | 入站事件查询与详情页 | MVP | ① 列表支持租户内按账号、事件类型、时间范围、处理状态分页检索；② 详情展示关键字段但**不含** AppSecret、签名原文、完整加密串；③ 无 `wechat_message_view` 权限返回 403（前后端都拦）；④ 页面具备加载态、空态、错误态，窄屏不横向溢出 |
| WX-07 | 事件分发扩展点 | 进阶 | ① 新增事件类型只需新增处理器，不修改入口代码；② 处理器异常不影响入站记录落库；③ 至少一个真实消费者（如"关注后自动绑定"）跑通 |
| WX-08 | 回调失败补偿 | 进阶 | ① 处理失败的事件进入可重试队列，最多重试 N 次（N 需定）；② 超过上限进入死信并在后台可见；③ 重试不产生重复业务副作用 |

### 5.3 C 组：身份绑定与登录

| 编号 | 功能 | 级别 | 验收标准 |
| --- | --- | --- | --- |
| WX-09 | 网页授权与 openid/unionid 绑定 | MVP | ① 完成 `snsapi_base` 与 `snsapi_userinfo` 两种 scope；② 授权成功后写入绑定表 `(tenant_id, app_id, open_id, union_id?, user_id, bind_source)`，并有唯一约束；③ 同一 openid 重复授权不产生第二条；④ `state` 校验失败或 `code` 重放时失败且不留绑定；⑤ 绑定/解绑写审计（操作者、目标用户、来源）；⑥ 未登录用户走授权时行为明确（跳登录或拒绝，需定） |
| WX-10 | 小程序 `code2session` 登录 | MVP | ① 服务端用一次性 `code` 换取 openid/unionid，并签发 bixi 会话；② 同一 `code` 第二次使用失败；③ `session_key` 不落库、不回传前端、不进日志；④ 未绑定用户按既定策略（拒绝并提示绑定 / 自动建号，需定）行为确定且有测试；⑤ 该登录入口不绕过 `bixi-auth` 的既有签发流程（是否复用需架构确认） |
| WX-11 | UnionID 合并与解绑 | 进阶 | ① 同一 unionid 下多个 openid 可归并到同一 `user_id`；② 解绑后旧 openid 不再能登录；③ 合并/解绑有审计与不可变历史 |
| WX-12 | 扫码登录（带参二维码） | 进阶 | ① 生成带 scene 的临时二维码，前端轮询或 SSE 获取"已扫码/已确认"；② 二维码有效期与失效行为明确；③ 未确认不签发会话 |

### 5.4 D 组：下行消息

| 编号 | 功能 | 级别 | 验收标准 |
| --- | --- | --- | --- |
| WX-13 | 公众号模板消息 / 订阅通知下发 | MVP | ① 统一发送入口接收"收件用户 + 模板标识 + 数据"，返回稳定 `event_id`；② 每条下发在台账中只有一行，状态为 `PENDING/SENT/FAILED/UNKNOWN` 之一；③ 微信返回非 0 `errcode` 记为 `FAILED` 并保留脱敏错误分类（不存原始报文）；④ 收件人必须属于当前租户，跨租户下发按"未找到"拒绝；⑤ 下发写 `@SysLog`（含账号、模板、结果，不含内容明文） |
| WX-14 | 小程序订阅消息下发 | MVP | ① 与 WX-13 共用发送入口与台账，仅渠道/模板不同；② 用户未订阅或订阅已消耗时返回明确业务失败，不伪造成功；③ 模板字段缺失在发送前校验失败，不出站 |
| WX-15 | 客服消息与 AI 自动回复 | 进阶 | ① 用户消息经 AI 模块生成回复，通过客服消息异步下发；② 48 小时窗口外发送失败有明确错误；③ AI 侧沿用所有者/租户隔离规则 |
| WX-16 | 下发台账与重试 | 工程必备（MVP 前置） | ① 最大尝试次数 3 次，并发领取用状态+次数 CAS 保护；② `FAILED`/`UNKNOWN` 可人工按原 `eventId` 重试，`SENT` 拒绝重试；③ 每次状态转换留不可变记录（前后状态、次数、操作者、原因）；④ 台账不含正文、地址、密钥、签名 |

### 5.5 E 组：运营工具

| 编号 | 功能 | 级别 | 验收标准 |
| --- | --- | --- | --- |
| WX-17 | 自定义菜单管理与发布 | MVP | ① 后台维护菜单结构并"发布到微信"，成功/失败原因可见；② 发布前可"拉取线上菜单"做差异对比；③ 发布会写 `@SysLog`（账号、操作者、结果）；④ 无 `wechat_menu_edit` 无法发布；⑤ 菜单结构不合法时在发布前拒绝，不产生半发布状态 |
| WX-18 | 带参二维码生成 | MVP | ① 可按 `(app_id, scene, type)` 生成临时/永久二维码并对同参数幂等；② 返回可访问图片地址，图片经 `bixi-common-oss` 落 `sys_file`；③ 扫码事件能在 WX-06 中按 scene 检索到；④ 图片下载受权限保护；⑤ 永久二维码数量上限触达时有明确错误 |
| WX-19 | 素材 / 临时素材管理 | 进阶 | ① 上传、查询、删除素材；② 与 `sys_file` 的主库关系明确（谁是主、谁引用谁）；③ 上传有类型与大小校验 |
| WX-20 | JS-SDK 签名 | 进阶 | ① 返回 `jsapi_ticket` 派生签名；② ticket 缓存与刷新策略明确；③ 错误配置时返回明确原因 |
| WX-21 | 粉丝与标签同步 | 进阶 | ① 可拉取粉丝列表与标签；② 是否落 `sys_user` 由独立决策决定；③ 同步任务可重入、有执行记录 |

### 5.6 F 组：横切（工程必备）

| 编号 | 功能 | 级别 | 验收标准 |
| --- | --- | --- | --- |
| WX-22 | 配置与密钥管理 | 工程必备 | ① 所有密钥默认空，必须由环境变量或密钥系统注入，纯空白拒绝；② 新增变量在 Compose、Nacos（dev 与 native prod）、single（dev/prod）四处齐备，`make runtime-config-check` 通过；③ 密钥不进 `toString`、日志、错误字段、台账 |
| WX-23 | 审计与可观测 | 工程必备 | ① 所有写操作有 `@SysLog`；② 回调侧写入使用系统主体 + 来源标记，不借用请求线程残留身份；③ 关键计数可查：入站数、验签失败数、下发成功/失败数、token 刷新失败数 |
| WX-24 | 双模装配与部署 | 工程必备 | ① cloud 下作为独立应用启动并接网关路由；② single 下由开关装配，关闭时端点 404 且核心系统无行为变化；③ 两种形态使用同一套 Controller/Service/Mapper/页面 |
| WX-25 | 验收脚本与证据 | 工程必备 | ① 双模各自跑通同一套黑盒验收（验签、去重、权限、租户隔离四类）；② 证据写入 `docs/evidence/<YYYYMMDD>-wechat/README.md`，含命令、退出码、结论、未执行项与原因 |

---

## 6. 数据模型建议

> 仅建议，需架构审计师确认命名与归属。表名建议 `wx_` 前缀（与 `sys_`/`wf_`/`ai_`/`gen_` 的模块前缀风格一致）。所有表必须含 `tenant_id`、`create_by/update_by/create_time/update_time`、`del_flag`、`status`，与现有表口径一致。
>
> **这 7 张表是上限，不是目标。** 按 §12「实现约束（硬）」，每张表都要能回答"现有表为什么不够"：下发台账优先复用 `sys_notice_delivery_ledger` 及其 transition 表，二维码图片走 `sys_file` + OSS。若 §14-Q8 结论为复用，则 `wx_outbound_message` 与 `wx_outbound_transition` 两张表**不建**。

| 表 | 用途 | 关键字段 | 唯一键 / 索引要点 |
| --- | --- | --- | --- |
| `wx_account` | 微信账号（公众号/服务号/小程序） | `account_type(仅 MP / MINI)`、`app_id`、`app_secret_cipher`、`token`、`encoding_aes_key_cipher`、`original_id`、`nick_name`、`verified`、`status` | `uk (tenant_id, app_id)`；`idx (tenant_id, account_type, status)` |
| `wx_user_binding` | 微信身份 ↔ 系统用户 | `account_id`、`open_id`、`union_id`、`user_id`、`bind_source`、`bind_time`、`unbind_time` | `uk (tenant_id, account_id, open_id)`；`idx (tenant_id, user_id)`；`idx (tenant_id, union_id)` |
| `wx_inbound_event` | 入站消息/事件 | `account_id`、`dedup_key`、`msg_type`、`event_type`、`from_open_id`、`payload_digest`、`payload_body`、`process_state`、`error_code`、`received_at` | `uk (tenant_id, account_id, dedup_key)`；`idx (tenant_id, event_type, received_at)`；`idx (tenant_id, process_state)` |
| `wx_outbound_message` | 下行消息与投递状态（复用通知台账时不建） | `account_id`、`event_id`、`msg_kind(TEMPLATE/SUBSCRIBE/CUSTOM)`、`template_key`、`recipient_user_id`、`state`、`attempt_count`、`error_class`、`error_summary`、`sent_at` | `uk (event_id)`；`idx (tenant_id, state)`；`idx (tenant_id, sent_at)` |
| `wx_outbound_transition` | 下行状态流转留痕（复用通知台账时不建） | `event_id`、`from_state`、`to_state`、`attempt_no`、`operator_type`、`operator_id`、`reason`、`created_at` | `idx (event_id, created_at)` |
| `wx_menu` | 菜单版本与发布状态 | `account_id`、`version`、`menu_json`、`publish_state`、`published_at`、`operator_id` | `idx (tenant_id, account_id, version)`；`uk (tenant_id, account_id, active_flag)` 之类的"仅一条生效"约束需评审 |
| `wx_qrcode` | 带参二维码 | `account_id`、`scene`、`qr_type`、`ticket`、`file_id`、`expire_at` | `uk (tenant_id, account_id, scene, qr_type)` |
| `wx_user_binding` | 微信身份 ↔ 系统用户 | `account_id`、`open_id`、`union_id`、`user_id`、`bind_source`、`bind_time`、`unbind_time` | `uk (tenant_id, account_id, open_id)`；`idx (tenant_id, user_id)`；`idx (tenant_id, union_id)` |
| `wx_inbound_event` | 入站消息/事件 | `account_id`、`dedup_key`、`msg_type`、`event_type`、`from_open_id`、`payload_digest`、`payload_body`、`process_state`、`error_code`、`received_at` | `uk (tenant_id, account_id, dedup_key)`；`idx (tenant_id, event_type, received_at)`；`idx (tenant_id, process_state)` |
| `wx_outbound_message` | 下行消息与投递状态 | `account_id`、`event_id`、`msg_kind(TEMPLATE/SUBSCRIBE/CUSTOM)`、`template_key`、`recipient_user_id`、`state`、`attempt_count`、`error_class`、`error_summary`、`sent_at` | `uk (event_id)`；`idx (tenant_id, state)`；`idx (tenant_id, sent_at)` |
| `wx_outbound_transition` | 下行状态流转留痕 | `event_id`、`from_state`、`to_state`、`attempt_no`、`operator_type`、`operator_id`、`reason`、`created_at` | `idx (event_id, created_at)` |
| `wx_menu` | 菜单版本与发布状态 | `account_id`、`version`、`menu_json`、`publish_state`、`published_at`、`operator_id` | `idx (tenant_id, account_id, version)`；`uk (tenant_id, account_id, active_flag)` 之类的"仅一条生效"约束需评审 |
| `wx_qrcode` | 带参二维码 | `account_id`、`scene`、`qr_type`、`ticket`、`file_id`、`expire_at` | `uk (tenant_id, account_id, scene, qr_type)` |

**设计要点（必须遵守）：**

1. `event_id` 与 `dedup_key` 是幂等的唯一抓手，必须由**业务语义**决定（租户 + 账号 + 消息标识），不能由时间戳或随机数决定。
2. 正文类字段（`payload_body`）要设长度上限，且不入台账类表；台账只存摘要。
3. 不要在 `sys_user` 上继续加微信字段；`wx_openid`/`mini_openid` 的处置需单独决策（读兼容 / 迁移 / 废弃），见 §14-Q7。
4. 默认**复用** `sys_notice_delivery_ledger`（含 transition 表）；只有证明其无法承载微信特有的 `errcode` 分类与模板维度时，才新建 `wx_outbound_message`，并在改动包里写明理由。两套状态机并存是最后选项，不是默认（见 §14-Q8）。
5. `wx_account` 需要"按 `app_id` 反查租户"的查询路径，而这条路径发生在租户上下文建立之前（见 §8）。

---

## 7. 权限与菜单

### 7.1 权限串

命名遵循 `<domain>_<resource>_view|add|edit|del` 蛇形约定（见 [AGENTS.md](file:///workspace/bixi-3orx57zi/AGENTS.md)）。建议：

| 权限串 | 用途 | 适用接口 |
| --- | --- | --- |
| `wechat_account_view` | 查看账号列表/详情 | 账号分页、详情、健康检查结果 |
| `wechat_account_add` | 新增账号 | 创建 |
| `wechat_account_edit` | 编辑/停用账号 | 更新、启停 |
| `wechat_account_del` | 删除账号 | 删除 |
| `wechat_message_view` | 查看入站事件与下发记录 | 入站分页/详情、下发台账分页/详情 |
| `wechat_message_retry` | 人工重试下发 | 重试、确认 |
| `wechat_menu_view` | 查看菜单配置与线上菜单 | 菜单查询、拉取线上 |
| `wechat_menu_edit` | 编辑并发布菜单 | 保存、发布 |
| `wechat_qrcode_view` | 查看二维码 | 列表/详情 |
| `wechat_qrcode_add` | 生成二维码 | 生成 |
| `wechat_binding_view` | 查看绑定关系 | 绑定列表 |
| `wechat_binding_del` | 解除绑定 | 解绑 |

**约束**：`check-permission-consistency.mjs` 要求代码中出现的每个 `@HasPermission` / `v-auth` 串都能在种子文件里找到，否则 `make guardrails` 失败。这批权限串必须与菜单/按钮种子同批提交。

### 7.2 菜单与页面

- 顶层目录：`微信管理`，`path=/wechat`，`type=0`（目录）。
- 菜单 ID 建议使用**空闲的 8000 段**（已核对 `V2__seed.sql` 现有 ID：1xxx–9xxx 中 8xxx 全部未占用）。
- 叶子菜单的 `path` 必须落到真实页面文件（`check-menu-pages.mjs` 会校验）：

| 菜单 | path | 页面文件 |
| --- | --- | --- |
| 公众号账号 | `/wechat/account/index` | `bixi-ui/src/views/wechat/account/index.vue` |
| 入站消息 | `/wechat/message/index` | `bixi-ui/src/views/wechat/message/index.vue` |
| 下发记录 | `/wechat/outbound/index` | `bixi-ui/src/views/wechat/outbound/index.vue` |
| 菜单管理 | `/wechat/menu/index` | `bixi-ui/src/views/wechat/menu/index.vue` |
| 二维码 | `/wechat/qrcode/index` | `bixi-ui/src/views/wechat/qrcode/index.vue` |
| 绑定关系 | `/wechat/binding/index` | `bixi-ui/src/views/wechat/binding/index.vue` |

- 前端按钮统一用 `v-auth` 引用 §7.1 的权限串。
- **没有页面就不能建菜单**：WX-02/WX-16/WX-23 这类纯后台能力不建菜单，也不进 FEATURE-INVENTORY §2 台账，只能按 §3「能力就绪模块」登记。

---

## 8. 租户隔离

这是本期**风险最高**的一节，因为微信回调是一个匿名公网入口，天然没有 `TenantContextHolder`。

### 8.1 基本规则

| 规则 | 说明 | 验证方式 |
| --- | --- | --- |
| R1 | 所有微信表带 `tenant_id`，由 `BixiTenantLineInnerInterceptor`（[plugins 目录](file:///workspace/bixi-3orx57zi/bixi-common/bixi-common-mybatis/src/main/java/com/lotus/bixi/common/mybatis/plugins/BixiTenantLineInnerInterceptor.java)）自动追加行条件 | 两租户各有账号与事件，互相查询返回空 |
| R2 | 租户**不能**由请求参数或请求头决定，只能来自登录会话或"app_id 反查" | 篡改 `tenantId` 参数/请求头不改变结果集 |
| R3 | 回调入口建立租户上下文的唯一合法来源是 `app_id` 反查 `wx_account` | 用 A 租户的 app_id 回调，数据只落 A 租户 |
| R4 | 跨租户访问一律按"未找到"处理，不返回"无权限" | 用 B 租户 token 查 A 租户事件 → 404 语义 |
| R5 | 后台查询全部受租户拦截器保护，不做手工拼接租户条件 | 代码审查 + 负向测试 |

### 8.2 必须显式设计的"白名单通道"

`app_id → tenant_id` 的查询发生在租户上下文建立之前，因此**必须有一条绕过租户拦截器的专用查询路径**。设计要求：

1. 只允许查 `wx_account` 一张表，只返回"租户 ID + 账号 ID + 密钥引用"，不返回其他业务数据。
2. 该校验必须发生在任何业务写入之前。
3. 必须限制调用方：只在回调入口的装配层可达，不允许业务 Service 直接调用。
4. 必须配负向测试：伪造/不存在的 `app_id` 不得读出任何租户；停用账号的 `app_id` 必须被拒绝（与 WX-01 验收标准 ④ 对应）。

> 这条通道是本期唯一允许"忽略租户"的入口。如果实现时发现需要第二条，属于架构变更，必须先停下来问（见 [CHANGE-POLICY §5](file:///workspace/bixi-3orx57zi/docs/control/CHANGE-POLICY.md)）。

---

## 9. 回调安全

| 控制项 | 要求 | 验收方式 |
| --- | --- | --- |
| 验签 | 明文模式校验 `signature`；安全模式校验 `msg_signature` 并 AES 解密；算法与官方文档一致 | 错误签名返回 401（或官方约定的失败），不落库 |
| 时间窗 | `timestamp` 超出允许窗口即拒绝，防重放 | 过期/未来时间戳用例失败且不落库 |
| 去重 | 以业务稳定键去重，数据库唯一约束兜底 | 并发重复推送只一条记录 |
| 幂等副作用 | 重复请求返回与首次一致的响应，不重复触发业务 | 连续推送 3 次只产生 1 条业务记录 |
| 网关放行 | 回调路径在 Gateway 不校验 bixi token，但**必须**单独限流 | 无 token 可进；超出频率被拒 |
| 频率限制 | 按 `app_id` 或来源 IP 限流，阈值需定 | 压测下超限返回统一结果 |
| 只写不读 | 回调端点不返回业务数据，只返回协议要求的响应 | 错误请求不会泄露内部结构 |
| 日志脱敏 | 不记录签名原文、密钥、完整报文；异常只记录固定分类 | 日志抽查 + 单元测试断言 |
| 报文大小 | 限制请求体大小（参考通知接收端 1 MiB 的做法） | 超大报文被拒 |
| 失败可观测 | 验签失败、解密失败、去重命中分别计数 | 计数可查（WX-23） |

**网关侧注意**：现有 [BixiRequestGlobalFilter.java](file:///workspace/bixi-3orx57zi/bixi-gateway/src/main/java/com/lotus/bixi/gateway/filter/BixiRequestGlobalFilter.java) 对**所有**请求做 `StripPrefix=1` 路径重写并清洗 `from` 头；现有路由前缀为 `/auth`、`/admin`、`/gen`、`/job`、`/ai`（[bixi-gateway-dev.yml](file:///workspace/bixi-3orx57zi/deploy/nacos/bixi-gateway-dev.yml)）。回调路由必须与这套前缀/重写规则对齐，否则会出现"签名校验通过但请求打不到服务"的假故障。

---

## 10. 配置与密钥

### 10.1 分级

| 级别 | 内容 | 存放位置 |
| --- | --- | --- |
| 代码默认 | 全部密钥默认为空串，功能默认关闭 | `application*.yml` |
| 环境注入 | `BIXI_WECHAT_*`、各账号密钥由部署环境提供 | `.env`（不入库）/ Compose / Nacos / K8s Secret |
| 加密存储 | 若必须落库（多账号场景），AppSecret/EncodingAESKey 用 Jasypt（`pom.xml` 已声明 3.0.5）或等价方案加密后存储 | 数据库 `*_cipher` 字段 |

### 10.2 必须遵守的既有约定

1. 密钥默认空，纯空白值一律拒绝（参照 [PROVIDER_CONTRACT.md#L84](file:///workspace/bixi-3orx57zi/docs/notification/PROVIDER_CONTRACT.md#L84) 对 Webhook 密钥的处理）。
2. 密钥、签名、Authorization 排除在 `toString` 之外，不写入日志、错误字段、台账。
3. 新增配置项必须四处齐备：`compose.yaml`、`deploy/nacos/*-dev.yml`、`deploy/native/nacos/*-prod.yml`、`bixi-single/src/main/resources/application-*.yml`，否则 `make runtime-config-check` 失败。
4. 密钥轮换需可操作：至少说明"换密钥时先停哪个、后改哪个"，不要求本期做自动化轮换。

### 10.3 建议的配置项（命名待评审）

```
wechat.enabled                     模块总开关（默认 false）
wechat.callback.path-prefix        回调路径前缀
wechat.token.refresh-ahead-seconds token 提前刷新秒数
wechat.outbound.max-attempts       下发最大尝试次数（与台账一致）
wechat.inbound.max-body-bytes      回调报文大小上限
wechat.rate-limit.qps              回调限流阈值
```

---

## 11. cloud / single 双模部署

| 关注点 | cloud | single |
| --- | --- | --- |
| 模块形态 | `bixi-module/bixi-wechat-api` + `bixi-wechat-biz`；`bixi-wechat-biz` 内含独立应用入口（参照 `BixiAiApplication` / `WorkflowApplication`） | 同一 `bixi-wechat-biz` 作为 jar 依赖进入 `bixi-single`（参照 `bixi-single/pom.xml` 现有 6 个 biz 依赖） |
| 路由 | 网关新增 `/wechat/**` 前缀路由；回调路径单独放行 + 限流 | 无网关，路径直接可达 |
| 配置 | Nacos `bixi-wechat-biz-dev.yml` + native prod 模板 | `application-dev.yml` / `application-prod.yml` |
| 数据库迁移 | **只有 `bixi-upms` 执行 Flyway**，微信服务不得执行 | 由 `bixi-single` 执行 |
| 装配开关 | 服务在即装配（与 AI 独立服务一致） | `BIXI_WECHAT_ENABLED` 控制，参照 `AI_ENABLED`（[1_ARCHITECTURE.md#L30](file:///workspace/bixi-3orx57zi/docs/1_ARCHITECTURE.md#L30)） |
| 关闭行为 | 不部署即无能力 | 关闭时所有微信 Bean 不装配，端点 404 |
| 一致性要求 | 两种模式共用同一 Controller / Service / Mapper / 前端页面 | 同左 |
| 禁止项 | 不得新增 localhost Feign 回环；不得在入口模块复制业务代码 | 同左 |

**硬约束（来自 [1_ARCHITECTURE.md#L118-L124](file:///workspace/bixi-3orx57zi/docs/1_ARCHITECTURE.md#L118-L124)）：**

- 依赖方向只能是「部署入口 → 业务实现 → API / 公共模块」。
- `bixi-wechat-biz` **不得依赖 `bixi-upms-biz`**（`biz-to-biz` 门禁），要读用户/租户信息只能走 `bixi-upms-api` 的 `api.service` 契约。
- `bixi-wechat-api` 主源码不得出现 `@Service`/`@Mapper`/`ServiceImpl`（`api-implementation` 门禁）。
- `bixi-gateway`、`bixi-auth` 主源码不得出现业务分层代码。

> 推论：本期**大概率需要为 `bixi-upms-api` 新增契约**（如"按 openid 查询/绑定用户"、"租户状态查询"复用）。这是跨模块契约变更，属架构审计范围，也是 §14-Q5 的核心。

---

## 12. 非功能要求

| 类别 | 要求 | 判定方式 |
| --- | --- | --- |
| 性能 | 回调入站接收（验签+落库）P95 ≤ 500ms，保证在微信 5 秒超时内返回 | 压测或计时日志 |
| 性能 | 下发消息接收接口 P95 ≤ 2s（不含微信侧耗时） | 同上 |
| 性能 | 入站/下发列表分页 P95 ≤ 1s（10 万行量级） | 索引验证 + 执行计划 |
| 可用性 | 微信模块不可用不影响核心系统启动与登录 | 关闭开关启动验证 |
| 可用性 | token 刷新失败、微信侧 5xx 不导致回调数据丢失 | 故障注入 |
| 幂等 | 入站按 `dedup_key`、下发按 `event_id` 严格幂等 | 并发用例 |
| 安全 | 密钥不落明文日志/响应；回调验签失败零写入 | 负向用例 |
| 可观测 | 入站数、验签失败数、下发成功/失败数、token 刷新失败数可查 | 指标或统计接口 |
| 兼容性 | 不修改已执行的 `V1`–`V5` 迁移；新结构一律前滚 | `git diff` 不含已执行迁移文件的修改 |
| 可维护性 | 新增事件类型只增处理器；新增账号类型不改回调入口 | 代码审查 |
| **实现约束（硬）** | **简单性优先：最小可用实现；禁止不必要的抽象、设计模式、事件总线、缓存层、微服务拆分；新增依赖/表/接口/配置必须说明"现有能力为什么不够"；不为"以后可能扩展"预留接口、SPI、空实现或占位枚举；优先复用 `bixi-common-*`、现有注解与既有模块** | 改动包逐项说明 + 代码评审；无法说明即视为超范围 |
| 国际化/前端 | 页面文案支持现有 i18n 机制，窄屏可用 | 前端走查 |

> **优先级声明**：上表的「实现约束（硬）」优先于本文档其余所有"建议""可扩展""进阶"表述。出现冲突时以简单性为准，并在改动包里写明取舍。具体执行细则见 `wechat-module-dev-prompt.md` 的「简单性约束（硬）」一节。

> **数量护栏**：单次改动超出「1 张表 + 3 个接口 + 5 个代码文件」时，实现方必须先停下说明必要性再继续。

---

## 13. 依赖与风险

### 13.1 依赖

| 依赖 | 说明 | 当前状态 |
| --- | --- | --- |
| 第一阶段 A（认证/权限/审计定版） | 审计主体、异步身份传递规则 | 未完成 |
| 第一阶段 B（租户隔离/数据权限） | 租户上下文可信来源 | 未完成 |
| 第一阶段 C（幂等、私密文件授权） | 下发幂等、二维码图片授权下载 | 未完成 |
| 通知台账语义（A3/A4） | 下行状态机复用 | 已定义，见 [PROVIDER_CONTRACT.md](file:///workspace/bixi-3orx57zi/docs/notification/PROVIDER_CONTRACT.md) |
| `bixi-common-oss` + `sys_file` | 二维码图片存储 | 已有，私密下载授权不足 |
| 微信资质 | 服务号/小程序认证状态 | **未知，见 §14-Q1** |
| 公网回调 | 域名 + 证书 + 80/443 | **未知，见 §14-Q2** |

### 13.2 风险

| 编号 | 风险 | 影响 | 缓解 |
| --- | --- | --- | --- |
| R1 | 无真实公网回调，验签/菜单发布只能到单元级 | 验收降级为"待验证" | 提前准备域名；否则在证据文档明写未执行项 |
| R2 | 匿名回调是公网写接口 | 数据污染、跨租户写入 | §9 全部控制项 + §8.2 单通道白名单 |
| R3 | `biz-to-biz` 约束导致无法直接读用户 | 设计返工 | 先由架构审计师定 `upms-api` 契约再动手 |
| R4 | 门禁脚本硬编码 `V2__seed.sql` / `V1–V5` | 新增种子与表后 `make guardrails` 直接失败 | 见 §14-Q4，必须先定迁移与种子落位方案 |
| R5 | 通知渠道"每渠道最多一个 Provider"规则 | 与现有 `WECHAT` 渠道冲突 | 见 §14-Q6 |
| R6 | 微信 API 版本差异（模板消息已升级为订阅通知、客服消息 48h 窗口） | 功能定义与实际能力不符 | 以账号资质为准，逐账号确认可用接口 |
| R7 | 与第一阶段并行导致二次返工 | 工期浪费 | 严格限定"不扩大缺陷面"，租户/幂等缺陷不在本模块修复 |

---

## 14. 待确认问题

> 下列问题**不假设已有答案**。每条给出默认建议，供用户确认或否决。

| 编号 | 问题 | 影响 | 默认建议（待确认） |
| --- | --- | --- | --- |
| Q1 | 是否已有**认证服务号**（模板消息、网页授权、客服消息的前提）与**已认证小程序**（订阅消息前提）？ | 决定 MVP 中 WX-13/WX-14/WX-09 是否成立 | 若只有未认证订阅号，则 MVP 收缩为"回调+入站+二维码"，WX-13 降级为进阶 |
| Q2 | 是否有可用的**公网回调入口**（域名/证书/80 或 443/备案）？验收环境怎么暴露？ | 决定"验签通过""菜单发布"能否真实验收 | 若没有，相关验收项一律标"未验证"，不得写成通过 |
| Q3 | 账号矩阵：单租户单账号，还是每租户可配多个公众号 + 多个小程序？ | 决定表结构、回调路由（是否用 path 带 app_id）、后台页面形态 | 每租户可配多个，回调路径带账号标识 |
| Q4 | 新增的建表与菜单/权限种子放在哪：新增 `V6+` 迁移，还是追加进 `V2__seed.sql`？ | 决定能否过 `make guardrails`（三个脚本硬编码 `V2__seed.sql`，`check-schema-docs.mjs` 硬编码 `V1–V5`） | 新增 `V6/V7/V8` + 菜单权限种子单独文件，并**同步扩展三个门禁脚本与 `sql/DATABASE.md` 数字**；不改已执行文件 |
| Q5 | 是否为 `bixi-upms-api` 新增契约（按 openid 查/绑用户）？否则微信模块无法合法读用户 | 决定模块边界能否成立 | 新增最小契约，避免 `biz-to-biz` 违规 |
| Q6 | 现有 `NoticeChannel.WECHAT` 是**替换**默认 Provider，还是**新增**渠道枚举（如 `WECHAT_MP`/`WECHAT_MINI`）？ | 替换要动既有装配；新增是 API 契约变更 | 新增渠道枚举，保留既有 Provider 不动（改动面更小） |
| Q7 | `sys_user.wx_openid` / `mini_openid` 如何处置：读兼容、迁移到绑定表、还是废弃？ | 决定是否要一次性数据迁移 | 迁移到绑定表并保留只读兼容一个版本，之后删除 |
| Q8 | 下行台账是**复用** `sys_notice_delivery_ledger`，还是新建 `wx_outbound_message`？ | 决定是否两套状态机并存 | **复用现有台账**；只有证明无法承载微信 `errcode` 分类/模板维度时才新建，且需说明理由 |
| Q9 | 微信登录是否成为 bixi 的正式登录方式（进 `bixi-auth`）？ | 属认证模型变更，按 [CHANGE-POLICY §5.5](file:///workspace/bixi-3orx57zi/docs/control/CHANGE-POLICY.md) 必须先出方案 | 本期只做"绑定 + 换取会话"，不改 `bixi-auth` 的令牌签发模型 |
| Q10 | 小程序"未绑定用户"策略：拒绝并提示，还是自动建号？ | 涉及用户体系与配额 | 拒绝并提示绑定，避免污染 `sys_user` |
| Q11 | 微信模块是**独立微服务**还是并入 `bixi-upms-biz`？ | 独立服务需新增部署入口/路由/Nacos 配置 | 独立 `bixi-wechat-*` 服务，边界干净 |
| Q12 | 回调限流阈值与报文上限的具体数值？ | 安全与容量 | 限流按 `app_id` 维度，报文上限 1 MiB（对齐通知接收端） |

---

## 15. 里程碑建议

> 只给阶段与退出条件，不给时间估算。

| 里程碑 | 内容 | 退出条件 |
| --- | --- | --- |
| M0 需求定版 | 回答 §14 的 Q1–Q6、Q11；把本文档推进到 v4 | 范围/账号矩阵/迁移方案/模块边界四项有明确结论并留变更记录 |
| M1 骨架与账号 | 模块骨架、双模装配开关、`wx_account`、账号 CRUD 与密钥管理、token 管理 | WX-01/WX-02 验收通过；开关关闭时核心系统行为不变；`make architecture-check` 通过 |
| M2 回调与入站 | 回调入口、验签解密、去重落库、入站查询页 | WX-04/WX-05/WX-06 验收通过；验签失败零写入用例通过 |
| M3 身份绑定 | 网页授权绑定、`code2session`、绑定关系页 | WX-09/WX-10 验收通过；code 重放与 state 校验用例通过 |
| M4 下行与运营 | 下发入口与台账、模板/订阅消息、菜单发布、二维码 | WX-13/WX-14/WX-16/WX-17/WX-18 验收通过；台账状态机与重试用例通过 |
| M5 双模验收与台账 | 双模黑盒验收、证据文档、FEATURE-INVENTORY 推进 | `make verify-cloud` 与 `make verify-single` 均通过；证据文档四段齐全；功能状态按台账口径可判定 |

**里程碑顺序不可调换**：M2 的回调入口若不先把"匿名入口 + 单通道白名单"做对，M3/M4 的绑定与下发全部建立在不安全的基础上。

---

## 16. 变更记录

| 版本 | 日期 | 变更 | 原因 | 影响 |
| --- | --- | --- | --- | --- |
| v1 草案 | 2026-12-29 | 建立微信生态六大范围拆分，推荐"公众号为线、小程序仅服务端"的 8 项 MVP | 首轮需求分析 | — |
| v2 草案 | 2026-12-29 | ① 公众号与小程序合并为本期范围；② 业务 MVP 由 8 项调整为 10 项并新增 5 项工程必备；③ 明确 6 项 out of scope 及触发条件；④ 补充数据模型、租户白名单通道、门禁脚本冲突（Q4）等实现级约束 | 用户拍板"两条线一起做"，并要求本期只产出需求文档与开发提示词 | 公众号相关的 8 项中 6 项保持 MVP；小程序 `code2session` 与订阅消息进入 MVP；小程序前端工程、支付、企微移出范围 |
| v3 草案 | 2026-12-29 | ① 新增 §12「实现约束（硬）」：简单性优先，禁止不必要抽象/设计模式/事件总线/缓存层/微服务拆分，新增项须说明现有能力为什么不够，不为未来预留接口，并给出数量护栏；② §3.2 由"必须预留扩展点"改为"零代码、零抽象、零占位"；③ §6 明确 7 张表是上限，下发台账默认复用 `sys_notice_delivery_ledger`；④ Q8 默认答案由"新建"翻转为"复用"；⑤ `account_type` 去掉 `OA` 占位 | 用户新增硬约束：开发 AI 不得过度复杂化 | 减少 2 张潜在新表；删除"AO 预留"枚举与通用分发 SPI 要求；实现方新增依赖/表/接口/配置时需逐项举证 |

---

## 17. 本文档的边界声明

- 本文档只描述"要做什么、怎么算做完"，**不包含任何实现代码、不包含建表语句、未修改仓库**。
- 本文档中所有关于现有代码的判断均标注了路径或行号；无法确认的事实写"待确认"或以 Q 编号列出，未作推测。
- 下一步：由架构审计师对 §6（数据模型）、§8.2（租户白名单通道）、§11（模块边界）出评审结论；由测试验收工程师确认 §5 的验收标准可执行；再交开发 Agent 按 `wechat-module-dev-prompt.md` 执行。
