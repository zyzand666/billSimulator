# CIM.004.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/CIM.004.002.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 14 |
| 全局简单类型数 | 21 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 56 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `OrgnlMsgId` | min=1 | max=1 | ref=`OrgnlMsgId`
    - `OrgnlMsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `SgnPsnInf` | min=0 | max=1 | ref=`SgnPsnInf`
    - `SgnPsnInf` | min=1 | max=1
      - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `DrtPtcptInf` | min=0 | max=1 | ref=`DrtPtcptInf`
      - `DrtPtcptInf` | min=1 | max=1
        - `PtcptId` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=0; maxLength=32; pattern=|[a-zA-Z0-9\-]{1,32}
      - `NoDrtPtcptInf` | min=0 | max=1 | ref=`NoDrtPtcptInf`
      - `NoDrtPtcptInf` | min=1 | max=1
        - `Name` | min=0 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `SocCode` | min=0 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=0; maxLength=32; pattern=|[a-zA-Z0-9\-]{1,32}
        - `DistTp` | min=1 | max=1 | type=`DistTp`；约束：base=xs:string; 枚举=DT01 / DT02
        - `CdAcctInf` | min=0 | max=1 | ref=`CdAcctInf`
        - `CdAcctInf` | min=1 | max=1
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=0; maxLength=32; pattern=|[a-zA-Z0-9\-]{1,32}
        - `BrAcctInf` | min=0 | max=1 | ref=`BrAcctInf`
        - `BrAcctInf` | min=1 | max=1
          - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=0; maxLength=32; pattern=|[a-zA-Z0-9]{1,32}
          - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=0; maxLength=9; pattern=|[0-9]{1,9}
    - `SgntrMk` | min=0 | max=1 | ref=`SgntrMk`
    - `SgntrMk` | min=1 | max=1
      - `PrxySgntr` | min=1 | max=1 | type=`ProxySignatureCode`；约束：base=xs:string; 枚举=PS00 / PS01
      - `PtcptSgntr` | min=0 | max=1 | type=`Max4000Text`；约束：base=xs:string; minLength=1; maxLength=4000
    - `RrIdRel` | min=0 | max=1 | ref=`RrIdRel`
    - `RrIdRel` | min=1 | max=1
      - `RelTp` | min=1 | max=1 | type=`RelTp`；约束：base=xs:string; 枚举=RT01
      - `CurBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=0; maxLength=9; pattern=|[0-9]{1,9}
      - `OrgnlBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=0; maxLength=9; pattern=|[0-9]{1,9}
    - `SgnUpInf` | min=1 | max=1 | ref=`SgnUpInf`
    - `SgnUpInf` | min=1 | max=1
      - `Dt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `SgnUpMk` | min=1 | max=1 | type=`SignUpMarkCode`；约束：base=xs:string; 枚举=SU00 / SU01 / SU02
      - `SgnUpCode` | min=0 | max=1 | type=`DishonorCode`；约束：base=xs:string; 枚举=CP01 / CP02 / CP03 / CP04 / CP05 / CP06 / CP07 / CP08 / CP09 / CP10 / CP11 / CP12 / CP13 / CP14 / CP15 / CP16 / CP17 / RR02 / RR03 / RR05 / EC00 / EC01 / EC02 / EC03
      - `OtherInf` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `UcondlConsgnmtMrk` | min=0 | max=1 | type=`ConsignmentCode`；约束：base=xs:string; 枚举=CC00 / CC01
      - `BtNo` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `AutoClsFlag` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=1 / 0
      - `Note` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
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
| ConsignmentCode | simpleType | base=xs:string; 枚举=CC00 / CC01 |
| DishonorCode | simpleType | base=xs:string; 枚举=CP01 / CP02 / CP03 / CP04 / CP05 / CP06 / CP07 / CP08 / CP09 / CP10 / CP11 / CP12 / CP13 / CP14 / CP15 / CP16 / CP17 / RR02 / RR03 / RR05 / EC00 / EC01 / EC02 / EC03 |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max300Text | simpleType | base=xs:string; minLength=1; maxLength=300 |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=0; maxLength=32; pattern=\|[a-zA-Z0-9\\-]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=0; maxLength=32; pattern=\|[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max4000Text | simpleType | base=xs:string; minLength=1; maxLength=4000 |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin4AlphaNumericText | simpleType | base=xs:string; minLength=4; maxLength=4; pattern=[a-zA-Z0-9]{1,4} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=0; maxLength=9; pattern=\|[0-9]{1,9} |
| ProxySignatureCode | simpleType | base=xs:string; 枚举=PS00 / PS01 |
| RelTp | simpleType | base=xs:string; 枚举=RT01 |
| SignUpMarkCode | simpleType | base=xs:string; 枚举=SU00 / SU01 / SU02 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| YON | simpleType | base=xs:string; 枚举=1 / 0 |
