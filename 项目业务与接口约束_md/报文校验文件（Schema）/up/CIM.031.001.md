# CIM.031.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/CIM.031.001.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 21 |
| 全局简单类型数 | 43 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 121 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `DraftBasicInf` | min=1 | max=1 | ref=`DraftBasicInf`
    - `DraftBasicInf` | min=1 | max=1
      - `CdNo` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30}
      - `CdRange` | min=1 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=0; maxLength=25; pattern=|0|[0-9]{12},[0-9]{12}
      - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `BillBeh` | min=1 | max=1 | type=`BillBeh`；约束：base=xs:string; 枚举=BB01 / BB02
      - `BillBehSeq` | min=0 | max=1 | type=`Max5NumericText`；约束：base=xs:string; minLength=0; maxLength=5; pattern=|[0-9]{1,5}
    - `RgstInf` | min=1 | max=1 | ref=`RgstInf`
    - `RgstInf` | min=1 | max=1
      - `RgstDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `RgstType` | min=1 | max=1 | type=`OperTp`；约束：base=xs:string; 枚举=OT01 / OT02 / OT03 / OT04
      - `TraAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `TraMod` | min=0 | max=1 | type=`TraMod`；约束：base=xs:string; 枚举=TM01 / TM02 / TM03 / TM04
    - `RgstPsnInf` | min=1 | max=1 | ref=`RgstPsnInf`
    - `RgstPsnInf` | min=1 | max=1
      - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6}
      - `DrtPtcptInf` | min=0 | max=1 | ref=`DrtPtcptInf`
      - `DrtPtcptInf` | min=1 | max=1
        - `PtcptId` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
      - `NoDrtPtcptInf` | min=0 | max=1 | ref=`NoDrtPtcptInf`
      - `NoDrtPtcptInf` | min=1 | max=1
        - `Name` | min=0 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `SocCode ` | min=0 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
        - `DistTp` | min=1 | max=1 | type=`DistTp`；约束：base=xs:string; 枚举=DT01 / DT02
        - `CdAcctInf` | min=0 | max=1 | ref=`CdAcctInf`
        - `CdAcctInf` | min=1 | max=1
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
        - `BrAcctInf` | min=0 | max=1 | ref=`BrAcctInf`
        - `BrAcctInf` | min=1 | max=1
          - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
          - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
    - `SgntrMk` | min=0 | max=1 | ref=`SgntrMk`
    - `SgntrMk` | min=1 | max=1
      - `PrxySgntr` | min=1 | max=1 | type=`ProxySignatureCode`；约束：base=xs:string; 枚举=PS00 / PS01
      - `PtcptSgntr` | min=0 | max=1 | type=`Max4000Text`；约束：base=xs:string; minLength=1; maxLength=4000
    - `SlfInf` | min=1 | max=1 | ref=`SlfInf`
    - `SlfInf` | min=1 | max=1
      - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6}
      - `DrtPtcptInf` | min=0 | max=1 | ref=`DrtPtcptInf`
      - `DrtPtcptInf` | min=1 | max=1
        - `PtcptId` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
      - `NoDrtPtcptInf` | min=0 | max=1 | ref=`NoDrtPtcptInf`
      - `NoDrtPtcptInf` | min=1 | max=1
        - `Name` | min=0 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `SocCode ` | min=0 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
        - `DistTp` | min=1 | max=1 | type=`DistTp`；约束：base=xs:string; 枚举=DT01 / DT02
        - `CdAcctInf` | min=0 | max=1 | ref=`CdAcctInf`
        - `CdAcctInf` | min=1 | max=1
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
        - `BrAcctInf` | min=0 | max=1 | ref=`BrAcctInf`
        - `BrAcctInf` | min=1 | max=1
          - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
          - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
    - `CpInf` | min=1 | max=1 | ref=`CpInf`
    - `CpInf` | min=1 | max=1
      - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6}
      - `DrtPtcptInf` | min=0 | max=1 | ref=`DrtPtcptInf`
      - `DrtPtcptInf` | min=1 | max=1
        - `PtcptId` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
      - `NoDrtPtcptInf` | min=0 | max=1 | ref=`NoDrtPtcptInf`
      - `NoDrtPtcptInf` | min=1 | max=1
        - `Name` | min=0 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `SocCode ` | min=0 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
        - `DistTp` | min=1 | max=1 | type=`DistTp`；约束：base=xs:string; 枚举=DT01 / DT02
        - `CdAcctInf` | min=0 | max=1 | ref=`CdAcctInf`
        - `CdAcctInf` | min=1 | max=1
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
        - `BrAcctInf` | min=0 | max=1 | ref=`BrAcctInf`
        - `BrAcctInf` | min=1 | max=1
          - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
          - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
    - `ContInf` | min=0 | max=unbounded | ref=`ContInf`
    - `ContInf` | min=1 | max=1
      - `ContType` | min=1 | max=1 | type=`TraInfTp`；约束：base=xs:string; 枚举=TIT01 / TIT02
      - `ContTraMod` | min=0 | max=1 | type=`TraMod`；约束：base=xs:string; 枚举=TM01 / TM02 / TM03 / TM04
      - `ContNo` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `Dt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `ContAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `AnxNos` | min=0 | max=1 | ref=`AnxNos`
      - `AnxNos` | min=1 | max=1
        - `AnxNo` | min=1 | max=unbounded | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
    - `InvInf` | min=0 | max=unbounded | ref=`InvInf`
    - `InvInf` | min=1 | max=1
      - `CheckCode` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `InvNum` | min=1 | max=1 | type=`Max20NumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[0-9]{1,20}
      - `InvCd` | min=0 | max=1 | type=`Max12NumericText`；约束：base=xs:string; minLength=1; maxLength=12; pattern=[0-9]{1,12}
      - `InvAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `InvAmtTax` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `InvAmtNoTax` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `InvDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `InvTyp` | min=0 | max=1 | type=`InvTp`；约束：base=xs:string; 枚举=IT01 / IT02 / IT03
      - `InvAnxNos` | min=0 | max=1 | ref=`InvAnxNos`
      - `InvAnxNos` | min=1 | max=1
        - `InvAnxNo` | min=1 | max=unbounded | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
    - `OthVouInf` | min=0 | max=unbounded | ref=`OthVouInf`
    - `OthVouInf` | min=1 | max=1
      - `OthVouNum` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `OthVouPur` | min=0 | max=1 | type=`Max500Text`；约束：base=xs:string; minLength=0; maxLength=500
      - `OthVouNos` | min=0 | max=1 | ref=`OthVouNos`
      - `OthVouNos` | min=1 | max=1
        - `OthVouNo` | min=1 | max=unbounded | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
    - `IsVeriFic` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=1 / 0
    - `Notes` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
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
| BanEndorsementMarkCode | simpleType | base=xs:string; 枚举=PS01 |
| BillBeh | simpleType | base=xs:string; 枚举=BB01 / BB02 |
| BusiCategory | simpleType | base=xs:string; 枚举=BS03 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| InvTp | simpleType | base=xs:string; 枚举=IT01 / IT02 / IT03 |
| Max100NumericText | simpleType | base=xs:string; minLength=0; maxLength=100; pattern=\|[0-9]{1,100} |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=0; maxLength=10; pattern=\|[a-zA-Z0-9]{1,10} |
| Max12NumericText | simpleType | base=xs:string; minLength=1; maxLength=12; pattern=[0-9]{1,12} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20NumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[0-9]{1,20} |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max25Text | simpleType | base=xs:string; minLength=0; maxLength=25; pattern=\|0\|[0-9]{12},[0-9]{12} |
| Max32AlphaNumericNoSymbolText | simpleType | base=xs:string; minLength=0; maxLength=32; pattern=[a-zA-Z0-9\\-]{0,32} |
| Max32AlphaNumericNoText | simpleType | base=xs:string; minLength=0; maxLength=32; pattern=[a-zA-Z0-9]{0,32} |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max4000Text | simpleType | base=xs:string; minLength=1; maxLength=4000 |
| Max500Text | simpleType | base=xs:string; minLength=0; maxLength=500 |
| Max5NumericText | simpleType | base=xs:string; minLength=0; maxLength=5; pattern=\|[0-9]{1,5} |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max8NumericText | simpleType | base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8} |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{12} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30} |
| MaxMin4AlphaNumericText | simpleType | base=xs:string; minLength=0; maxLength=4; pattern=[a-zA-Z0-9]{0,4} |
| MaxMin6AlphaNumericText | simpleType | base=xs:string; minLength=0; maxLength=6; pattern=[a-zA-Z0-9]{0,6} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=0; maxLength=9; pattern=[a-zA-Z0-9]{0,9} |
| MaxMin9NumericNoText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{0,9} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9} |
| OperTp | simpleType | base=xs:string; 枚举=OT01 / OT02 / OT03 / OT04 |
| PercentageRate | simpleType | base=xs:string |
| ProxySignatureCode | simpleType | base=xs:string; 枚举=PS00 / PS01 |
| SetDistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| SignUpMarkCode | simpleType | base=xs:string; 枚举=SU00 / SU01 / SU02 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| TraInfTp | simpleType | base=xs:string; 枚举=TIT01 / TIT02 |
| TraMod | simpleType | base=xs:string; 枚举=TM01 / TM02 / TM03 / TM04 |
| YON | simpleType | base=xs:string; 枚举=1 / 0 |
| CurrencyAndAmount | complexType |  |
