# 可复现模板贡献（B1）

作者可以在本地校验贡献目录，不需要启动 Bixi、连接数据库或安装依赖。需要已安装的 Node.js 22；脚本只使用 Node 内置模块，不调用 Maven、包管理器、网络或模板引擎。

```bash
node scripts/validate-template-contribution.mjs examples/template-contribution
node --test scripts/template-contribution.test.mjs
```

成功退出码为 `0`，stdout 是稳定的 JSON 校验结果。同一目录重复校验输出一致。校验失败退出 `1`，stderr 指明字段或文件，stdout 为空；参数错误退出 `2`。诊断中的控制字符被转义。脚本只读文件，不创建输出目录、缓存、ZIP 或半成品，也不执行模板指令。

## 目录与格式

最小示例位于 `examples/template-contribution/`：

```text
contribution.json          作者 sidecar，不传入运行时 Manifest 解析器
manifest.json             现有 TemplateUpdateManifest 格式
LICENSE                   MIT 许可正文
templates/example.java.vm 单个 UTF-8 模板
```

`manifest.json` 仍严格限定四个字段：`schemaVersion`、`revision`、`groupName`、`templates`。每个模板条目仍严格限定 `templateName`、`sourcePath`、`generatorPath`、`sha256`、`size`。不要把许可证、兼容版本等新字段写入 Manifest；现有 Loader 会拒绝未知字段。

`contribution.json` 的字段全部必填，未知字段也会拒绝：

| 字段 | B1 规则 |
| --- | --- |
| `schemaVersion` | 整数 `1` |
| `source.baseUrl` | HTTPS，省略端口或 `443`；不含用户信息、查询、fragment、编码路径；原始主机名与 URL 解析结果一致 |
| `source.allowedHosts` | 1–64 个不重复的精确主机名，忽略大小写；不支持通配符、后缀匹配或端口 |
| `source.revision` | 固定 40 位小写 Git 提交哈希，与 Manifest 的 revision 完全一致 |
| `source.manifestPath` | 包内规范相对路径，示例为 `manifest.json` |
| `source.manifestSha256` | Manifest 原始字节的 64 位小写 SHA-256 |
| `compatibility.bixiVersion` | 与当前根 `pom.xml` 的 `revision` 一致，目前为 `1.0.0` |
| `compatibility.javaVersion` | 与当前根 POM 的 `maven.compiler.release` 一致，目前为数字 `17` |
| `compatibility.templateEngine` | `velocity` |
| `compatibility.templateEngineVersion` | 与当前根 POM 的 `velocity.version` 一致，目前为 `2.4` |
| `license.spdxId` | B1 只接受 `MIT`，不推断其他许可证的法律兼容性 |
| `license.file` | 包内独立许可证文件的规范相对路径 |
| `license.sha256` | 许可证原始字节的 64 位小写 SHA-256 |

兼容字段是精确的作者声明，不支持版本范围或未知版本，也不等于已编译验证。MIT 文件必须有标题、版权声明，以及与仓库 LICENSE 相同的授权和免责声明正文；版权人和年份可以不同。校验器不能证明作者拥有授权权利。

## 作者准备流程

1. 在独立目录准备模板与 MIT 许可，先计算每个模板的原始字节摘要和长度，再填写 Manifest 条目。换行、编码或空白变化也会改变摘要。
2. 从确定的来源提交取得完整 revision，分别写入 Manifest 与 sidecar；不能使用分支、tag、短哈希、`latest` 或版本范围。
3. 定稿 Manifest 后计算其原始字节摘要，填入 sidecar；再计算许可证摘要。sidecar 自身不需要自指摘要。
4. 用上面的 CLI 重复校验，提交时保留这组完全一致的文件。后续修改模板、许可或 Manifest 时重新计算对应摘要。

已有工具即可计算，不需要联网安装：

```bash
git rev-parse HEAD
shasum -a 256 templates/example.java.vm
wc -c < templates/example.java.vm
shasum -a 256 manifest.json
shasum -a 256 LICENSE
```

离线检查验证 revision 的格式和两个文件间的一致性，不能证明远程 Git 提交存在、文件确实属于该提交或 HTTPS 服务器提供了这些字节。示例使用保留的 `.invalid` 域名及本仓库基线 revision，仅作为离线测试夹具，没有发布远程模板，也不是可直接启用的生产来源配置。发布者必须提供不可变来源，并独立核对 revision 与内容；不要为得到哈希而引入提交自指循环。

## 校验边界

- 复用 Loader 的固定 revision、Manifest 摘要、模板摘要与字节数、严格 JSON、UTF-8、名称/路径和数量上限规则。Manifest 最大 64 KiB，模板 1–64 个，每个文件非空且不超过 1 MiB；许可证和 sidecar 各不超过 64 KiB。
- 名称和生成路径长度使用 Java 的 UTF-16 单位，空白判断与 Java 17 `String.isBlank()` 一致。模板名、来源路径和生成路径必须分别唯一。
- 作者目录采用更严格的子集：禁止绝对路径、`..`、重复分隔符、`.` 路径段、符号链接、硬链接、非普通文件以及未声明文件/目录。不得把 README、编辑器临时文件或构建产物塞进待校验包；说明放包目录外。
- 生成路径保留现有 `${...}` 表达式，只检查静态路径边界，不求值、不渲染、不写入输出。运行时仍由现有 `GeneratorOutputPolicy` 校验最终生成路径；离线通过不证明模板渲染安全、产物可编译或完整 CRUD 可运行。
- sidecar 的来源、白名单及摘要是作者声明，不能授权运行环境下载。维护者仍需独立审查，并按[固定来源模板更新](FIXED-SOURCE-UPDATES.md)配置运行环境的受信任主机、固定 revision 和 Manifest 摘要。服务端若调低 `online-max-*`，可能拒绝离线预检通过的大包。

**现有 SHA-256 摘要校验不是数字签名。** 若攻击者同时替换文件与作者提供的摘要，单独运行预检不能辨认来源真伪。HTTPS、独立固定摘要和主机白名单承担各自边界；B1 不增加签名、信任根或发布市场。

## 与现有 Loader 保持一致

运行时 `TemplateUpdatePackageLoader`、`TemplateUpdateManifest` 和装配不变，cloud/single 继续复用同一个 generator 实现。Node 脚本只做只读静态预检，不构造运行时模板包、不安装到数据库、不取代现有 Loader。

脚本固定上述两个 Java 源文件的 SHA-256；源码发生变化时以 `runtimePolicy` 错误关闭预检，要求一起审查预检规则与兼容性测试后再更新指纹，不能直接删除指纹检查。精确依赖版本从当前仓库 POM 读取。

`TemplateContributionCompatibilityTest` 将同一个示例的原始字节交给现有 Loader，使用内存 downloader 证明兼容性，并覆盖 revision、摘要、严格 Manifest、路径、空白和来源主机反例。不执行 HTTP、Spring 启动、数据库操作或 Velocity 渲染。可使用本地 Maven 缓存离线验证：

```bash
mvn -o -Pcloud -pl bixi-module/bixi-generator -am \
  -Dtest=TemplateContributionCompatibilityTest,TemplateUpdatePackageLoaderTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

缺少本地 Maven 依赖时该附加验证会失败，不应去掉 `-o` 来自动联网安装。作者 CLI 与 Node 测试不依赖 Maven。既有 `scripts/generator-acceptance.mjs` 会登录服务并完成导入、同步和生成，属于真实运行验收，本切片不运行它。

## B2 离线渲染与双模编译

在 B1 校验通过后，可以用 acceptance 脚本把同一个本地目录复制到隔离临时目录，验证真实 Velocity 渲染和 Java 17 编译：

```bash
node scripts/template-contribution-acceptance.mjs --mode cloud --offline
node scripts/template-contribution-acceptance.mjs --mode single --offline
```

脚本强制 `--offline`，使用 Maven `-o`，不启动应用、不访问数据库、不联网下载依赖。它先在损坏模板副本上运行 B1 校验，确认正式输出目录仍为空；随后把输入、输出文件的大小和 SHA-256、Maven 命令、Surefire 报告路径写入隔离临时目录的 `acceptance.json`。它检查目标测试类的报告在本次调用后重写、执行数大于零且失败/错误/跳过均为零，不能只凭 Maven 退出码判定。

`OfflineTemplateContributionRenderTest` 使用现有 `TemplateUpdatePackageLoader` 的本地字节映射和生产 `VelocityKit.renderStr`，固定 `packageName`、`packagePath`、`className` 与 `apiPath`，两次渲染必须得到相同源文件字节和摘要；源文件必须有预期包名、record 类和 `name` 字段，不能残留 `${...}` 或 Velocity 指令。它用当前 JDK 的 `JavaCompiler --release 17` 编译到隔离目录，并通过反射读取 record component 和 `name()` 访问器。非法 Java 包名、类名或缺少模型变量在写正式源文件前拒绝。

cloud 与 single 均引用同一个 `com.lotus.bixi.generator.util.VelocityKit`。single 的装配测试只检查组合根和 generator cloud-only 入口的条件元数据，并用相同引擎渲染同一示例；没有启动 Spring、连接数据库或调用 HTTP。通过这些测试只证明离线渲染、Java 17 编译和双模装配，不证明完整 CRUD、HTTP 权限/租户/审计、真实数据库迁移或远程来源可信。

## 后续依赖

B3 若继续处理贡献发布或采纳，需要在此包格式上补齐独立来源审批、实际发布 revision/字节对应关系及许可证权利审查，并复用既有 generator acceptance 证明实际生成和构建结果。当前最小示例只生成一个 DTO，不承诺完整业务、双模启动、数据库迁移或权限/审计产物。本切片没有定义模板市场、自动安装、远程 JAR、热加载或 SDK。
