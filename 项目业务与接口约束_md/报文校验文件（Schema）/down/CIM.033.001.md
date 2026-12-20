# CIM.033.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CIM.033.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 20 |
| 全局简单类型数 | 29 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 103 |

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
    - `BizCtrlInf` | min=1 | max=1 | ref=`BizCtrlInf`
    - `BizCtrlInf` | min=1 | max=1
      - `PrcCd` | min=1 | max=1 | type=`MaxMin9AlphaNumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `PrcMsg` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
    - `DraftBasicInf` | min=0 | max=1 | ref=`DraftBasicInf`
    - `DraftBasicInf` | min=1 | max=1
      - `CdNo` | min=0 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30}
      - `CdRange` | min=0 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25
      - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `BillBeh` | min=1 | max=1 | type=`BillBeh`；约束：base=xs:string; 枚举=BB01 / BB02
      - `BillBehSeq` | min=0 | max=1 | type=`Max5NumericText`；约束：base=xs:string; minLength=1; maxLength=5; pattern=[0-9]{1,5}
      - `TraAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `TraMod` | min=0 | max=1 | type=`TraMod`；约束：base=xs:string; 枚举=TM01 / TM02 / TM03 / TM04
    - `SlfInf` | min=0 | max=1 | ref=`SlfInf`
    - `SlfInf` | min=1 | max=1
      - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `DrtPtcptInf` | min=0 | max=1 | ref=`DrtPtcptInf`
      - `DrtPtcptInf` | min=1 | max=1
        - `PtcptId` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
      - `NoDrtPtcptInf` | min=0 | max=1 | ref=`NoDrtPtcptInf`
      - `NoDrtPtcptInf` | min=1 | max=1
        - `Name` | min=0 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `SocCode` | min=0 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
        - `DistTp` | min=1 | max=1 | type=`DistTp`；约束：base=xs:string; 枚举=DT01 / DT02
        - `CdAcctInf` | min=0 | max=1 | ref=`CdAcctInf`
        - `CdAcctInf` | min=1 | max=1
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
        - `BrAcctInf` | min=0 | max=1 | ref=`BrAcctInf`
        - `BrAcctInf` | min=1 | max=1
          - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
          - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
    - `CpInf` | min=0 | max=1 | ref=`CpInf`
    - `CpInf` | min=1 | max=1
      - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `DrtPtcptInf` | min=0 | max=1 | ref=`DrtPtcptInf`
      - `DrtPtcptInf` | min=1 | max=1
        - `PtcptId` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
      - `NoDrtPtcptInf` | min=0 | max=1 | ref=`NoDrtPtcptInf`
      - `NoDrtPtcptInf` | min=1 | max=1
        - `Name` | min=0 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `SocCode` | min=0 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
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
      - `TraInfTyp` | min=1 | max=1 | type=`TraInfTp`；约束：base=xs:string; 枚举=TIT01 / TIT02
      - `TraMod` | min=0 | max=1 | type=`TraMod`；约束：base=xs:string; 枚举=TM01 / TM02 / TM03 / TM04
      - `ContNo` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `Dt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `ContAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `AnxNos` | min=0 | max=1 | ref=`AnxNos`
      - `AnxNos` | min=1 | max=1
        - `AnxNo` | min=1 | max=unbounded | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
    - `InvInf` | min=0 | max=unbounded | ref=`InvInf`
    - `InvInf` | min=1 | max=1
      - `CheckCode` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `InvNum` | min=1 | max=1 | type=`Max20NumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[0-9]{1,20}
      - `InvCd` | min=1 | max=1 | type=`Max12NumericText`；约束：base=xs:string; minLength=1; maxLength=12; pattern=[0-9]{1,12}
      - `InvAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `InvAmtTax` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `InvAmtNoTax` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `InvDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `InvTyp` | min=0 | max=1 | type=`InvTp`；约束：base=xs:string; 枚举=IT01 / IT02 / IT03
      - `InvAnxNos` | min=0 | max=1 | ref=`InvAnxNos`
      - `InvAnxNos` | min=1 | max=1
        - `InvAnxNo` | min=1 | max=unbounded | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `UsedTimes` | min=1 | max=1 | type=`Max5NumericText`；约束：base=xs:string; minLength=1; maxLength=5; pattern=[0-9]{1,5}
    - `OthVouInf` | min=0 | max=unbounded | ref=`OthVouInf`
    - `OthVouInf` | min=1 | max=1
      - `OthVouNum` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `OthVouPur` | min=1 | max=1 | type=`Max500Text`；约束：base=xs:string; minLength=1; maxLength=500
      - `OthVouNos` | min=1 | max=1 | ref=`OthVouNos`
      - `OthVouNos` | min=1 | max=1
        - `OthVouNo` | min=1 | max=unbounded | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
    - `IsVeriFic` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=1 / 0
    - `Notes` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=1 | max=unbounded | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| BillBeh | simpleType | base=xs:string; 枚举=BB01 / BB02 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; 枚举=CNY |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| InvTp | simpleType | base=xs:string; 枚举=IT01 / IT02 / IT03 |
| Max100NumericText | simpleType | base=xs:string; minLength=1; maxLength=100; pattern=[0-9]{1,100} |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max12NumericText | simpleType | base=xs:string; minLength=1; maxLength=12; pattern=[0-9]{1,12} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20NumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[0-9]{1,20} |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25 |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max5NumericText | simpleType | base=xs:string; minLength=1; maxLength=5; pattern=[0-9]{1,5} |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max8NumericText | simpleType | base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| TraInfTp | simpleType | base=xs:string; 枚举=TIT01 / TIT02 |
| TraMod | simpleType | base=xs:string; 枚举=TM01 / TM02 / TM03 / TM04 |
| YON | simpleType | base=xs:string; 枚举=1 / 0 |
| CurrencyAndAmount | complexType |  |
