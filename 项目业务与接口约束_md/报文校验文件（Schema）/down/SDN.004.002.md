# SDN.004.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/SDN.004.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 9 |
| 全局简单类型数 | 14 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 30 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `WthdInfo` | min=1 | max=1 | ref=`WthdInfo`
    - `WthdInfo` | min=1 | max=1
      - `WthdDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `WthdTp` | min=1 | max=1 | type=`WthdTp`；约束：base=xs:string; 枚举=WT01 / WT02 / WT03
      - `WthdInf` | min=0 | max=1 | type=`Max2000Text`；约束：base=xs:string; minLength=1; maxLength=2000
    - `ApplyAppInf` | min=0 | max=unbounded | ref=`ApplyAppInf`
    - `ApplyAppInf` | min=1 | max=1
      - `ApplyId` | min=1 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
      - `RtnCdInf` | min=1 | max=unbounded | ref=`RtnCdInf`
      - `RtnCdInf` | min=1 | max=1
        - `Bill` | min=1 | max=1 | ref=`Bill`
        - `Bill` | min=1 | max=1
          - `CdNo` | min=1 | max=1 | type=`Max30AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[a-zA-Z0-9]{1,30}
          - `CdRange` | min=0 | max=1 | type=`CdRangeType`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}|[0]
          - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
          - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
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
| CdRangeType | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}\|[0] |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max2000Text | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max30AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[a-zA-Z0-9]{1,30} |
| Max35AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| WthdTp | simpleType | base=xs:string; 枚举=WT01 / WT02 / WT03 |
| CurrencyAndAmount | complexType |  |
