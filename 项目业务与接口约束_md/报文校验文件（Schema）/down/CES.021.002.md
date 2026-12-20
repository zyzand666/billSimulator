# CES.021.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CES.021.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 12 |
| 全局简单类型数 | 28 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 63 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `DealInf` | min=1 | max=1 | ref=`DealInf`
    - `DealInf` | min=1 | max=1
      - `DealId` | min=1 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
      - `TrdDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `DealTime` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
      - `DealSta` | min=1 | max=1 | type=`DealStatus`；约束：base=xs:string; 枚举=DS01
    - `ApplyAppInf` | min=1 | max=1 | ref=`ApplyAppInf`
    - `ApplyAppInf` | min=1 | max=1
      - `ApplyId` | min=1 | max=1 | type=`MaxMin17AlphaNumericText`；约束：base=xs:string; minLength=17; maxLength=17; pattern=[a-zA-Z0-9]{1,17}
      - `BusiType` | min=1 | max=1 | type=`BusiType`；约束：base=xs:string; 枚举=RBT02
    - `RqBrInf` | min=1 | max=1 | ref=`RqBrInf`
    - `RqBrInf` | min=1 | max=1
      - `RqBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `UsrId` | min=1 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
      - `ComfirmUsrId` | min=1 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
    - `CpBrInf` | min=1 | max=1 | ref=`CpBrInf`
    - `CpBrInf` | min=1 | max=1
      - `CpBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `AcptUsrId` | min=1 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
      - `AcptUsrName` | min=1 | max=1 | type=`Max50Text`；约束：base=xs:string; minLength=1; maxLength=50
      - `CompleteUsrId` | min=1 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
      - `CompleteUsrName` | min=1 | max=1 | type=`Max50Text`；约束：base=xs:string; minLength=1; maxLength=50
      - `ApprovalUsrId` | min=1 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
      - `ApprovalUsrName` | min=1 | max=1 | type=`Max50Text`；约束：base=xs:string; minLength=1; maxLength=50
    - `RqInf` | min=1 | max=1 | ref=`RqInf`
    - `RqInf` | min=1 | max=1
      - `CdType` | min=1 | max=1 | type=`DraftTypeCode`；约束：base=xs:string; 枚举=AC01 / AC02
      - `CdMedia` | min=1 | max=1 | type=`CDMedia`；约束：base=xs:string; 枚举=ME01 / ME02
      - `DrftNm` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `SumAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `BuyAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `TenorDays` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `SetSpeed` | min=1 | max=1 | type=`ClearSpeed`；约束：base=xs:string; 枚举=CS00 / CS01
      - `ClrTp` | min=1 | max=1 | type=`ClearType`；约束：base=xs:string; 枚举=CT01
      - `SetMode` | min=1 | max=1 | type=`SettleType`；约束：base=xs:string; 枚举=ST01 / ST02
      - `SetDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `SetDate2` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `TrdRate` | min=1 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(\d{1,1}\.\d{1,6})
    - `Blist` | min=1 | max=1 | ref=`Blist`
    - `Blist` | min=1 | max=1
      - `Bill` | min=1 | max=unbounded | ref=`Bill`
      - `Bill` | min=1 | max=1
        - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
        - `CdRange` | min=0 | max=1 | type=`CdRangeType`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}|[0]
        - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `DueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `MatDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `Note` | min=0 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=1; maxLength=1000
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
| BusiType | simpleType | base=xs:string; 枚举=RBT02 |
| CDMedia | simpleType | base=xs:string; 枚举=ME01 / ME02 |
| CdRangeType | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}\|[0] |
| ClearSpeed | simpleType | base=xs:string; 枚举=CS00 / CS01 |
| ClearType | simpleType | base=xs:string; 枚举=CT01 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DealStatus | simpleType | base=xs:string; 枚举=DS01 |
| DraftTypeCode | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max1000Text | simpleType | base=xs:string; minLength=1; maxLength=1000 |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max50Text | simpleType | base=xs:string; minLength=1; maxLength=50 |
| MaxMin17AlphaNumericText | simpleType | base=xs:string; minLength=17; maxLength=17; pattern=[a-zA-Z0-9]{1,17} |
| MaxMin32AlphaNumericText | simpleType | base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| PercentageRate | simpleType | base=xs:string; pattern=(\\d{1,1}\\.\\d{1,6}) |
| PtcptSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| QuoteOp | simpleType | base=xs:string; 枚举=0 / 1 |
| SettleType | simpleType | base=xs:string; 枚举=ST01 / ST02 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
