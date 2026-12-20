# CBS.022.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CBS.022.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 5 |
| 全局简单类型数 | 6 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 15 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `AppStatusInf` | min=1 | max=1 | ref=`AppStatusInf`
    - `AppStatusInf` | min=1 | max=1
      - `AppStatus` | min=1 | max=1 | type=`Status`；约束：base=xs:string; 枚举=ST01 / ST02
    - `AppInf` | min=1 | max=1 | ref=`AppInf`
    - `AppInf` | min=1 | max=1
      - `AppId` | min=1 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
      - `AppName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
  - `CdesSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| ISODateTime | simpleType | base=xs:dateTime |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max35AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| Status | simpleType | base=xs:string; 枚举=ST01 / ST02 |
