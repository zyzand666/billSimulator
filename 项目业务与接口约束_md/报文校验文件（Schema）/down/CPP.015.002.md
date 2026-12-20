# CPP.015.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CPP.015.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 1 |
| 全局简单类型数 | 24 |
| 全局复杂类型数 | 12 |
| 构造成员引用数 | 42 |

## 根结构

- `Document` | min=1 | max=1 | type=`Document`
  - `MainBody` | min=1 | max=1 | type=`MainBody`
    - `MsgId` | min=1 | max=1 | type=`MsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `OrgnlMsgId` | min=0 | max=1 | type=`OrgnlMsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `QuoteInf` | min=1 | max=1 | type=`QuoteInf`
      - `QuoteId` | min=1 | max=1 | type=`MaxMin16AlphaNumericText`；约束：base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{16,16}
      - `BusiType` | min=1 | max=1 | type=`DCBusiType`；约束：base=xs:string; 枚举=RE4011
    - `DccInf` | min=1 | max=1 | type=`DccInf`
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
      - `AllowFlag` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
      - `SumAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `TrdRate` | min=1 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(0\.\d{1,6})|[0,1]{1}|1\.[0]{1,6}
      - `TenorDays` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
    - `Blist` | min=1 | max=1 | type=`Blist`
      - `Bill` | min=1 | max=1 | type=`Bill`
        - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
        - `CdRange` | min=0 | max=1 | type=`CdRangeType`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}|[0]
        - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `DueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `MatDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `PayName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `AcptSvcrBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `ExtInfs` | min=0 | max=1 | type=`ExtInfs`
      - `ExtInf` | min=1 | max=unbounded | type=`ExtInf`
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=50
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`PtcptSgntr`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| CdMedia | simpleType | base=xs:string; 枚举=ME01 / ME02 |
| CdRangeType | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}\|[0] |
| CdSource | simpleType | base=xs:string; 枚举=CS01 / CS02 / CS03 |
| CorpScale | simpleType | base=xs:string; 枚举=SC00 / SC01 / SC02 / SC03 / SC04 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DCBusiType | simpleType | base=xs:string; 枚举=RE4011 |
| DraftTypeCode | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Industry | simpleType | base=xs:string; 枚举=A0000 / B0000 / C0000 / D0000 / E0000 / F0000 / G0000 / H0000 / I0000 / J0000 / K0000 / L0000 / M0000 / N0000 / O0000 / P0000 / Q0000 / R0000 / S0000 / T0000 / U0000 |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10} |
| Max14NumericText | simpleType | base=xs:string; minLength=1; maxLength=14; pattern=[0-9]{1,14} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=50 |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=0; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin16AlphaNumericText | simpleType | base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{16,16} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| PercentageRate | simpleType | base=xs:string; pattern=(0\\.\\d{1,6})\|[0,1]{1}\|1\\.[0]{1,6} |
| Province | simpleType | base=xs:string; minLength=2; maxLength=2; pattern=[0-9]{1,2} |
| PtcptSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| YON | simpleType | base=xs:string; 枚举=0 / 1 |
| Bill | complexType |  |
| Blist | complexType |  |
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
