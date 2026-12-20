# CPP.031.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CPP.031.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 1 |
| 全局简单类型数 | 42 |
| 全局复杂类型数 | 20 |
| 构造成员引用数 | 86 |

## 根结构

- `Document` | min=1 | max=1 | type=`Document`
  - `MainBody` | min=1 | max=1 | type=`MainBody`
    - `MsgId` | min=1 | max=1 | type=`MsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `OrgnlMsgId` | min=1 | max=1 | type=`OrgnlMsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `IoiReqInf` | min=1 | max=1 | type=`IoiReqInf`
      - `ReqId` | min=0 | max=1 | type=`MaxMin16AlphaNumericText`；约束：base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16}
      - `ReqTime` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `QuoteOp` | min=1 | max=1 | type=`QuoteOp`；约束：base=xs:string; 枚举=0 / 1
      - `BusiType` | min=1 | max=1 | type=`DCBusiType`；约束：base=xs:string; 枚举=RE4011
      - `TrdDir` | min=1 | max=1 | type=`TdDirection`；约束：base=xs:string; 枚举=TDD01 / TDD02
      - `BranchIdList` | min=0 | max=1 | type=`Max2000Text`；约束：base=xs:string; minLength=1; maxLength=2000
    - `ReqInf` | min=1 | max=1 | type=`ReqInf`
      - `BranchId` | min=1 | max=1 | type=`Max9AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `UserId` | min=0 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
      - `PrxySgntr` | min=0 | max=1 | type=`ProxySignatureCode`；约束：base=xs:string; 枚举=PS00 / PS01
      - `PtcptSgntr` | min=0 | max=1 | type=`Max4000Text`；约束：base=xs:string; minLength=1; maxLength=4000
    - `DccInf` | min=0 | max=1 | type=`DccInf`
      - `DccName` | min=0 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `SocCode` | min=0 | max=1 | type=`MaxMin18AlphaNumericText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{1,18}
      - `CorpScale` | min=0 | max=1 | type=`CorpScale`；约束：base=xs:string; minLength=1; maxLength=30
      - `IndCls` | min=0 | max=1 | type=`Industry`；约束：base=xs:string; minLength=1; maxLength=131
      - `ArcFlag` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
      - `GrnFlag` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
      - `SciFlag` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
      - `PopFlag` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
      - `PrCd` | min=0 | max=1 | type=`Province`；约束：base=xs:string; minLength=1; maxLength=102
    - `ReqFctInfList` | min=1 | max=1 | type=`ReqFctInfList`
      - `ReqFctInf` | min=1 | max=500 | type=`ReqFctInf`
        - `CdChannel` | min=1 | max=1 | type=`CdSource`；约束：base=xs:string; 枚举=CS01 / CS02 / CS03
        - `CdType` | min=1 | max=1 | type=`DraftTypeCode`；约束：base=xs:string; 枚举=AC01 / AC02
        - `CdMedia` | min=1 | max=1 | type=`CDMedia`；约束：base=xs:string; 枚举=ME01 / ME02
        - `DrftNm` | min=0 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
        - `SumAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `MinCdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `MaxCdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `TrdRate` | min=0 | max=1 | type=`PercentageRate`；约束：base=xs:decimal; maxExclusive=1; minExclusive=0; pattern=(\d{1,1}\.\d{1,6})
        - `TenorDays` | min=0 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
        - `SetDate` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
        - `SetSpeed` | min=0 | max=1 | type=`ClearSpeed`；约束：base=xs:string; 枚举=CS00
        - `SettleMode` | min=0 | max=1 | type=`SettleType`；约束：base=xs:string; 枚举=ST01 / ST02
        - `PayInt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `SetAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `MinDueDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
        - `MaxDueDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
        - `AcceptType` | min=0 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=1; maxLength=1000
        - `AcptBhCode` | min=0 | max=1 | type=`Max2000Text`；约束：base=xs:string; minLength=1; maxLength=2000
        - `AppBrId` | min=0 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
        - `DistTp` | min=0 | max=1 | type=`DistTp`；约束：base=xs:string; 枚举=DT01 / DT02
        - `CdAcctInf` | min=0 | max=1 | type=`CdAcctInf`
          - `CustCdAcctNo` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9-]{1,32}
        - `BrAcctInf` | min=0 | max=1 | type=`BrAcctInf`
          - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9-]{1,32}
          - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `RrIdRel` | min=0 | max=1 | type=`RrIdRel`
          - `RelTp` | min=1 | max=1 | type=`RelTp`；约束：base=xs:string; 枚举=RT01
          - `CurBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
          - `OrgnlBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `AppdList` | min=0 | max=1 | type=`AppdList`
          - `AppdInf` | min=1 | max=60 | type=`AppdInf`
            - `FileType` | min=1 | max=1 | type=`AttTypeCode`；约束：base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT06 / FT07 / FT08 / FT09 / FT10 / FT11 / FT12
            - `FileId` | min=1 | max=1 | type=`MaxMin32AlphaNumericText`；约束：base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `Note` | min=0 | max=1 | type=`Max50Text`；约束：base=xs:string; minLength=1; maxLength=50
    - `BillList` | min=0 | max=1 | type=`BillList`
      - `Bill` | min=1 | max=200 | type=`Bill`
        - `DraftBasicInf` | min=1 | max=1 | type=`DraftBasicInf`
          - `CdNo` | min=0 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
          - `CdRange` | min=0 | max=1 | type=`CdRangeType`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}|[0]
          - `CdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
          - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `DueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `MatDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
        - `TenorDays` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
        - `PayInt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `SetAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `AcptName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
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
| CDMedia | simpleType | base=xs:string; 枚举=ME01 / ME02 |
| CdRangeType | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}\|[0] |
| CdSource | simpleType | base=xs:string; 枚举=CS01 / CS02 / CS03 |
| ClearSpeed | simpleType | base=xs:string; 枚举=CS00 |
| CorpScale | simpleType | base=xs:string; minLength=1; maxLength=30 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DCBusiType | simpleType | base=xs:string; 枚举=RE4011 |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| DraftTypeCode | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Industry | simpleType | base=xs:string; minLength=1; maxLength=131 |
| Max1000Text | simpleType | base=xs:string; minLength=1; maxLength=1000 |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max2000Text | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9-]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max4000Text | simpleType | base=xs:string; minLength=1; maxLength=4000 |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max50Text | simpleType | base=xs:string; minLength=1; maxLength=50 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max9AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin16AlphaNumericText | simpleType | base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16} |
| MaxMin18AlphaNumericText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{1,18} |
| MaxMin32AlphaNumericText | simpleType | base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| PercentageRate | simpleType | base=xs:decimal; maxExclusive=1; minExclusive=0; pattern=(\\d{1,1}\\.\\d{1,6}) |
| Province | simpleType | base=xs:string; minLength=1; maxLength=102 |
| ProxySignatureCode | simpleType | base=xs:string; 枚举=PS00 / PS01 |
| PtcptSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| QuoteOp | simpleType | base=xs:string; 枚举=0 / 1 |
| RelTp | simpleType | base=xs:string; 枚举=RT01 |
| SendRange | simpleType | base=xs:string; 枚举=0 / 1 |
| SettleType | simpleType | base=xs:string; 枚举=ST01 / ST02 |
| TdDirection | simpleType | base=xs:string; 枚举=TDD01 / TDD02 |
| YON | simpleType | base=xs:string; 枚举=0 / 1 |
| AppdInf | complexType |  |
| AppdList | complexType |  |
| Bill | complexType |  |
| BillList | complexType |  |
| BrAcctInf | complexType |  |
| CdAcctInf | complexType |  |
| CurrencyAndAmount | complexType |  |
| DccInf | complexType |  |
| Document | complexType |  |
| DraftBasicInf | complexType |  |
| ExtInf | complexType |  |
| ExtInfs | complexType |  |
| IoiReqInf | complexType |  |
| MainBody | complexType |  |
| MsgId | complexType |  |
| OrgnlMsgId | complexType |  |
| ReqFctInf | complexType |  |
| ReqFctInfList | complexType |  |
| ReqInf | complexType |  |
| RrIdRel | complexType |  |
