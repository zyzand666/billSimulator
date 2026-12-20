# CES.037.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CES.037.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 1 |
| 全局简单类型数 | 11 |
| 全局复杂类型数 | 6 |
| 构造成员引用数 | 16 |

## 根结构

- `Document` | min=1 | max=1 | type=`Document`
  - `MainBody` | min=1 | max=1 | type=`MainBody`
    - `MsgId` | min=1 | max=1 | type=`MsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `BusiInf` | min=1 | max=1 | type=`BusiInf`
      - `QuoteId` | min=1 | max=1 | type=`MaxMin16AlphaNumericText`；约束：base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16}
      - `BusiType` | min=1 | max=1 | type=`BusiType`；约束：base=xs:string; 枚举=BT01 / BT02 / BT03 / RBT01 / RBT02 / BT07
      - `TrdType` | min=1 | max=1 | type=`TradeType`；约束：base=xs:string; 枚举=TT01 / TT02 / TT03 / TT04
      - `QuoteSta` | min=0 | max=1 | type=`AmQuoteStatus`；约束：base=xs:string; 枚举=AQS01 / AQS02 / AQS03 / AQS04 / AQS05 / AQS06
      - `DealSta` | min=0 | max=1 | type=`DealStatus`；约束：base=xs:string; 枚举=DS01 / DS02 / DS03 / DS05
    - `ExtInfs` | min=0 | max=1 | type=`ExtInfs`
      - `ExtInf` | min=1 | max=500 | type=`ExtInf`
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`PtcptSgntr`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| AmQuoteStatus | simpleType | base=xs:string; 枚举=AQS01 / AQS02 / AQS03 / AQS04 / AQS05 / AQS06 |
| BusiType | simpleType | base=xs:string; 枚举=BT01 / BT02 / BT03 / RBT01 / RBT02 / BT07 |
| DealStatus | simpleType | base=xs:string; 枚举=DS01 / DS02 / DS03 / DS05 |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin16AlphaNumericText | simpleType | base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16} |
| PtcptSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| TradeType | simpleType | base=xs:string; 枚举=TT01 / TT02 / TT03 / TT04 |
| BusiInf | complexType |  |
| Document | complexType |  |
| ExtInf | complexType |  |
| ExtInfs | complexType |  |
| MainBody | complexType |  |
| MsgId | complexType |  |
