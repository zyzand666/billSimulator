# PAM.001.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/PAM.001.001.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 10 |
| 全局简单类型数 | 12 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 39 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `AcmtBizInfo` | min=1 | max=1 | ref=`AcmtBizInfo`
    - `AcmtBizInfo` | min=1 | max=1
      - `AcmtOperTp` | min=1 | max=1 | type=`Max5NumericText`；约束：base=xs:string; minLength=1; maxLength=5; pattern=[0-9]{1,5}
      - `AcmtAcctTp` | min=1 | max=1 | type=`Max5NumericText`；约束：base=xs:string; minLength=1; maxLength=5; pattern=[0-9]{1,5}
      - `DistTp` | min=1 | max=1 | type=`DistTp`；约束：base=xs:string; 枚举=DT01 / DT02
    - `CorpAttr` | min=1 | max=1 | ref=`CorpAttr`
    - `CorpAttr` | min=1 | max=1
      - `Name` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `SocCode` | min=1 | max=1 | type=`MaxMin18AlphaNumericSymbolText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\-]{1,18}
    - `AcmtAcctInfo` | min=1 | max=unbounded | ref=`AcmtAcctInfo`
    - `AcmtAcctInfo` | min=1 | max=1
      - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `AcctNm` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `OpenBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `AcmtAcctInfoNew` | min=0 | max=1 | ref=`AcmtAcctInfoNew`
    - `AcmtAcctInfoNew` | min=1 | max=1
      - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `AcctNm` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `OpenBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `PrpserInfo` | min=1 | max=1 | ref=`PrpserInfo`
    - `PrpserInfo` | min=1 | max=1
      - `PrpserUser` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `PrpserBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=1 | max=unbounded | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `PtcptSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max5NumericText | simpleType | base=xs:string; minLength=1; maxLength=5; pattern=[0-9]{1,5} |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin18AlphaNumericSymbolText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\\-]{1,18} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
