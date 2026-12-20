# NCP.001.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/NCP.001.002.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 23 |
| 全局简单类型数 | 16 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 73 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `RgtInf` | min=1 | max=1 | ref=`RgtInf`
    - `RgtInf` | min=1 | max=1
      - `RgtBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `RgtDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
    - `CdInfs` | min=1 | max=unbounded | ref=`CdInfs`
    - `CdInfs` | min=1 | max=1
      - `CdInf` | min=1 | max=1 | ref=`CdInf`
      - `CdInf` | min=1 | max=1
        - `CdType` | min=1 | max=1 | ref=`CdType`
        - `CdType` | min=1 | max=1；约束：base=xs:string; 枚举=AC01 / AC02
        - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
        - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `IssDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `DueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `AcptInf` | min=1 | max=1 | ref=`AcptInf`
      - `AcptInf` | min=1 | max=1
        - `AcptDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `Note` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `AcptPsnInf` | min=1 | max=1 | ref=`AcptPsnInf`
      - `AcptPsnInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `AcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
        - `SocCode` | min=1 | max=1 | type=`MaxMin18AlphaNumericSymbolText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\-]{1,18}
      - `DwrInf` | min=1 | max=1 | ref=`DwrInf`
      - `DwrInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `AcctSvcr` | min=0 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
        - `SocCode` | min=1 | max=1 | type=`MaxMin18AlphaNumericSymbolText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\-]{1,18}
      - `PyeeInf` | min=1 | max=1 | ref=`PyeeInf`
      - `PyeeInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `AcctSvcr` | min=0 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
        - `AcctBkName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `SocCode` | min=0 | max=1 | type=`MaxMin18AlphaNumericSymbolText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\-]{1,18}
      - `RlvBnkInf` | min=1 | max=1 | ref=`RlvBnkInf`
      - `RlvBnkInf` | min=1 | max=1
        - `AcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
      - `AddInfElmt` | min=1 | max=1 | ref=`AddInfElmt`
      - `AddInfElmt` | min=1 | max=1
        - `IndCls` | min=1 | max=1 | ref=`IndCls`
        - `IndCls` | min=1 | max=1；约束：base=xs:string; 枚举=A0000 / B0000 / C0000 / D0000 / E0000 / F0000 / G0000 / H0000 / I0000 / J0000 / K0000 / L0000 / M0000 / N0000 / O0000 / P0000 / Q0000 / R0000 / S0000 / T0000 / U0000
        - `CorpScale` | min=1 | max=1 | ref=`CorpScale`
        - `CorpScale` | min=1 | max=1；约束：base=xs:string; 枚举=SC00 / SC01 / SC02 / SC03 / SC04
        - `ArcFlag` | min=1 | max=1 | ref=`ArcFlag`
        - `ArcFlag` | min=1 | max=1；约束：base=xs:string; 枚举=0 / 1
        - `Area` | min=1 | max=1 | ref=`Area`
        - `Area` | min=1 | max=1；约束：base=xs:string; 枚举=11 / 12 / 13 / 14 / 15 / 21 / 22 / 23 / 31 / 32 / 33 / 34 / 35 / 36 / 37 / 41 / 42 / 43 / 44 / 45 / 46 / 50 / 51 / 52 / 53 / 54 / 61 / 62 / 63 / 64 / 65 / 71 / 81 / 82
        - `GrnFlag` | min=1 | max=1 | ref=`GrnFlag`
        - `GrnFlag` | min=1 | max=1；约束：base=xs:string; 枚举=0 / 1
      - `ImgInfs` | min=1 | max=1 | ref=`ImgInfs`
      - `ImgInfs` | min=1 | max=1
        - `ImgInf` | min=1 | max=1 | ref=`ImgInf`
        - `ImgInf` | min=1 | max=1
          - `ImgType` | min=1 | max=1 | ref=`ImgType`
          - `ImgType` | min=1 | max=1；约束：base=xs:string; 枚举=IM01 / IM03 / IM04 / IM05 / IM06 / IM07 / IM08 / IM09 / IM10
          - `ImgBtNo` | min=1 | max=1 | type=`MaxMin32AlphaNumericText`；约束：base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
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
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max3Text | simpleType | base=xs:string; minLength=1; maxLength=3 |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12} |
| MaxMin18AlphaNumericSymbolText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\\-]{1,18} |
| MaxMin32AlphaNumericText | simpleType | base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
