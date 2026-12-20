# CPP.011.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CPP.011.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 1 |
| 全局简单类型数 | 45 |
| 全局复杂类型数 | 21 |
| 构造成员引用数 | 89 |

## 根结构

- `Document` | min=1 | max=1 | type=`Document`
  - `MainBody` | min=1 | max=1 | type=`MainBody`
    - `MsgId` | min=1 | max=1 | type=`MsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `OrgnlMsgId` | min=1 | max=1 | type=`OrgnlMsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `QuoteSrc` | min=0 | max=1 | type=`QuoteSrc`
      - `TrdType` | min=1 | max=1 | type=`Max1NumericText`；约束：base=xs:string; maxLength=1; minLength=1; pattern=[0-9]{1,1}
      - `BusiNo` | min=1 | max=1 | type=`MaxMin16AlphaNumericText`；约束：base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16}
    - `QuoteInf` | min=1 | max=1 | type=`QuoteInf`
      - `QuoteId` | min=0 | max=1 | type=`MaxMin16AlphaNumericText`；约束：base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16}
      - `QuoteOp` | min=1 | max=1 | type=`QuoteOp`；约束：base=xs:string; 枚举=0 / 1
      - `BusiType` | min=1 | max=1 | type=`DCBusiType`；约束：base=xs:string; 枚举=RE4011
      - `TrdDir` | min=1 | max=1 | type=`TrdDir`；约束：base=xs:string; 枚举=TDD01 / TDD02
    - `SlfInf` | min=1 | max=1 | type=`SlfInf`
      - `ReqBranch` | min=1 | max=1 | type=`Max9AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `ReqUser` | min=0 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
      - `PrxySgntr` | min=0 | max=1 | type=`ProxySignatureCode`；约束：base=xs:string; 枚举=PS00 / PS01
      - `PtcptSgntr` | min=0 | max=1 | type=`Max4000Text`；约束：base=xs:string; minLength=1; maxLength=4000
    - `CpInf` | min=1 | max=1 | type=`CpInf`
      - `CpBranch` | min=1 | max=1 | type=`Max9AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `CpUser` | min=0 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
    - `DccInf` | min=1 | max=1 | type=`DccInf`
      - `DccName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `SocCode` | min=1 | max=1 | type=`MaxMin18AlphaNumericText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{1,18}
      - `Scale` | min=1 | max=1 | type=`CorpScale`；约束：base=xs:string; 枚举=SC00 / SC01 / SC02 / SC03 / SC04
      - `IndClass` | min=1 | max=1 | type=`Industry`；约束：base=xs:string; 枚举=A0000 / B0000 / C0000 / D0000 / E0000 / F0000 / G0000 / H0000 / I0000 / J0000 / K0000 / L0000 / M0000 / N0000 / O0000 / P0000 / Q0000 / R0000 / S0000 / T0000 / U0000
      - `ArcFlag` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
      - `GrnFlag` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
      - `SciFlag` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
      - `PopFlag` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
      - `PrCd` | min=1 | max=1 | type=`Province`；约束：base=xs:string; minLength=2; maxLength=2; pattern=[0-9]{1,2}
    - `QuoteFctInf` | min=1 | max=1 | type=`QuoteFctInf`
      - `CdChannel` | min=1 | max=1 | type=`CdSource`；约束：base=xs:string; 枚举=CS01 / CS02 / CS03
      - `CdType` | min=1 | max=1 | type=`DraftTypeCode`；约束：base=xs:string; 枚举=AC01 / AC02
      - `CdMedia` | min=1 | max=1 | type=`CdMedia`；约束：base=xs:string; 枚举=ME01 / ME02
      - `SumAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `TrdRate` | min=1 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(0\.\d{1,6})|[0,1]{1}|1\.[0]{1,6}
      - `SubDeal` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
      - `QuoteTime` | min=1 | max=1 | type=`ISOTime`；约束：base=xs:time
      - `PayInt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `SetAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `TenorDays` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `DrftNm` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `SetDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `SetSpeed` | min=1 | max=1 | type=`ClearSpeed`；约束：base=xs:string; 枚举=CS00
      - `SettleMode` | min=1 | max=1 | type=`SettleType`；约束：base=xs:string; 枚举=ST01 / ST02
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
      - `AcctInf` | min=1 | max=1 | type=`AcctInf`
        - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `AcctNo` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `BrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `AppdList` | min=0 | max=1 | type=`AppdList`
        - `AppdInf` | min=1 | max=70 | type=`AppdInf`
          - `FileType` | min=1 | max=1 | type=`AttTypeCode`；约束：base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT06 / FT07 / FT08 / FT09 / FT10 / FT11 / FT12
          - `FileId` | min=1 | max=1 | type=`MaxMin32AlphaNumericText`；约束：base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `Note` | min=0 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=1; maxLength=1000
    - `Blist` | min=1 | max=1 | type=`Blist`
      - `Bill` | min=1 | max=200 | type=`Bill`
        - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
        - `CdRange` | min=0 | max=1 | type=`CdRangeType`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}|[0]
        - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `DueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `MatDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `TenorDays` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
        - `PayInt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `SetAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `DwrName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `PayName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `AcptSvcrBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `ExtInfs` | min=0 | max=1 | type=`ExtInfs`
      - `ExtInf` | min=1 | max=unbounded | type=`ExtInf`
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`PtcptSgntr`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| AttTypeCode | simpleType | base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT06 / FT07 / FT08 / FT09 / FT10 / FT11 / FT12 |
| CdMedia | simpleType | base=xs:string; 枚举=ME01 / ME02 |
| CdRangeType | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}\|[0] |
| CdSource | simpleType | base=xs:string; 枚举=CS01 / CS02 / CS03 |
| CdesSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| ClearSpeed | simpleType | base=xs:string; 枚举=CS00 |
| CorpScale | simpleType | base=xs:string; 枚举=SC00 / SC01 / SC02 / SC03 / SC04 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DCBusiType | simpleType | base=xs:string; 枚举=RE4011 |
| DcClearMode | simpleType | base=xs:string; 枚举=OLN01 / OLN02 |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| DraftTypeCode | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| ISOTime | simpleType | base=xs:time |
| Industry | simpleType | base=xs:string; 枚举=A0000 / B0000 / C0000 / D0000 / E0000 / F0000 / G0000 / H0000 / I0000 / J0000 / K0000 / L0000 / M0000 / N0000 / O0000 / P0000 / Q0000 / R0000 / S0000 / T0000 / U0000 |
| Max1000Text | simpleType | base=xs:string; minLength=1; maxLength=1000 |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10} |
| Max14NumericText | simpleType | base=xs:string; minLength=1; maxLength=14; pattern=[0-9]{1,14} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max1NumericText | simpleType | base=xs:string; maxLength=1; minLength=1; pattern=[0-9]{1,1} |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9-]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max4000Text | simpleType | base=xs:string; minLength=1; maxLength=4000 |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max9AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin16AlphaNumericText | simpleType | base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16} |
| MaxMin18AlphaNumericText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{1,18} |
| MaxMin32AlphaNumericText | simpleType | base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| PercentageRate | simpleType | base=xs:string; pattern=(0\\.\\d{1,6})\|[0,1]{1}\|1\\.[0]{1,6} |
| Province | simpleType | base=xs:string; minLength=2; maxLength=2; pattern=[0-9]{1,2} |
| ProxySignatureCode | simpleType | base=xs:string; 枚举=PS00 / PS01 |
| PtcptSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| QuoteOp | simpleType | base=xs:string; 枚举=0 / 1 |
| RelTp | simpleType | base=xs:string; 枚举=RT01 |
| SettleType | simpleType | base=xs:string; 枚举=ST01 / ST02 |
| TrdDir | simpleType | base=xs:string; 枚举=TDD01 / TDD02 |
| YON | simpleType | base=xs:string; 枚举=0 / 1 |
| AcctInf | complexType |  |
| AppdInf | complexType |  |
| AppdList | complexType |  |
| Bill | complexType |  |
| Blist | complexType |  |
| BrAcctInf | complexType |  |
| CdAcctInf | complexType |  |
| CpInf | complexType |  |
| CurrencyAndAmount | complexType |  |
| DccInf | complexType |  |
| Document | complexType |  |
| ExtInf | complexType |  |
| ExtInfs | complexType |  |
| MainBody | complexType |  |
| MsgId | complexType |  |
| OrgnlMsgId | complexType |  |
| QuoteFctInf | complexType |  |
| QuoteInf | complexType |  |
| QuoteSrc | complexType |  |
| RrIdRel | complexType |  |
| SlfInf | complexType |  |
