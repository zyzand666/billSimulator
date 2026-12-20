# CES.033.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/CES.033.002.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 1 |
| 全局简单类型数 | 21 |
| 全局复杂类型数 | 9 |
| 构造成员引用数 | 31 |

## 根结构

- `Document` | min=1 | max=1 | type=`Document`
  - `MainBody` | min=1 | max=1 | type=`MainBody`
    - `MsgId` | min=1 | max=1 | type=`MsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `QuoteInf` | min=1 | max=1 | type=`QuoteInf`
      - `BusiType` | min=1 | max=1 | type=`BusiType`；约束：base=xs:string; 枚举=BT02
      - `TrdDir` | min=1 | max=1 | type=`CrDirection`；约束：base=xs:string; 枚举=CRD01 / CRD02
    - `SlfInf` | min=1 | max=1 | type=`SlfInf`
      - `ReqBranch` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `ProductId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `ReqUser` | min=1 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
    - `QuoteFctInf` | min=1 | max=1 | type=`QuoteFctInf`
      - `CdType` | min=1 | max=1 | type=`DraftTypeCode`；约束：base=xs:string; 枚举=AC01 / AC02
      - `CdMedia` | min=1 | max=1 | type=`CDMedia`；约束：base=xs:string; 枚举=ME01 / ME02
      - `TrdRate` | min=1 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(\d{1,1}\.\d{1,6})
      - `BuyAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `TenorDays` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `TenorCode` | min=1 | max=1 | type=`TenorCode`；约束：base=xs:string; 枚举=TM001 / TM007 / TM014 / TM030 / TM090 / TM180 / TM270 / TM360
      - `SetDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `SetDate2` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `SetSpeed` | min=1 | max=1 | type=`ClearSpeed`；约束：base=xs:string; 枚举=CS00
      - `SetMode` | min=1 | max=1 | type=`SettleType`；约束：base=xs:string; 枚举=ST01
      - `ClrTp` | min=1 | max=1 | type=`ClearType`；约束：base=xs:string; 枚举=CT01
      - `AcceptType` | min=0 | max=1 | type=`CreditType`；约束：base=xs:string; 枚举=201 / 202 / 203 / 204 / 205 / 206 / 207 / 208 / 301
      - `AcptbhType` | min=0 | max=1 | type=`CreditType`；约束：base=xs:string; 枚举=201 / 202 / 203 / 204 / 205 / 206 / 207 / 208 / 301
    - `ExtInfs` | min=0 | max=1 | type=`ExtInfs`
      - `ExtInf` | min=1 | max=500 | type=`ExtInf`
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `PtcptSgntr` | min=1 | max=1 | type=`PtcptSgntr`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| BusiType | simpleType | base=xs:string; 枚举=BT02 |
| CDMedia | simpleType | base=xs:string; 枚举=ME01 / ME02 |
| ClearSpeed | simpleType | base=xs:string; 枚举=CS00 |
| ClearType | simpleType | base=xs:string; 枚举=CT01 |
| CrDirection | simpleType | base=xs:string; 枚举=CRD01 / CRD02 |
| CreditType | simpleType | base=xs:string; 枚举=201 / 202 / 203 / 204 / 205 / 206 / 207 / 208 / 301 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DraftTypeCode | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| PercentageRate | simpleType | base=xs:string; pattern=(\\d{1,1}\\.\\d{1,6}) |
| PtcptSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| SettleType | simpleType | base=xs:string; 枚举=ST01 |
| TenorCode | simpleType | base=xs:string; 枚举=TM001 / TM007 / TM014 / TM030 / TM090 / TM180 / TM270 / TM360 |
| CurrencyAndAmount | complexType |  |
| Document | complexType |  |
| ExtInf | complexType |  |
| ExtInfs | complexType |  |
| MainBody | complexType |  |
| MsgId | complexType |  |
| QuoteFctInf | complexType |  |
| QuoteInf | complexType |  |
| SlfInf | complexType |  |
