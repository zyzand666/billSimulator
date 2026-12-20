# NES.001.001 出票登记 Postman 样例

## 业务要素

| 字段 | 值 |
| --- | --- |
| 出票人 | 对接账户1，渠道 `100596`，统一社会信用代码 `HH1000000111002000` |
| 收款人 | 跨渠道账户1，渠道 `100597`，统一社会信用代码 `HH1000000111003000` |
| 承兑人 | 票据系统初始测试虚拟银行股份有限公司，渠道 `100598`，机构参与者 `000023329` |
| 票据种类 | `AC01` 银票/财票 |
| 票据介质 | `ME02` CPES 电票 |
| 票面金额 | `1000.00` CNY |
| 标准金额 | `0.01` CNY |
| 是否可分包 | `1` |
| 出票日 | `2026-11-13` |
| 到期日 | `2027-05-12` |

## 文件

- `NES001-100596-to-100597-100598.bin`：完整传输报文，191 字节报文头 + XML 正文，直接上传到 Postman。
- `NES001-100596-to-100597-100598.txt`：与 `.bin` 内容相同，便于文本查看。
- `NES001-100596-to-100597-100598.xml`：仅 XML 正文，便于核对字段；单独发送这份 XML 会因缺少 191 字节头被拒绝。
- `generate_nes001.py`：重新生成报文和报文头的脚本。

## Postman 配置

1. Method：`POST`
2. URL：

```text
http://localhost:8080/exchange/inbound
```

3. Headers：

```text
Content-Type: application/octet-stream
```

4. Body：

选择 **binary**，上传：

```text
postman-samples/NES001-100596-to-100597-100598.bin
```

不要选择 raw 粘贴，也不要让 Postman 自动格式化 XML；报文头中的正文长度和 SHA-256 必须与原始正文字节完全一致。

## 预期响应

```json
{
  "messageInstanceId": 94,
  "traceId": "...",
  "messageCode": "NES.001.001",
  "status": "COMPLETED",
  "resultMessage": "bill issued: 500000002312920261113000000060"
}
```

`messageInstanceId`、`traceId` 和生成的票据包号每次都会不同，以实际返回为准。

## 用 curl 快速验证

```powershell
curl.exe -X POST "http://localhost:8080/exchange/inbound" `
  -H "Content-Type: application/octet-stream" `
  --data-binary "@postman-samples/NES001-100596-to-100597-100598.bin"
```

## 注意

1. 出票日必须等于模拟器当前系统日期，否则会返回 `ISSUE_DATE_INVALID`。这份报文按 `2026-11-13` 生成；如果隔天使用，请修改 `generate_nes001.py` 中的 `issue_date`、`due_date` 和 `cre_dt_tm`，重新执行脚本。
2. `MsgId/Id` 必须全局唯一。重复发送同一份报文会返回 `DUPLICATE_MESSAGE_ID`，需要换一个新的 `MsgId` 并重新生成头部的长度和 SHA-256。
3. 报文头当前发送方为 `100596`，原始接收方为承兑人渠道 `100598`。如果需要让页面把来源识别为机构 A，把头部 `SenderID`、`OrigSender` 改成 `100000` 并重新计算头部即可。
4. 出票成功后会生成 `CIM.001.002` 出票确认。确认接收方是机构 A；如果未配置 `TICKET_SYSTEM_DOWNLINK_URL`，业务仍会成功，但下行任务会显示 `DOWNLINK_ENDPOINT_NOT_CONFIGURED`。
