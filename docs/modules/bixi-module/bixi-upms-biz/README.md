# bixi-upms-biz

UPMS（统一权限管理）业务实现。Controller、Service、Mapper、实体和本地适配器都在本模块中，由 cloud 服务和 `bixi-single` 共同复用；`*-api` 只承载跨模块契约。

## 模块职责

- 用户、角色、菜单、部门、岗位、租户、字典、公共参数、日志和文件管理。
- OAuth 客户端、注册、手机登录、候选人身份/角色、敏感词和系统信息查询。
- 站内通知和 SSE 推送；通知消费者、回执接口以及 Email、Webhook、SMS、WeChat 通道适配器。
- Demo Task 和请假示例业务，以及与 Workflow 的启动、任务通知、结果回传和恢复接口。
- 可靠投递开启后提供 UPMS outbox/inbox/quarantine、幂等和恢复查询；未开启时这些恢复组件不装配。

## 验收资源

`acceptance` 包提供两组可独立验收的分页 CRUD 资源：

- `/dictAggregate`：字典聚合的分页、详情、新增、修改、删除、Excel 导入和导出。
- `/publicParam`：公共参数的分页、详情、新增、修改、删除、Excel 导入和导出。

两组资源都使用 `@HasPermission` 和 `@SysLog`。权限名分别使用 `acceptance_dict_aggregate_*` 与 `acceptance_public_param_*`；导入接口限制文件大小为 5 MB、数据行数为 1000 行，并返回逐行错误信息。

## 双模式适配

- cloud 使用 `RabbitNoticeDelivery` 和 `NoticeConsumer` 连接 RabbitMQ；single 使用进程内的 `LocalNoticeDelivery`，不需要 RabbitMQ。
- `bixi.reliable.enabled=true` 且 Workflow 已启用时，装配请假/Workflow 可靠消息的 outbox/inbox 和恢复组件。cloud 只有在 `bixi.reliable.rabbit.enabled=true` 时使用 Rabbit 传输；single 使用 `LocalDurableTransport`。
- Email、Webhook、SMS、WeChat 通道和第三方回执由 `bixi.notice.*` 配置控制，真实送达仍依赖外部供应商；回执入口使用配置的 HMAC 密钥校验。

## 自助注册开关

`POST /register/user`（`SysRegisterController`）默认**不装配**，即自助注册关闭，请求返回 404。只有显式配置
`register.user=true` 才会注册该 Controller：

- single：环境变量 `REGISTER_USER_ENABLED=true`（映射到 `register.user`）。
- cloud：在 Nacos 公共配置 `application-{profile}.yml` 中设置 `register.user: true` 并重启 UPMS。
- 前端登录页的注册入口由构建变量 `VITE_REGISTER_ENABLE` 控制，默认 `false`，需要同时改为 `true`。

开启后的风险：任何匿名请求都能在默认租户内创建账号，接口没有验证码、没有频率限制，只复用密码强度校验、
租户用户数上限和默认角色。仅在受控网络或配合网关限流/WAF 时临时开启；正式对外注册需要先补齐验证码与限流。

## 关键文件

| 文件 | 说明 |
|------|------|
| `BixiUPMSApplication.java` | cloud 模式 UPMS 启动类 |
| `controller/SysUserController.java` | 用户管理控制器 |
| `controller/SysNoticeController.java` | 通知管理控制器 |
| `acceptance/controller/SysDictController.java` | 字典聚合 CRUD、导入导出 |
| `acceptance/controller/SysPublicParamController.java` | 公共参数 CRUD、导入导出 |
| `mq/RabbitNoticeDelivery.java` | cloud Rabbit 通知投递 |
| `mq/LocalNoticeDelivery.java` | single 进程内通知投递 |
| `service/UpmsRecoveryService.java` | 可靠投递恢复查询与对账 |
| `demo/leave/` | 请假 Workflow 集成和恢复示例 |

## 配置与数据库

- `BIXI_RELIABLE_ENABLED` 默认关闭；cloud 的 Rabbit 适配还需要 `BIXI_RELIABLE_RABBIT_ENABLED=true`。
- 模块表结构、菜单和权限由 Flyway 的 `V1`–`V4` 提供（cloud 由 `bixi-upms` 执行），存量库按[迁移说明](../../../../sql/migrations/README.md)以新的 `V*` 版本前滚，不要重放基线。

## 包路径

`com.lotus.bixi.upms`

## 通知源事件幂等与部门闭包

- 无 `noticeId` 的可信 MQ 通知必须携带 `NoticeMessageDTO.sourceEventId`；消费者按 `tenant_id + source_event_id` 幂等创建通知，唯一键 `uk_sys_notice_source_event` 与 `DuplicateKeyException` 重查保证重试/多实例只产生一条通知（见 `docs/notification/PROVIDER_CONTRACT.md` A5）。
- `sys_dept_relation` 由 `SysDeptServiceImpl.rebuildClosureForCurrentTenant()` 在部门新增、改父级、删除和导入的同一事务内按当前租户重建（含自身行与全部活动祖先链），`DEPT_AND_CHILD` 数据权限依赖该闭包；全新库的闭包数据由 `V2__seed.sql` 播种，存量库以新的 `V*` 版本前滚。
- 用户、角色、部门、岗位的 Excel 导入方法均标注 `@Transactional(rollbackFor = Exception.class)`，校验失败时先标记回滚再返回结构化错误，避免部分写入。
