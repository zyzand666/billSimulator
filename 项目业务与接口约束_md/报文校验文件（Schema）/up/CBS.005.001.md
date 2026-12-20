# CBS.005.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/CBS.005.001.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 5 |
| 全局简单类型数 | 5 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 14 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
      - `SupName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `SupId` | min=1 | max=1 | type=`MaxMin6AlphaNumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6}
    - `CertNtfctnInf` | min=1 | max=1 | ref=`CertNtfctnInf`
    - `CertNtfctnInf` | min=1 | max=1
      - `ChngTp` | min=1 | max=1 | ref=`ChngTp`
      - `ChngTp` | min=1 | max=1；约束：base=xs:string; 枚举=CC00 / CC02
  - `PtcptSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=10000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| ISODateTime | simpleType | base=xs:dateTime |
| Max35AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin6AlphaNumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=10000 |
