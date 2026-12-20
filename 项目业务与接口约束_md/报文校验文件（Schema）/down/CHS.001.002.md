# CHS.001.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CHS.001.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 6 |
| 全局简单类型数 | 11 |
| 全局复杂类型数 | 2 |
| 构造成员引用数 | 30 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `FeeInf` | min=1 | max=1 | ref=`FeeInf`
    - `FeeInf` | min=1 | max=1
      - `ChrgMnth` | min=1 | max=1 | type=`Max8NumericText`；约束：base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8}
      - `StartDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `EndDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `FstChrgDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `Dbtr` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `TraAmt` | min=1 | max=1 | type=`CurrencyAndAmount_Minus`
      - `SettAmt` | min=1 | max=1 | type=`CurrencyAndAmount_Minus`
      - `AccAmt` | min=1 | max=1 | type=`CurrencyAndAmount_Minus`
      - `OthAmt` | min=1 | max=1 | type=`CurrencyAndAmount_Minus`
      - `TerAmt` | min=1 | max=1 | type=`CurrencyAndAmount_Minus`
      - `TolCalAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `TolPreAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `TolOthAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `TolFeeAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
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
| CurrencyAndAmount_SimpleType_Minus | simpleType | base=xs:decimal; pattern=((\\d{1,16})\|(\\-\\d{1,16})\|(\\d{1,16}\\.\\d{1,2})\|(\\-\\d{1,16}\\.\\d{1,2})) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max8NumericText | simpleType | base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
| CurrencyAndAmount_Minus | complexType |  |
