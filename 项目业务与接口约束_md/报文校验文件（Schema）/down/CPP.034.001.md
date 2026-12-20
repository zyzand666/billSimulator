# CPP.034.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CPP.034.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 10 |
| 全局简单类型数 | 9 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 31 |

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
      - `BrInfs` | min=1 | max=1 | ref=`BrInfs`
      - `BrInfs` | min=1 | max=1
        - `BrInf` | min=1 | max=unbounded | ref=`BrInf`
        - `BrInf` | min=1 | max=1
          - `BrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
    - `DsctBusiInf` | min=1 | max=1 | ref=`DsctBusiInf`
    - `DsctBusiInf` | min=1 | max=1
      - `CdType` | min=0 | max=1 | type=`DraftTypeCode`；约束：base=xs:string; 枚举=AC01 / AC02
      - `TrdBgInf` | min=0 | max=1 | ref=`TrdBgInf`
      - `TrdBgInf` | min=1 | max=1
        - `Cont` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=1 / 0
        - `Inv` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=1 / 0
        - `Note` | min=0 | max=1 | type=`Max50Text`；约束：base=xs:string; minLength=1; maxLength=500
      - `ExclAcct` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=1 / 0
      - `OtherInf` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=500
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=1 | max=unbounded | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=500
        - `Value` | min=1 | max=1

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| DraftTypeCode | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=0; maxLength=500 |
| Max50Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9} |
| YON | simpleType | base=xs:string; 枚举=1 / 0 |
