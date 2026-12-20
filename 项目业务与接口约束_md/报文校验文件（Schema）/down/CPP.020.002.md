# CPP.020.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CPP.020.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 1 |
| 全局简单类型数 | 37 |
| 全局复杂类型数 | 18 |
| 构造成员引用数 | 68 |

## 根结构

- `Document` | min=1 | max=1 | type=`Document`
  - `MainBody` | min=1 | max=1 | type=`MainBody`
    - `MsgId` | min=1 | max=1 | type=`MsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `DealIntInf` | min=1 | max=1 | type=`DealIntInf`
      - `DealInfId` | min=1 | max=1 | type=`Max16AlphaNumericText`；约束：base=xs:string; maxLength=16; pattern=[a-zA-Z0-9]{1,16}
      - `TrdType` | min=1 | max=1 | type=`DCTrdType`；约束：base=xs:string; 枚举=TT01 / TT02
      - `TrdDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `DealTime` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
      - `DealSta` | min=1 | max=1 | type=`DealStatus`；约束：base=xs:string; 枚举=DS01 / DS02 / DS03 / DS04 / DS05
    - `QuoteInf` | min=1 | max=1 | type=`QuoteInf`
      - `QuoteId` | min=1 | max=1 | type=`MaxMin16AlphaNumericText`；约束：base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16}
      - `BusiType` | min=1 | max=1 | type=`DCBusiType`；约束：base=xs:string; 枚举=RE4011
      - `TrdDir` | min=1 | max=1 | type=`TrdDir`；约束：base=xs:string; 枚举=TDD01 / TDD02
    - `BrokerInf` | min=1 | max=1 | type=`BrokerInf`
      - `BranchId` | min=1 | max=1 | type=`Max9Min6NumericText`；约束：base=xs:string; minLength=6; maxLength=9; pattern=[0-9]{6,9}
      - `UserId` | min=0 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
    - `DccInf` | min=1 | max=1 | type=`DccInf`
      - `DccName` | min=1 | max=1 | type=`Max360Text`；约束：base=xs:string; minLength=1; maxLength=360
      - `SocCode` | min=1 | max=1 | type=`MaxMin18AlphaNumericText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{1,18}
    - `DiscountInf` | min=1 | max=1 | type=`DiscountInf`
      - `BranchId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `UserId` | min=0 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
      - `HvpsBCode` | min=0 | max=1 | type=`Max14NumericText`；约束：base=xs:string; maxLength=14; pattern=[0-9]{1,14}
      - `AccountNo` | min=0 | max=1 | type=`Max32NumericText`；约束：base=xs:string; maxLength=32; pattern=[0-9]{1,32}
    - `DealInf` | min=1 | max=1 | type=`DealInf`
      - `CdChannel` | min=1 | max=1 | type=`CdSource`；约束：base=xs:string; 枚举=CS01 / CS02 / CS03
      - `CdType` | min=1 | max=1 | type=`DraftTypeCode`；约束：base=xs:string; 枚举=AC01 / AC02
      - `CdMedia` | min=1 | max=1 | type=`CDMedia`；约束：base=xs:string; 枚举=ME01 / ME02
      - `DrftNm` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `SumAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `TenorDays` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `SettleMode` | min=1 | max=1 | type=`SettleType`；约束：base=xs:string; 枚举=ST01 / ST02
      - `SetAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `SetDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `TrdRate` | min=1 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(0\.\d{1,6})|[0,1]{1}|1\.[0]{1,6}
      - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `DistTp` | min=1 | max=1 | type=`DistTp`；约束：base=xs:string; 枚举=DT01 / DT02
      - `CdAcctInf` | min=0 | max=1 | type=`CdAcctInf`
        - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9-]{1,32}
      - `BrAcctInf` | min=0 | max=1 | type=`BrAcctInf`
        - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9-]{1,32}
        - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `RrIdRel` | min=0 | max=1 | type=`RrIdRel`
        - `RelTp` | min=1 | max=1 | type=`RelTp`；约束：base=xs:string; 枚举=RT01
        - `CurBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `OrgnlBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `AcctInf` | min=0 | max=1 | type=`AcctInf`
        - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `AcctNo` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `BrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `Blist` | min=1 | max=1 | type=`Blist`
      - `Bill` | min=1 | max=200 | type=`Bill`
        - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; maxLength=30; pattern=[0-9]{1,30}
        - `CdRange` | min=0 | max=1 | type=`CdRangeType`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}|[0]
        - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `DueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `MatDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `PayInt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `SetAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
    - `ExtInfs` | min=0 | max=1 | type=`ExtInfs`
      - `ExtInf` | min=1 | max=unbounded | type=`ExtInf`
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`PtcptSgntr`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| CDMedia | simpleType | base=xs:string; 枚举=ME01 / ME02 |
| CdRangeType | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}\|[0] |
| CdSource | simpleType | base=xs:string; 枚举=CS01 / CS02 / CS03 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DCBusiType | simpleType | base=xs:string; 枚举=RE4011 |
| DCTrdType | simpleType | base=xs:string; 枚举=TT01 / TT02 |
| DcClearMode | simpleType | base=xs:string; 枚举=OLN01 / OLN02 |
| DealStatus | simpleType | base=xs:string; 枚举=DS01 / DS02 / DS03 / DS04 / DS05 |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| DraftTypeCode | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10} |
| Max14NumericText | simpleType | base=xs:string; maxLength=14; pattern=[0-9]{1,14} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max16AlphaNumericText | simpleType | base=xs:string; maxLength=16; pattern=[a-zA-Z0-9]{1,16} |
| Max30NumericText | simpleType | base=xs:string; maxLength=30; pattern=[0-9]{1,30} |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9-]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max32NumericText | simpleType | base=xs:string; maxLength=32; pattern=[0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max360Text | simpleType | base=xs:string; minLength=1; maxLength=360 |
| Max500TText | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max9Min6NumericText | simpleType | base=xs:string; minLength=6; maxLength=9; pattern=[0-9]{6,9} |
| MaxMin14NumericText | simpleType | base=xs:string; minLength=14; maxLength=14; pattern=[0-9]{1,14} |
| MaxMin16AlphaNumericText | simpleType | base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16} |
| MaxMin18AlphaNumericText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{1,18} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| PercentageRate | simpleType | base=xs:string; pattern=(0\\.\\d{1,6})\|[0,1]{1}\|1\\.[0]{1,6} |
| PtcptSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| RelTp | simpleType | base=xs:string; 枚举=RT01 |
| SettleType | simpleType | base=xs:string; 枚举=ST01 / ST02 |
| TrdDir | simpleType | base=xs:string; 枚举=TDD01 / TDD02 |
| AcctInf | complexType |  |
| Bill | complexType |  |
| Blist | complexType |  |
| BrAcctInf | complexType |  |
| BrokerInf | complexType |  |
| CdAcctInf | complexType |  |
| CurrencyAndAmount | complexType |  |
| DccInf | complexType |  |
| DealInf | complexType |  |
| DealIntInf | complexType |  |
| DiscountInf | complexType |  |
| Document | complexType |  |
| ExtInf | complexType |  |
| ExtInfs | complexType |  |
| MainBody | complexType |  |
| MsgId | complexType |  |
| QuoteInf | complexType |  |
| RrIdRel | complexType |  |
