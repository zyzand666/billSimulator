# CPP.027.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CPP.027.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 15 |
| 全局简单类型数 | 18 |
| 全局复杂类型数 | 1 |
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
    - `BizCtrlInf` | min=1 | max=1 | ref=`BizCtrlInf`
    - `BizCtrlInf` | min=1 | max=1
      - `PrcCd` | min=1 | max=1 | type=`MaxMin9AlphaNumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `PrcMsg` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
    - `DsctInInf` | min=1 | max=1 | ref=`DsctInInf`
    - `DsctInInf` | min=1 | max=1
      - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `DrtPtcptInf` | min=0 | max=1 | ref=`DrtPtcptInf`
      - `DrtPtcptInf` | min=1 | max=1
        - `PtcptId` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
      - `NoDrtPtcptInf` | min=0 | max=1 | ref=`NoDrtPtcptInf`
      - `NoDrtPtcptInf` | min=1 | max=1
        - `Name` | min=0 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `SocCode` | min=0 | max=1 | type=`Max18AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=18; pattern=[a-zA-Z0-9\-]{1,18}
        - `DistTp` | min=1 | max=1 | type=`DistTp`；约束：base=xs:string; 枚举=DT01 / DT02
        - `CdAcctInf` | min=0 | max=1 | ref=`CdAcctInf`
        - `CdAcctInf` | min=1 | max=1
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
        - `BrAcctInf` | min=0 | max=1 | ref=`BrAcctInf`
        - `BrAcctInf` | min=1 | max=1
          - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
          - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `DiscInf` | min=1 | max=1 | ref=`DiscInf`
    - `DiscInf` | min=1 | max=1
      - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `BrkBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `Name` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `SocCode` | min=1 | max=1 | type=`Max18AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=18; pattern=[a-zA-Z0-9\-]{1,18}
    - `SignStatInfo` | min=0 | max=1 | ref=`SignStatInfo`
    - `SignStatInfo` | min=1 | max=1
      - `SignStatus` | min=1 | max=1 | type=`DsctSignStatus`；约束：base=xs:string; 枚举=ST01 / ST02 / ST03 / ST04 / ST05 / ST06 / ST07
      - `RjtRsn` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `DueTo` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
    - `CrdtInfo` | min=0 | max=1 | ref=`CrdtInfo`
    - `CrdtInfo` | min=1 | max=1
      - `Limit` | min=1 | max=1 | type=`CurrencyOfTenThous`
      - `Balance` | min=1 | max=1 | type=`CurrencyOfTenThous`
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=1 | max=unbounded | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`CdesSgntr`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| CdesSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| CurrencyOfTenThous_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,12})\|(\\d{1,12}\\.\\d{1,2}) |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| DsctSignStatus | simpleType | base=xs:string; 枚举=ST01 / ST02 / ST03 / ST04 / ST05 / ST06 / ST07 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max18AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=18; pattern=[a-zA-Z0-9\\-]{1,18} |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| CurrencyOfTenThous | complexType |  |
