# CES.012.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CES.012.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 1 |
| 全局简单类型数 | 10 |
| 全局复杂类型数 | 7 |
| 构造成员引用数 | 15 |

## 根结构

- `Document` | min=1 | max=1 | type=`Document`
  - `MainBody` | min=1 | max=1 | type=`MainBody`
    - `MsgId` | min=1 | max=1 | type=`MsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `QuoteInf` | min=1 | max=1 | type=`QuoteInf`
      - `QuoteId` | min=1 | max=1 | type=`MaxMin16AlphaNumericText`；约束：base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{16}
      - `BusiType` | min=1 | max=1 | type=`BusiType`；约束：base=xs:string; 枚举=BT01 / BT02 / BT03
    - `RefInf` | min=1 | max=1 | type=`RefInf`
      - `RefCmd` | min=1 | max=1 | type=`RefCmd`；约束：base=xs:string; 枚举=0 / 1
    - `ExtInfs` | min=0 | max=1 | type=`ExtInfs`
      - `ExtInf` | min=1 | max=500 | type=`ExtInf`
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`CdesSgntr`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| BusiType | simpleType | base=xs:string; 枚举=BT01 / BT02 / BT03 |
| CdesSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| ISODateTime | simpleType | base=xs:dateTime |
| Max1000Text | simpleType | base=xs:string; minLength=0; maxLength=1000 |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max9Text | simpleType | base=xs:string; minLength=1; maxLength=9 |
| MaxMin16AlphaNumericText | simpleType | base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{16} |
| RefCmd | simpleType | base=xs:string; 枚举=0 / 1 |
| Document | complexType |  |
| ExtInf | complexType |  |
| ExtInfs | complexType |  |
| MainBody | complexType |  |
| MsgId | complexType |  |
| QuoteInf | complexType |  |
| RefInf | complexType |  |
