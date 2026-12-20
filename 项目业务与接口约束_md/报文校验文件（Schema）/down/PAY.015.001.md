# PAY.015.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/PAY.015.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 10 |
| 全局简单类型数 | 15 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 41 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `OrgnlMsgId` | min=1 | max=1 | ref=`OrgnlMsgId`
    - `OrgnlMsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `PrclInf` | min=0 | max=1 | ref=`PrclInf`
    - `PrclInf` | min=1 | max=1
      - `PrcCd` | min=1 | max=1 | type=`MaxMin9AlphaNumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `PrcMsg` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
    - `BizCtrlInf` | min=0 | max=1 | ref=`BizCtrlInf`
    - `BizCtrlInf` | min=1 | max=1
      - `PrcCd` | min=1 | max=1 | type=`MaxMin9AlphaNumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `PrcMsg` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
    - `CdInf` | min=0 | max=1 | ref=`CdInf`
    - `CdInf` | min=1 | max=1
      - `Bill` | min=1 | max=unbounded | ref=`Bill`
      - `Bill` | min=1 | max=1
        - `BpNo` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30}
        - `CdRange` | min=1 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25
        - `BpAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `CdMedia` | min=1 | max=1 | type=`Max32Text`；约束：base=xs:string; minLength=1; maxLength=32
        - `CdType` | min=1 | max=1 | type=`Max32Text`；约束：base=xs:string; minLength=1; maxLength=32
        - `IssDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `DueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `DwrName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `AcptName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `EntrprsNm` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=1 | max=unbounded | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25 |
| Max32Text | simpleType | base=xs:string; minLength=1; maxLength=32 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin30AlphaNumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
