# CES.036.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/CES.036.002.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 1 |
| 全局简单类型数 | 13 |
| 全局复杂类型数 | 6 |
| 构造成员引用数 | 20 |

## 根结构

- `Document` | min=1 | max=1 | type=`Document`
  - `MainBody` | min=1 | max=1 | type=`MainBody`
    - `MsgId` | min=1 | max=1 | type=`MsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `CxlPropsr` | min=1 | max=1 | type=`CxlPropsr`
      - `ReqId` | min=1 | max=1 | type=`MaxMin16AlphaNumericText`；约束：base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16}
      - `BusiType` | min=1 | max=1 | type=`BusiType`；约束：base=xs:string; 枚举=BT02
      - `TrdDir` | min=1 | max=1 | type=`CrDirection`；约束：base=xs:string; 枚举=CRD01 / CRD02
      - `CdType` | min=1 | max=1 | type=`DraftTypeCode`；约束：base=xs:string; 枚举=AC01 / AC02
      - `CdMedia` | min=1 | max=1 | type=`CDMedia`；约束：base=xs:string; 枚举=ME01 / ME02
      - `TenorCode` | min=1 | max=1 | type=`TenorCode`；约束：base=xs:string; 枚举=TM001 / TM007 / TM014 / TM030 / TM090 / TM180 / TM270 / TM360
      - `ReqBranch` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `ProductId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `UserId` | min=1 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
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
| CrDirection | simpleType | base=xs:string; 枚举=CRD01 / CRD02 |
| DraftTypeCode | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| ISODateTime | simpleType | base=xs:dateTime |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin16AlphaNumericText | simpleType | base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| PtcptSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| TenorCode | simpleType | base=xs:string; 枚举=TM001 / TM007 / TM014 / TM030 / TM090 / TM180 / TM270 / TM360 |
| CxlPropsr | complexType |  |
| Document | complexType |  |
| ExtInf | complexType |  |
| ExtInfs | complexType |  |
| MainBody | complexType |  |
| MsgId | complexType |  |
