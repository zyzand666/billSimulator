# PAM.004.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/PAM.004.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 8 |
| 全局简单类型数 | 13 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 32 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `CorpAttr` | min=1 | max=1 | ref=`CorpAttr`
    - `CorpAttr` | min=1 | max=1
      - `Name` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `SocCode` | min=1 | max=1 | type=`MaxMin18AlphaNumericSymbolText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\-]{1,18}
    - `AcmtAcctInfo` | min=1 | max=1 | ref=`AcmtAcctInfo`
    - `AcmtAcctInfo` | min=1 | max=1
      - `AcctInf` | min=1 | max=unbounded | ref=`AcctInf`
      - `AcctInf` | min=1 | max=1
        - `AcmtAcctTp` | min=1 | max=1 | type=`Max5NumericText`；约束：base=xs:string; minLength=1; maxLength=5; pattern=[0-9]{1,5}
        - `AcctNm` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `OpenBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `DistTp` | min=1 | max=1 | type=`DistTp`；约束：base=xs:string; 枚举=DT01 / DT02
        - `AcctGrantInfs` | min=0 | max=1 | type=`AcctGrantInf`；约束：base=xs:string; pattern=([CG0-9\|])*
        - `AcctSts` | min=1 | max=1 | type=`Max5NumericText`；约束：base=xs:string; minLength=1; maxLength=5; pattern=[0-9]{1,5}
        - `PrpserDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `PrpserUser` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `PrpserBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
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
| AcctGrantInf | simpleType | base=xs:string; pattern=([CG0-9\\\|])* |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max5NumericText | simpleType | base=xs:string; minLength=1; maxLength=5; pattern=[0-9]{1,5} |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin18AlphaNumericSymbolText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\\-]{1,18} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
