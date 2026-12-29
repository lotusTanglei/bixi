# SysLog 同名导入修复验证

基线为 `e7872d8`，修复分支为 `ai/fix-syslog-import`。

`SysLogController` 同时导入日志实体和同名审计注解，导致 UPMS 编译失败。删除日志的方法改用审计注解的完整类名，审计标题仍为「删除操作日志」。

验证环境为 macOS、OpenJDK 17.0.2。

| 命令 | 退出码 | 结果 |
| --- | --- | --- |
| `mvn -B -Pcloud -pl bixi-module/bixi-upms-biz -am -Dtest=SysLogAuditAnnotationTest -Dsurefire.failIfNoSpecifiedTests=false test` | 0 | UPMS 编译成功，3 项审计测试通过 |
| `mvn -B -Psingle -pl bixi-single -am -DskipTests compile` | 0 | UPMS 与 single 入口均编译成功 |
| `make guardrails` | 0 | 静态门禁通过，验收契约测试 14 项通过，1 项运行探针跳过 |

运行环境验收待执行。本次修复通过 Java 编译和审计注解反射测试验证，验收服务未启动。
