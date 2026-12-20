# CES.026.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CES.026.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 8 |
| 全局简单类型数 | 10 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 24 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `NtInf` | min=1 | max=1 | ref=`NtInf`
    - `NtInf` | min=1 | max=1
      - `BrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `BrAuthList` | min=1 | max=1 | ref=`BrAuthList`
      - `BrAuthList` | min=1 | max=1
        - `BrAuth` | min=1 | max=2 | ref=`BrAuth`
        - `BrAuth` | min=1 | max=1
          - `BrAuthType` | min=1 | max=1 | type=`MaxMin1NumericText`；约束：base=xs:string; minLength=1; maxLength=1; pattern=[0-9]{1,1}
          - `BrAuthAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
          - `IsValid` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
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
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin1NumericText | simpleType | base=xs:string; minLength=1; maxLength=1; pattern=[0-9]{1,1} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| YON | simpleType | base=xs:string; 枚举=0 / 1 |
| CurrencyAndAmount | complexType |  |
