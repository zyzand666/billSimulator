# CCM.008.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CCM.008.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 8 |
| 全局简单类型数 | 9 |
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
    - `Sndr` | min=1 | max=1 | ref=`Sndr`
    - `Sndr` | min=1 | max=1
      - `MbrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `BrId` | min=0 | max=1 | type=`Max9NumericText`；约束：base=xs:string; minLength=1; maxLength=9; pattern=[0-9]{1,9}
    - `Rcvr` | min=1 | max=1 | ref=`Rcvr`
    - `Rcvr` | min=1 | max=1
      - `MbrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `RvBrId` | min=0 | max=1 | type=`Max9NumericText`；约束：base=xs:string; minLength=1; maxLength=9; pattern=[0-9]{1,9}
    - `MsgCnts` | min=1 | max=1 | ref=`MsgCnts`
    - `MsgCnts` | min=1 | max=1
      - `Cnts` | min=1 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=1; maxLength=1000
      - `Att` | min=0 | max=1 | type=`AttFile`；约束：base=xs:string; minLength=1; maxLength=2097152
      - `FileSuffix` | min=0 | max=1 | type=`Max4AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=4; pattern=[a-zA-Z0-9]{1,4}
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=1 | max=unbounded | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| AttFile | simpleType | base=xs:string; minLength=1; maxLength=2097152 |
| ISODateTime | simpleType | base=xs:dateTime |
| Max1000Text | simpleType | base=xs:string; minLength=1; maxLength=1000 |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max4AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=4; pattern=[a-zA-Z0-9]{1,4} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max9NumericText | simpleType | base=xs:string; minLength=1; maxLength=9; pattern=[0-9]{1,9} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
