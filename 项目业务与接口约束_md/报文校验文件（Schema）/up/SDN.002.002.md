# SDN.002.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/SDN.002.002.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 11 |
| 全局简单类型数 | 18 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 49 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `DpstBrInf` | min=1 | max=1 | ref=`DpstBrInf`
    - `DpstBrInf` | min=1 | max=1
      - `DpstRsBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `DpstResInf` | min=1 | max=1 | ref=`DpstResInf`
    - `DpstResInf` | min=1 | max=1
      - `DpstResDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `DpstResTp` | min=1 | max=1 | type=`DpstResTp`；约束：base=xs:string; 枚举=DRT01 / DRT02
    - `DpstSmInf` | min=1 | max=1 | ref=`DpstSmInf`
    - `DpstSmInf` | min=1 | max=1
      - `DpstBillSmAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `DpstSetSmAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `SetDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `SetMode` | min=1 | max=1 | type=`SettleType`；约束：base=xs:string; 枚举=ST01 / ST02
    - `ApplyAppInf` | min=1 | max=unbounded | ref=`ApplyAppInf`
    - `ApplyAppInf` | min=1 | max=1
      - `ApplyId` | min=1 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
      - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `FinRt` | min=1 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(\d{1,1})|(\d{1,1}\.\d{1,6})
      - `SetAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `PayInt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `OpenBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `AcctName` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `Acct` | min=0 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `CdInf` | min=1 | max=1 | ref=`CdInf`
      - `CdInf` | min=1 | max=1
        - `Bill` | min=1 | max=unbounded | ref=`Bill`
        - `Bill` | min=1 | max=1
          - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
          - `CdRange` | min=0 | max=1 | type=`CdRangeType`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}|[0]
          - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
          - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
          - `DueDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
          - `TenorDays` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
          - `PayInt` | min=1 | max=1 | type=`CurrencyAndAmount`
          - `SetAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=1 | max=unbounded | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `PtcptSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| CdRangeType | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}\|[0] |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DpstResTp | simpleType | base=xs:string; 枚举=DRT01 / DRT02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max2NumericText | simpleType | base=xs:string; minLength=1; maxLength=2; pattern=[0-9]{1,2} |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| PercentageRate | simpleType | base=xs:string; pattern=(\\d{1,1})\|(\\d{1,1}\\.\\d{1,6}) |
| SettleType | simpleType | base=xs:string; 枚举=ST01 / ST02 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
