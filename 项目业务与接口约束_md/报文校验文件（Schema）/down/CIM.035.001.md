# CIM.035.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CIM.035.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 20 |
| 全局简单类型数 | 20 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 144 |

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
      - `PrcCd` | min=1 | max=1 | type=`MaxMin9AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `PrcMsg` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=0; maxLength=256
    - `SeqInf` | min=0 | max=1 | ref=`SeqInf`
    - `SeqInf` | min=1 | max=1
      - `SeqNb` | min=1 | max=1 | type=`Max8NumericText`；约束：base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8}
      - `NbOfSgmnts` | min=1 | max=1 | type=`Max8NumericText`；约束：base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8}
    - `DrftList` | min=0 | max=1 | ref=`DrftList`
    - `DrftList` | min=1 | max=1
      - `DraftInf` | min=1 | max=unbounded | ref=`DraftInf`
      - `DraftInf` | min=1 | max=1
        - `CdNo` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30}
        - `CdRange` | min=1 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=0; maxLength=25; pattern=|0|[0-9]{12},[0-9]{12}
        - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `CdType` | min=1 | max=1 | type=`DraftTypeCode`；约束：base=xs:string; 枚举=AC01 / AC02
        - `IssDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `DueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `DwrInf` | min=0 | max=1 | ref=`DwrInf`
        - `DwrInf` | min=1 | max=1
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
              - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=0; maxLength=150
              - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
              - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
        - `AcptPsnInf` | min=0 | max=1 | ref=`AcptPsnInf`
        - `AcptPsnInf` | min=1 | max=1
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
              - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=0; maxLength=150
              - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
              - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
        - `PyeeInf` | min=0 | max=1 | ref=`PyeeInf`
        - `PyeeInf` | min=1 | max=1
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
              - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=0; maxLength=150
              - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
              - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
        - `HldrInf` | min=0 | max=1 | ref=`HldrInf`
        - `HldrInf` | min=1 | max=1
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
              - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=0; maxLength=150
              - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
              - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
          - `RrIdRel` | min=0 | max=1 | ref=`RrIdRel`
          - `RrIdRel` | min=1 | max=1
            - `RelTp` | min=1 | max=1 | type=`RelTp`；约束：base=xs:string; 枚举=RT01
            - `CurBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
            - `OrgnlBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
          - `Note1` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=0; maxLength=150
        - `PlgeInf` | min=0 | max=1 | ref=`PlgeInf`
        - `PlgeInf` | min=1 | max=1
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
              - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=0; maxLength=150
              - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
              - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
          - `RrIdRel` | min=0 | max=1 | ref=`RrIdRel`
          - `RrIdRel` | min=1 | max=1
            - `RelTp` | min=1 | max=1 | type=`RelTp`；约束：base=xs:string; 枚举=RT01
            - `CurBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
            - `OrgnlBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
          - `Note2` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=0; maxLength=150
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=1 | max=unbounded | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=0; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; 枚举=CNY |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| DraftTypeCode | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=0; maxLength=150 |
| Max256Text | simpleType | base=xs:string; minLength=0; maxLength=256 |
| Max25Text | simpleType | base=xs:string; minLength=0; maxLength=25; pattern=\|0\|[0-9]{12},[0-9]{12} |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max8NumericText | simpleType | base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9} |
| RelTp | simpleType | base=xs:string; 枚举=RT01 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| YON | simpleType | base=xs:string; 枚举=1 / 0 |
| CurrencyAndAmount | complexType |  |
