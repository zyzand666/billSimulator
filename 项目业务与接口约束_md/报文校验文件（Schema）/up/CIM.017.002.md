# CIM.017.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/CIM.017.002.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 19 |
| 全局简单类型数 | 27 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 75 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `RegInf` | min=1 | max=1 | ref=`RegInf`
    - `RegInf` | min=1 | max=1
      - `RegDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `BusiType` | min=1 | max=1 | type=`AltrnTp`；约束：base=xs:string; 枚举=AT01 / AT02 / AT03
      - `InfoClass` | min=1 | max=1 | type=`InfoCls`；约束：base=xs:string; 枚举=IFC01 / IFC02 / IFC03
    - `AplPsnInf` | min=1 | max=1 | ref=`AplPsnInf`
    - `AplPsnInf` | min=1 | max=1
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
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
          - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
    - `DraftBasicInf` | min=1 | max=1 | ref=`DraftBasicInf`
    - `DraftBasicInf` | min=1 | max=1
      - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
      - `CdRange` | min=0 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=0; maxLength=25; pattern=|0|[0-9]{12},[0-9]{12}
      - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
    - `DraftInf` | min=1 | max=1 | ref=`DraftInf`
    - `DraftInf` | min=1 | max=1
      - `CdMedia` | min=1 | max=1 | type=`CDMedia`；约束：base=xs:string; 枚举=ME01 / ME02
      - `CdType` | min=1 | max=1 | type=`DraftTypeCode`；约束：base=xs:string; 枚举=AC01 / AC02
      - `CdSource` | min=0 | max=1 | type=`CdSource`；约束：base=xs:string; 枚举=CS01 / CS02 / CS03
      - `IssDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `DueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `Note` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `Instr` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
    - `RrIdRel` | min=0 | max=1 | ref=`RrIdRel`
    - `RrIdRel` | min=1 | max=1
      - `RelTp` | min=1 | max=1 | type=`RelTp`；约束：base=xs:string; 枚举=RT01
      - `CurBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
      - `OrgnlBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
    - `CdSupplInf` | min=0 | max=1 | ref=`CdSupplInf`
    - `CdSupplInf` | min=1 | max=1
      - `RqScale` | min=0 | max=1 | type=`CorpScale`；约束：base=xs:string; 枚举=SC00 / SC01 / SC02 / SC03 / SC04
      - `RqIndclass` | min=0 | max=1 | type=`Industry`；约束：base=xs:string; 枚举=A0000 / B0000 / C0000 / D0000 / E0000 / F0000 / G0000 / H0000 / I0000 / J0000 / K0000 / L0000 / M0000 / N0000 / O0000 / P0000 / Q0000 / R0000 / S0000 / T0000 / U0000
      - `Rqflag` | min=0 | max=1 | type=`MaxMin3YONGroup`；约束：base=xs:string; pattern=[0,1]{3}
    - `RqLabelSet` | min=0 | max=1 | ref=`RqLabelSet`
    - `RqLabelSet` | min=1 | max=1
      - `LabelInfo` | min=1 | max=unbounded | ref=`LabelInfo`
      - `LabelInfo` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value1` | min=1 | max=1 | type=`Value1Tp`；约束：base=xs:string; 枚举=GR001 / OT004 / OT005 / OT006 / OT007 / OT008
        - `Value2` | min=0 | max=1 | type=`Max500Text`；约束：base=xs:string; minLength=0; maxLength=500
        - `AttInfCol` | min=0 | max=1 | ref=`AttInfCol`
        - `AttInfCol` | min=1 | max=1
          - `AttInf` | min=1 | max=unbounded | ref=`AttInf`
          - `AttInf` | min=1 | max=1
            - `AttBtNo` | min=1 | max=1 | type=`MaxMin32AlphaNumericText`；约束：base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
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
| AltrnTp | simpleType | base=xs:string; 枚举=AT01 / AT02 / AT03 |
| CDMedia | simpleType | base=xs:string; 枚举=ME01 / ME02 |
| CdSource | simpleType | base=xs:string; 枚举=CS01 / CS02 / CS03 |
| CorpScale | simpleType | base=xs:string; 枚举=SC00 / SC01 / SC02 / SC03 / SC04 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| DraftTypeCode | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Industry | simpleType | base=xs:string; 枚举=A0000 / B0000 / C0000 / D0000 / E0000 / F0000 / G0000 / H0000 / I0000 / J0000 / K0000 / L0000 / M0000 / N0000 / O0000 / P0000 / Q0000 / R0000 / S0000 / T0000 / U0000 |
| InfoCls | simpleType | base=xs:string; 枚举=IFC01 / IFC02 / IFC03 |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max25Text | simpleType | base=xs:string; minLength=0; maxLength=25; pattern=\|0\|[0-9]{12},[0-9]{12} |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=0; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin32AlphaNumericText | simpleType | base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| MaxMin3YONGroup | simpleType | base=xs:string; pattern=[0,1]{3} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9} |
| RelTp | simpleType | base=xs:string; 枚举=RT01 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| Value1Tp | simpleType | base=xs:string; 枚举=GR001 / OT004 / OT005 / OT006 / OT007 / OT008 |
| CurrencyAndAmount | complexType |  |
