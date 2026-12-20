# CES.034.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CES.034.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 1 |
| 全局简单类型数 | 26 |
| 全局复杂类型数 | 11 |
| 构造成员引用数 | 46 |

## 根结构

- `Document` | min=1 | max=1 | type=`Document`
  - `MainBody` | min=1 | max=1 | type=`MainBody`
    - `MsgId` | min=1 | max=1 | type=`MsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `DealInf` | min=1 | max=1 | type=`DealInf`
      - `DealId` | min=1 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
      - `TrdType` | min=1 | max=1 | type=`TradeType`；约束：base=xs:string; 枚举=TT02
      - `TrdDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `DealTime` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
      - `DealSta` | min=1 | max=1 | type=`DealStatus`；约束：base=xs:string; 枚举=DS01 / DS02 / DS03 / DS05
    - `QuoteInf` | min=1 | max=1 | type=`QuoteInf`
      - `QuoteId` | min=1 | max=1 | type=`MaxMin16AlphaNumericText`；约束：base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16}
      - `BusiType` | min=1 | max=1 | type=`BusiType`；约束：base=xs:string; 枚举=BT02
      - `TrdDir` | min=1 | max=1 | type=`CrDirection`；约束：base=xs:string; 枚举=CRD01 / CRD02
    - `SlfInf` | min=1 | max=1 | type=`SlfInf`
      - `ReqBranch` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `ProductId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `ReqUser` | min=1 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
    - `CpInf` | min=1 | max=1 | type=`CpInf`
      - `CpBranch` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `CpProductId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `CpUser` | min=1 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
    - `DealDetail` | min=1 | max=1 | type=`DealDetail`
      - `CdType` | min=1 | max=1 | type=`DraftTypeCode`；约束：base=xs:string; 枚举=AC01 / AC02
      - `CdMedia` | min=1 | max=1 | type=`CDMedia`；约束：base=xs:string; 枚举=ME01 / ME02
      - `BuyAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `TenorCode` | min=1 | max=1 | type=`TenorCode`；约束：base=xs:string; 枚举=TM000 / TM001 / TM007 / TM014 / TM030 / TM090 / TM180 / TM270 / TM360
      - `TenorDays` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `SetSpeed` | min=1 | max=1 | type=`ClearSpeed`；约束：base=xs:string; 枚举=CS00
      - `ClrTp` | min=1 | max=1 | type=`ClearType`；约束：base=xs:string; 枚举=CT01
      - `SetTime` | min=1 | max=1 | type=`ISOTime`；约束：base=xs:time
      - `SetMode` | min=1 | max=1 | type=`SettleType`；约束：base=xs:string; 枚举=ST01
      - `SetAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `SetAmt2` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `SetDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `SetDate2` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `TrdRate` | min=1 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(\d{1,1})|(\d{1,1}\.\d{1,6})
      - `PayInt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `YieldRate` | min=1 | max=1 | type=`PercentRate`；约束：base=xs:string; pattern=([\-]{0,1}\d{1,5})|([\-]{0,1}\d{1,5}\.\d{1,6})
      - `CloseTime` | min=1 | max=1 | type=`ISOTime`；约束：base=xs:time
    - `ExtInfs` | min=0 | max=1 | type=`ExtInfs`
      - `ExtInf` | min=1 | max=500 | type=`ExtInf`
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`PtcptSgntr`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| BusiType | simpleType | base=xs:string; 枚举=BT02 |
| CDMedia | simpleType | base=xs:string; 枚举=ME01 / ME02 |
| ClearSpeed | simpleType | base=xs:string; 枚举=CS00 |
| ClearType | simpleType | base=xs:string; 枚举=CT01 |
| CrDirection | simpleType | base=xs:string; 枚举=CRD01 / CRD02 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DealStatus | simpleType | base=xs:string; 枚举=DS01 / DS02 / DS03 / DS05 |
| DraftTypeCode | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| ISOTime | simpleType | base=xs:time |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin16AlphaNumericText | simpleType | base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| PercentRate | simpleType | base=xs:string; pattern=([\\-]{0,1}\\d{1,5})\|([\\-]{0,1}\\d{1,5}\\.\\d{1,6}) |
| PercentageRate | simpleType | base=xs:string; pattern=(\\d{1,1})\|(\\d{1,1}\\.\\d{1,6}) |
| PtcptSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| SettleType | simpleType | base=xs:string; 枚举=ST01 |
| TenorCode | simpleType | base=xs:string; 枚举=TM000 / TM001 / TM007 / TM014 / TM030 / TM090 / TM180 / TM270 / TM360 |
| TradeType | simpleType | base=xs:string; 枚举=TT02 |
| CpInf | complexType |  |
| CurrencyAndAmount | complexType |  |
| DealDetail | complexType |  |
| DealInf | complexType |  |
| Document | complexType |  |
| ExtInf | complexType |  |
| ExtInfs | complexType |  |
| MainBody | complexType |  |
| MsgId | complexType |  |
| QuoteInf | complexType |  |
| SlfInf | complexType |  |
