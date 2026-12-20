# NES.007.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/NES.007.001.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 20 |
| 全局简单类型数 | 28 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 96 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `DsctOutInf` | min=1 | max=1 | ref=`DsctOutInf`
    - `DsctOutInf` | min=1 | max=1
      - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6}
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
          - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `SgntrMk` | min=1 | max=1 | ref=`SgntrMk`
    - `SgntrMk` | min=1 | max=1
      - `PrxySgntr` | min=1 | max=1 | type=`ProxySignatureCode`；约束：base=xs:string; 枚举=PS01 / PS00
      - `PtcptSgntr` | min=0 | max=1 | type=`Max4000Text`；约束：base=xs:string; minLength=1; maxLength=4000
    - `RrIdRel` | min=0 | max=1 | ref=`RrIdRel`
    - `RrIdRel` | min=1 | max=1
      - `RelTp` | min=1 | max=1 | type=`RelTp`；约束：base=xs:string; 枚举=RT01
      - `CurBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `OrgnlBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `DraftBasicInf` | min=1 | max=1 | ref=`DraftBasicInf`
    - `DraftBasicInf` | min=1 | max=1
      - `CdNo` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30}
      - `CdRange` | min=1 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=0; maxLength=25; pattern=|0|[0-9]{12},[0-9]{12}
      - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
    - `BusiInf` | min=1 | max=1 | ref=`BusiInf`
    - `BusiInf` | min=1 | max=1
      - `Dt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `BusiCategory` | min=1 | max=1 | type=`BusiCategory`；约束：base=xs:string; 枚举=BC08 / BC09
      - `Note` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `BnedMtmrkInf` | min=0 | max=1 | ref=`BnedMtmrkInf`
      - `BnedMtmrkInf` | min=1 | max=1
        - `BnedMtmrk` | min=1 | max=1 | type=`BanEndorsementMarkCode`；约束：base=xs:string; 枚举=EM00 / EM01
      - `OtherOpInf` | min=0 | max=1 | ref=`OtherOpInf`
      - `OtherOpInf` | min=1 | max=1
        - `OtherOp` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `BtNoInf` | min=0 | max=1 | ref=`BtNoInf`
      - `BtNoInf` | min=1 | max=1
        - `BtNo` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `DsctRt` | min=1 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(0\.\d{1,6})|[0,1]{1}|1\.[0]{1,6}
      - `DsctInt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `DsctBBOpenDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `DsctBBDueDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
    - `DsctInInf` | min=1 | max=1 | ref=`DsctInInf`
    - `DsctInInf` | min=1 | max=1
      - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6}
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
          - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `SettleInf` | min=1 | max=1 | ref=`SettleInf`
    - `SettleInf` | min=1 | max=1
      - `SetMode` | min=1 | max=1 | type=`SettleType`；约束：base=xs:string; 枚举=ST01 / ST02
      - `ClrTp` | min=1 | max=1 | type=`ClearType`；约束：base=xs:string; 枚举=CT01 / CT02
      - `SetDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `SetAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `AcctInf` | min=0 | max=1 | ref=`AcctInf`
      - `AcctInf` | min=1 | max=1
        - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `AcctNo` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `BrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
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
| BanEndorsementMarkCode | simpleType | base=xs:string; 枚举=EM00 / EM01 |
| BusiCategory | simpleType | base=xs:string; 枚举=BC08 / BC09 |
| ClearType | simpleType | base=xs:string; 枚举=CT01 / CT02 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; 枚举=CNY |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max25Text | simpleType | base=xs:string; minLength=0; maxLength=25; pattern=\|0\|[0-9]{12},[0-9]{12} |
| Max32AlphaNumericNoSymbolText | simpleType | base=xs:string; minLength=0; maxLength=32; pattern=[a-zA-Z0-9\\-]{0,32} |
| Max32AlphaNumericNoText | simpleType | base=xs:string; minLength=0; maxLength=32; pattern=[a-zA-Z0-9]{0,32} |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max4000Text | simpleType | base=xs:string; minLength=1; maxLength=4000 |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{12} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6} |
| MaxMin9NumericNoText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{0,9} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| PercentageRate | simpleType | base=xs:string; pattern=(0\\.\\d{1,6})\|[0,1]{1}\|1\\.[0]{1,6} |
| ProxySignatureCode | simpleType | base=xs:string; 枚举=PS01 / PS00 |
| RelTp | simpleType | base=xs:string; 枚举=RT01 |
| SettleType | simpleType | base=xs:string; 枚举=ST01 / ST02 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
