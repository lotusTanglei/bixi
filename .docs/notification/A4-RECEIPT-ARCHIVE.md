# A4 回执分类与台账归档演练

## 回执分类

`NoticeReceiptService` 只接受经过 HMAC 验证、租户匹配且能定位到通知收件人的摘要回执。`NoticeReceiptClassification` 将供应商状态归一为三类：

| 分类 | 归一状态 | 后续动作 |
| --- | --- | --- |
| `REMOTE_CONFIRMED_SUCCESS` | `DELIVERED`、`SUCCESS`、`SUCCEEDED`、`OK` | 记录成功；同一回执重放幂等，不能被晚到失败逆转 |
| `REMOTE_CONFIRMED_FAILURE` | `FAILED`、`FAILURE`、`ERROR`、`BOUNCED`、`REJECTED` | 记录失败；是否重试仍受 A3 台账次数和权限约束 |
| `UNKNOWN` | 空值、未知供应商状态或无法证明远端结果 | 保持未知；只能通过受保护的人工对账入口决定是否重试 |

回执正文、地址、密钥、签名和供应商原始错误不落库。回执签名、过期/重复/租户校验仍由 A2/A3 的既有入口处理；本分类不构成真实供应商送达证据。

## 隔离归档/恢复

`scripts/notice-delivery-archive.mjs` 只处理维护窗口导出的 JSON 摘要，不连接数据库、不启动服务、不删除生产表。输入目录必须有：

- `ledger.json`：台账摘要，包含稳定 `eventId` 和状态；
- `transitions.json`：不可变状态转换摘要；
- `notification-sentinel.json`：`sys_notice`/`sys_user_notice` 行数及 SHA-256 哨兵。

归档会拒绝正文、payload、地址、token、签名和密钥字段，并生成 `manifest.json`。相同输入重复归档保持相同摘要并幂等；恢复会在任何目标写入前校验 manifest 格式、三项文件 SHA-256、台账/转换行数和哨兵摘要；目标不存在时创建，相同摘要重复恢复返回幂等，同名文件摘要不同则失败，不覆盖既有数据。恢复前应停止通知写入并完成独立备份，MySQL 生产执行仍须由维护流程和回滚审批负责。

示例：

```bash
node scripts/notice-delivery-archive.mjs --input /tmp/notice-export --output /tmp/notice-archive
node scripts/notice-delivery-archive.mjs --input /tmp/notice-archive --output /tmp/notice-restore --restore
node --test scripts/notice-delivery-archive.test.mjs
```

该演练证明摘要格式、敏感字段拒绝、篡改归档/manifest 拒绝、旧通知哨兵保持和重复恢复边界；不宣称真实业务库归档、锁表、字符集或生产恢复目标已验收。
