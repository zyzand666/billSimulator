# CPP.023.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CPP.023.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 9 |
| 全局简单类型数 | 8 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 26 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `SenderInfo` | min=1 | max=1 | ref=`SenderInfo`
    - `SenderInfo` | min=1 | max=1
      - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6}
    - `ReqInfo` | min=0 | max=1 | ref=`ReqInfo`
    - `ReqInfo` | min=1 | max=1
      - `AttachReq` | min=1 | max=1 | type=`Max200AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=200; pattern=[a-zA-Z0-9\-,]{1,200}
      - `Note` | min=0 | max=1 | type=`Max500Text`；约束：base=xs:string; minLength=0; maxLength=500
    - `AttInfCol` | min=0 | max=1 | ref=`AttInfCol`
    - `AttInfCol` | min=1 | max=1
      - `AttInf` | min=1 | max=20 | ref=`AttInf`
      - `AttInf` | min=1 | max=1
        - `AttType` | min=1 | max=1 | type=`AttTypeCode`；约束：base=xs:string; 枚举=FT11 / FT12
        - `AttBtNo` | min=1 | max=1 | type=`MaxMin32AlphaNumericText`；约束：base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9\-]{32}
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=1 | max=unbounded | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=500
        - `Value` | min=1 | max=1

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| AttTypeCode | simpleType | base=xs:string; 枚举=FT11 / FT12 |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max200AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=200; pattern=[a-zA-Z0-9\\-,]{1,200} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=0; maxLength=500 |
| MaxMin32AlphaNumericText | simpleType | base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9\\-]{32} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6} |
