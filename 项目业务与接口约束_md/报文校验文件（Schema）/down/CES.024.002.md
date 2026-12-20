# CES.024.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CES.024.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 9 |
| 全局简单类型数 | 15 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 38 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `ApplyAppInf` | min=1 | max=1 | ref=`ApplyAppInf`
    - `ApplyAppInf` | min=1 | max=1
      - `ApplyId` | min=1 | max=1 | type=`MaxMin17AlphaNumericText`；约束：base=xs:string; minLength=17; maxLength=17; pattern=[a-zA-Z0-9]{1,17}
      - `ApplyRelId` | min=0 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `BusiType` | min=1 | max=1 | type=`BusiType`；约束：base=xs:string; 枚举=RBT01 / RBT02
    - `ApprInf` | min=1 | max=1 | ref=`ApprInf`
    - `ApprInf` | min=1 | max=1
      - `CpBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `ApprResult` | min=1 | max=1 | type=`SignUpMarkCode`；约束：base=xs:string; 枚举=SU01
      - `AcptUsrId` | min=1 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
      - `AcptUsrName` | min=1 | max=1 | type=`Max50Text`；约束：base=xs:string; minLength=1; maxLength=50
      - `AcptUsrNote` | min=1 | max=1 | type=`Max300Text`；约束：base=xs:string; minLength=1; maxLength=300
      - `CompleteUsrId` | min=0 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
      - `CompleteUsrName` | min=0 | max=1 | type=`Max50Text`；约束：base=xs:string; minLength=1; maxLength=50
      - `CompleteUsrNote` | min=0 | max=1 | type=`Max300Text`；约束：base=xs:string; minLength=1; maxLength=300
      - `ApprovalUsrId` | min=0 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
      - `ApprovalUsrName` | min=0 | max=1 | type=`Max50Text`；约束：base=xs:string; minLength=1; maxLength=50
      - `ApprovalUsrNote` | min=0 | max=1 | type=`Max300Text`；约束：base=xs:string; minLength=1; maxLength=300
    - `Blist` | min=0 | max=1 | ref=`Blist`
    - `Blist` | min=1 | max=1
      - `Bill` | min=1 | max=unbounded | ref=`Bill`
      - `Bill` | min=1 | max=1
        - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
        - `CdRange` | min=0 | max=1 | type=`CdRangeType`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}|[0]
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=1 | max=unbounded | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| BusiType | simpleType | base=xs:string; 枚举=RBT01 / RBT02 |
| CdRangeType | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}\|[0] |
| ISODateTime | simpleType | base=xs:dateTime |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max300Text | simpleType | base=xs:string; minLength=1; maxLength=300 |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max50Text | simpleType | base=xs:string; minLength=1; maxLength=50 |
| MaxMin17AlphaNumericText | simpleType | base=xs:string; minLength=17; maxLength=17; pattern=[a-zA-Z0-9]{1,17} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| SignUpMarkCode | simpleType | base=xs:string; 枚举=SU01 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
