# MEM.003.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/MEM.003.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 6 |
| 全局简单类型数 | 18 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 33 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `TrdrInfElmt` | min=1 | max=unbounded | ref=`TrdrInfElmt`
    - `TrdrInfElmt` | min=1 | max=1
      - `AltrnTp` | min=1 | max=1 | type=`AltrnTp`；约束：base=xs:string; 枚举=AT01 / AT02
      - `AltrnTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
      - `MbrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `BrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `UsrId` | min=1 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
      - `UsrTp` | min=1 | max=1 | type=`UserType`；约束：base=xs:string; 枚举=UT01 / UT02 / UT03 / UT04
      - `UsrRole` | min=1 | max=1 | type=`UserRole`；约束：base=xs:string; 枚举=UR01 / UR02
      - `UsrNm` | min=1 | max=1 | type=`Max50Text`；约束：base=xs:string; minLength=1; maxLength=50
      - `UsrSts` | min=1 | max=1 | type=`UserStatus`；约束：base=xs:string; 枚举=US01 / US02 / US03 / US04
      - `Addr` | min=0 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `Tel` | min=0 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[-0-9]{1,20}
      - `CelPubMk` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=1 / 0
      - `Cel` | min=0 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[-0-9]{1,20}
      - `Personalized` | min=0 | max=1 | type=`Max300Text`；约束：base=xs:string; minLength=1; maxLength=300
      - `Email` | min=0 | max=1 | type=`Max75Text`；约束：base=xs:string; minLength=1; maxLength=75
      - `Note1` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `Note2` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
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
| AltrnTp | simpleType | base=xs:string; 枚举=AT01 / AT02 |
| ISODateTime | simpleType | base=xs:dateTime |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20Text | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[-0-9]{1,20} |
| Max300Text | simpleType | base=xs:string; minLength=1; maxLength=300 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max50Text | simpleType | base=xs:string; minLength=1; maxLength=50 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max75Text | simpleType | base=xs:string; minLength=1; maxLength=75 |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| UserRole | simpleType | base=xs:string; 枚举=UR01 / UR02 |
| UserStatus | simpleType | base=xs:string; 枚举=US01 / US02 / US03 / US04 |
| UserType | simpleType | base=xs:string; 枚举=UT01 / UT02 / UT03 / UT04 |
| YON | simpleType | base=xs:string; 枚举=1 / 0 |
