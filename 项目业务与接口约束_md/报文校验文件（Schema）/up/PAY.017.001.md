# PAY.017.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/PAY.017.001.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 13 |
| 全局简单类型数 | 25 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 54 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `BltInf` | min=1 | max=1 | ref=`BltInf`
    - `BltInf` | min=1 | max=1
      - `BltType` | min=1 | max=1 | type=`Max5Text`；约束：base=xs:string; minLength=1; maxLength=5
      - `Dt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
    - `OrdrInf` | min=1 | max=1 | ref=`OrdrInf`
    - `OrdrInf` | min=1 | max=1
      - `OrdrSource` | min=1 | max=1 | type=`OrdrSource`；约束：base=xs:string; 枚举=RS01 / RS02 / RS03 / RS04
      - `OrdrId` | min=1 | max=1 | type=`Max150AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=150; pattern=[a-zA-Z0-9]{1,150}
      - `OrdrType` | min=1 | max=1 | type=`OrdrType`；约束：base=xs:string; 枚举=ODT01 / ODT02 / ODT03 / ODT04
      - `OrdrDscrb` | min=0 | max=1 | type=`Max128Text`；约束：base=xs:string; minLength=1; maxLength=128
      - `OrdrAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
    - `PymntInf` | min=1 | max=1 | ref=`PymntInf`
    - `PymntInf` | min=1 | max=1
      - `DrftList` | min=0 | max=1 | ref=`DrftList`
      - `DrftList` | min=1 | max=1
        - `DrftBasicInf` | min=1 | max=unbounded | ref=`DrftBasicInf`
        - `DrftBasicInf` | min=1 | max=1
          - `CdNo` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30,30}
      - `Endrsr` | min=1 | max=1 | ref=`Endrsr`
      - `Endrsr` | min=1 | max=1
        - `EntrprsNm` | min=0 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `SocCode` | min=1 | max=1 | type=`MaxMin18AlphaNumericSymbolText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\-]{1,18}
        - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
        - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9}
        - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
        - `AcctName` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `RrIdRel` | min=0 | max=1 | ref=`RrIdRel`
      - `RrIdRel` | min=1 | max=1
        - `RelTp` | min=1 | max=1 | type=`RelTp`；约束：base=xs:string; 枚举=RT01
        - `CurBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9}
        - `OrgnlBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9}
      - `Endrsee` | min=1 | max=1 | ref=`Endrsee`
      - `Endrsee` | min=1 | max=1
        - `EntrprsNm` | min=0 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `SocCode` | min=1 | max=1 | type=`MaxMin18AlphaNumericSymbolText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\-]{1,18}
        - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
        - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9}
        - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
        - `AcctName` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `Rmrk` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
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
| BltInfCode | simpleType | base=xs:string; 枚举=BLT01 / BLT02 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DftTypeCode | simpleType | base=xs:string; 枚举=DT00 / DT01 / DT02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max128Text | simpleType | base=xs:string; minLength=1; maxLength=128 |
| Max150AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=150; pattern=[a-zA-Z0-9]{1,150} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{1,32} |
| Max35AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max5Text | simpleType | base=xs:string; minLength=1; maxLength=5 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin128Text | simpleType | base=xs:string; minLength=128; maxLength=128 |
| MaxMin18AlphaNumericSymbolText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\\-]{1,18} |
| MaxMin18AlphaNumericText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{1,18} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30,30} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9} |
| OrdrSource | simpleType | base=xs:string; 枚举=RS01 / RS02 / RS03 / RS04 |
| OrdrType | simpleType | base=xs:string; 枚举=ODT01 / ODT02 / ODT03 / ODT04 |
| RelTp | simpleType | base=xs:string; 枚举=RT01 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
