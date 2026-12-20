# ABN.002.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/ABN.002.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 13 |
| 全局简单类型数 | 17 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 46 |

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
    - `AbnRsInf` | min=1 | max=1 | ref=`AbnRsInf`
    - `AbnRsInf` | min=1 | max=1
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
          - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
    - `AbnResult` | min=1 | max=1 | ref=`AbnResult`
    - `AbnResult` | min=1 | max=1
      - `AbnSts` | min=1 | max=1 | type=`AbnStt`；约束：base=xs:string; 枚举=AS01 / AS02 / AS03 / AS04
    - `DraftBasicInf` | min=1 | max=1 | ref=`DraftBasicInf`
    - `DraftBasicInf` | min=1 | max=1
      - `CdNo` | min=0 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30}
      - `CdRange` | min=0 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25
      - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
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
| AbnStt | simpleType | base=xs:string; 枚举=AS01 / AS02 / AS03 / AS04 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,10})\|(\\d{1,10}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25 |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
