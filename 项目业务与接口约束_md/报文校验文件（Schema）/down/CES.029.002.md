# CES.029.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CES.029.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 1 |
| 全局简单类型数 | 33 |
| 全局复杂类型数 | 11 |
| 构造成员引用数 | 77 |

## 根结构

- `Document` | min=1 | max=1 | type=`Document`
  - `MainBody` | min=1 | max=1 | type=`MainBody`
    - `MsgId` | min=1 | max=1 | type=`MsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `QuoteInf` | min=1 | max=1 | type=`QuoteInf`
      - `QuoteId` | min=1 | max=1 | type=`MaxMin16AlphaNumericText`；约束：base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16}
      - `QuoteRelId` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `ForwardNum` | min=1 | max=1 | type=`Max6NumericText`；约束：base=xs:string; minLength=1; maxLength=6; pattern=[0-9]{1,6}
      - `BusiType` | min=1 | max=1 | type=`BusiType`；约束：base=xs:string; 枚举=BT01
      - `TrdDir` | min=1 | max=1 | type=`TrdDir`；约束：base=xs:string; 枚举=TDD01 / TDD02
      - `IsAno` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
      - `TrdScope` | min=1 | max=1 | type=`TrdScope`；约束：base=xs:string; 枚举=TS01 / TS02 / TS03
    - `SlfInf` | min=0 | max=1 | type=`SlfInf`
      - `ReqBranch` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `ProductId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `ReqUser` | min=1 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
    - `QuoteFctInf` | min=1 | max=1 | type=`QuoteFctInf`
      - `CdType` | min=1 | max=1 | type=`CdType`；约束：base=xs:string; 枚举=AC01 / AC02
      - `CdMedia` | min=1 | max=1 | type=`CdMedia`；约束：base=xs:string; 枚举=ME01 / ME02
      - `TrdRate` | min=1 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(\d{1,1}\.\d{1,6})
      - `SubDeal` | min=1 | max=1 | type=`SubDeal`；约束：base=xs:string; 枚举=0 / 1
      - `QuoteTime` | min=1 | max=1 | type=`ISOTime`；约束：base=xs:time
      - `SetTime` | min=1 | max=1 | type=`ISOTime`；约束：base=xs:time
      - `SetSpeed` | min=1 | max=1 | type=`SetSpeed`；约束：base=xs:string; 枚举=CS00 / CS01
      - `SetDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `SetMode` | min=1 | max=1 | type=`SetMode`；约束：base=xs:string; 枚举=ST01 / ST02
      - `ClrTp` | min=1 | max=1 | type=`ClrTp`；约束：base=xs:string; 枚举=CT01 / CT02
      - `Paycfm` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
      - `TenorDaysB` | min=0 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `TenorDaysE` | min=0 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `DueDtB` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `DueDtE` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `SumAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `MinCdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `DrftNm` | min=0 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `PayInt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `SetAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `TenorAvDays` | min=0 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `YieldRate` | min=0 | max=1 | type=`PercentRate`；约束：base=xs:string; pattern=([\-]{0,1}\d{1,7}\.\d{1,6})
      - `TradeCpType` | min=0 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=0; maxLength=1000
      - `ClearMode` | min=0 | max=1 | type=`ClearMode`；约束：base=xs:string; 枚举=CLE001 / CLE002
      - `AcceptType` | min=0 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=0; maxLength=1000
      - `AcceptCode` | min=0 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=0; maxLength=1000
      - `AcptbhType` | min=0 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=0; maxLength=1000
      - `AcptbhCode` | min=0 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=0; maxLength=1000
      - `AddcrtType` | min=0 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=0; maxLength=1000
      - `AddcrtCode` | min=0 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=0; maxLength=1000
    - `Blist` | min=0 | max=1 | type=`Blist`
      - `Bill` | min=1 | max=500 | type=`Bill`
        - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
        - `CdRange` | min=0 | max=1 | type=`CdRangeType`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}|[0]
        - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `DueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `MatDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `DsctDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `IssDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `DwrName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `PayName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `AcptSvcrBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `DsctBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `AddGrntBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `AcptCfmBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `AcptGrntBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `DsctGrntBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `AcceptType` | min=0 | max=1 | type=`CreditType`；约束：base=xs:string; 枚举=201 / 202 / 203 / 204 / 205 / 206 / 207 / 208 / 301
        - `AcptbhType` | min=0 | max=1 | type=`CreditType`；约束：base=xs:string; 枚举=201 / 202 / 203 / 204 / 205 / 206 / 207 / 208 / 301
        - `TenorDays` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
        - `PayInt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `SetAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `Note` | min=0 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=0; maxLength=1000
    - `ExtInfs` | min=0 | max=1 | type=`ExtInfs`
      - `ExtInf` | min=1 | max=unbounded | type=`ExtInf`
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`PtcptSgntr`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| BusiType | simpleType | base=xs:string; 枚举=BT01 |
| CdMedia | simpleType | base=xs:string; 枚举=ME01 / ME02 |
| CdRangeType | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}\|[0] |
| CdType | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| ClearMode | simpleType | base=xs:string; 枚举=CLE001 / CLE002 |
| ClrTp | simpleType | base=xs:string; 枚举=CT01 / CT02 |
| CreditType | simpleType | base=xs:string; 枚举=201 / 202 / 203 / 204 / 205 / 206 / 207 / 208 / 301 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| ISOTime | simpleType | base=xs:time |
| Max1000Text | simpleType | base=xs:string; minLength=0; maxLength=1000 |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max6NumericText | simpleType | base=xs:string; minLength=1; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin16AlphaNumericText | simpleType | base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| PercentRate | simpleType | base=xs:string; pattern=([\\-]{0,1}\\d{1,7}\\.\\d{1,6}) |
| PercentageRate | simpleType | base=xs:string; pattern=(\\d{1,1}\\.\\d{1,6}) |
| PtcptSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| QuoteOp | simpleType | base=xs:string; 枚举=0 / 1 |
| SetMode | simpleType | base=xs:string; 枚举=ST01 / ST02 |
| SetSpeed | simpleType | base=xs:string; 枚举=CS00 / CS01 |
| SubDeal | simpleType | base=xs:string; 枚举=0 / 1 |
| TrdDir | simpleType | base=xs:string; 枚举=TDD01 / TDD02 |
| TrdScope | simpleType | base=xs:string; 枚举=TS01 / TS02 / TS03 |
| YON | simpleType | base=xs:string; 枚举=0 / 1 |
| Bill | complexType |  |
| Blist | complexType |  |
| CurrencyAndAmount | complexType |  |
| Document | complexType |  |
| ExtInf | complexType |  |
| ExtInfs | complexType |  |
| MainBody | complexType |  |
| MsgId | complexType |  |
| QuoteFctInf | complexType |  |
| QuoteInf | complexType |  |
| SlfInf | complexType |  |
