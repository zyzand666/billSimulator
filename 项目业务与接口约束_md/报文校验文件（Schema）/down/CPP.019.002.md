# CPP.019.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CPP.019.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 1 |
| 全局简单类型数 | 12 |
| 全局复杂类型数 | 7 |
| 构造成员引用数 | 18 |

## 根结构

- `Document` | min=1 | max=1 | type=`Document`
  - `MainBody` | min=1 | max=1 | type=`MainBody`
    - `MsgId` | min=1 | max=1 | type=`MsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `QuoteInf` | min=1 | max=1 | type=`QuoteInf`
      - `QuoteId` | min=1 | max=1 | type=`MaxMin16AlphaNumericText`；约束：base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16}
      - `BusiType` | min=1 | max=1 | type=`DCBusiType`；约束：base=xs:string; 枚举=RE4011
      - `QuoteSta` | min=1 | max=1 | type=`Max6AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=6; pattern=[a-zA-Z0-9]{1,6}
      - `PickTime` | min=0 | max=1 | type=`ISOTime`；约束：base=xs:time
    - `DiscountInf` | min=0 | max=1 | type=`DiscountInf`
      - `BranchId` | min=1 | max=1 | type=`Max9AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `UserId` | min=1 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
    - `ExtInfs` | min=0 | max=1 | type=`ExtInfs`
      - `ExtInf` | min=1 | max=unbounded | type=`ExtInf`
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`PtcptSgntr`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| DCBusiType | simpleType | base=xs:string; 枚举=RE4011 |
| ISODateTime | simpleType | base=xs:dateTime |
| ISOTime | simpleType | base=xs:time |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max6AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=6; pattern=[a-zA-Z0-9]{1,6} |
| Max9AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin16AlphaNumericText | simpleType | base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| PtcptSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| DiscountInf | complexType |  |
| Document | complexType |  |
| ExtInf | complexType |  |
| ExtInfs | complexType |  |
| MainBody | complexType |  |
| MsgId | complexType |  |
| QuoteInf | complexType |  |
