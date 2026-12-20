# NCP.017.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/NCP.017.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 9 |
| 全局简单类型数 | 11 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 30 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `CdInf` | min=1 | max=1 | ref=`CdInf`
    - `CdInf` | min=1 | max=1
      - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
      - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
    - `CfmInf` | min=0 | max=1 | ref=`CfmInf`
    - `CfmInf` | min=1 | max=1
      - `CfmAppDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `CfmAppBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,12}
      - `CfmTp` | min=1 | max=1 | ref=`CfmTp`
      - `CfmTp` | min=1 | max=1；约束：base=xs:string; 枚举=VM01 / VM02
      - `SgnUpMk` | min=1 | max=1 | type=`SignUpMarkCode`；约束：base=xs:string; 枚举=SU00 / SU01
      - `CfmRefCode` | min=0 | max=1 | ref=`CfmRefCode`
      - `CfmRefCode` | min=1 | max=1；约束：base=xs:string; 枚举=RR02 / RR03 / RR05
      - `CfmRpDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `RqNote` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `RvNote` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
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
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,12} |
| SignUpMarkCode | simpleType | base=xs:string; 枚举=SU00 / SU01 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
