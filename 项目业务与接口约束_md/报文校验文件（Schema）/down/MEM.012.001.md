# MEM.012.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/MEM.012.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 14 |
| 全局简单类型数 | 38 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 55 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `OrgnlMsgId` | min=0 | max=1 | ref=`OrgnlMsgId`
    - `OrgnlMsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `BizCtrlInf` | min=0 | max=1 | ref=`BizCtrlInf`
    - `BizCtrlInf` | min=1 | max=1
      - `PrcCd` | min=1 | max=1 | type=`MaxMin9AlphaNumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `PrcMsg` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; maxLength=256
    - `RspnrInf` | min=0 | max=unbounded | ref=`RspnrInf`
    - `RspnrInf` | min=1 | max=1
      - `RspnrInfs` | min=0 | max=1 | ref=`RspnrInfs`
      - `RspnrInfs` | min=1 | max=1
        - `DrtPtcptInf` | min=0 | max=1 | ref=`DrtPtcptInf`
        - `DrtPtcptInf` | min=1 | max=1
          - `PtcptId` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
        - `NoDrtPtcptInf` | min=0 | max=1 | ref=`NoDrtPtcptInf`
        - `NoDrtPtcptInf` | min=1 | max=1
          - `Name` | min=0 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
          - `SocCode` | min=0 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
      - `CdtGrntInf` | min=0 | max=unbounded | ref=`CdtGrntInf`
      - `CdtGrntInf` | min=1 | max=1
        - `Tp` | min=1 | max=1 | type=`MaxMin2NumericText`；约束：base=xs:string; 枚举=01 / 02
        - `Amt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `Dt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `BrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `CorpCdtRatgsInf` | min=0 | max=unbounded | ref=`CorpCdtRatgsInf`
      - `CorpCdtRatgsInf` | min=1 | max=1
        - `CdtRatgs` | min=0 | max=1 | type=`CreditRatings`；约束：base=xs:string; pattern=[0-9a-zA-Z\+\-]{1,6}
        - `RatgSub` | min=0 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `RatgDueDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
        - `RgstAppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `CdtQryRspn` | min=0 | max=1 | ref=`CdtQryRspn`
      - `CdtQryRspn` | min=1 | max=1
        - `AccptdAmtSncThsYr` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `AccptdAmtAmtSncLastYr` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `AccptdAmtAmtSncLast5Yr` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `AccptdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `DshnrAmtSncThsYr` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `DshnrAmtSncLastYr` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `DshnrAmtSncLast5Yr` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `DshnrBal` | min=0 | max=1 | type=`CurrencyAndAmount`
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=1 | max=1 | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| BanEndorsementMarkCode | simpleType | base=xs:string; 枚举=PS01 |
| BusiCategory | simpleType | base=xs:string; 枚举=BS03 |
| CDMedia | simpleType | base=xs:string; 枚举=ME01 / ME02 |
| CdSource | simpleType | base=xs:string; 枚举=CS01 / CS02 / CS03 |
| CreditRatings | simpleType | base=xs:string; pattern=[0-9a-zA-Z\\+\\-]{1,6} |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; 枚举=CNY |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| DraftTypeCode | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| EndorTp | simpleType | base=xs:string |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; maxLength=150 |
| Max2000Text | simpleType | base=xs:string; maxLength=2000 |
| Max256Text | simpleType | base=xs:string; maxLength=256 |
| Max25Text | simpleType | base=xs:string; maxLength=25 |
| Max32AlphaNumericNoSymbolText | simpleType | base=xs:string; minLength=0; maxLength=32; pattern=[a-zA-Z0-9\\-]{0,32} |
| Max32AlphaNumericNoText | simpleType | base=xs:string; maxLength=32; pattern=[a-zA-Z0-9]{32} |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max5NumericText | simpleType | base=xs:string; maxLength=5; pattern=[0-9]{5} |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12} |
| MaxMin2NumericText | simpleType | base=xs:string; 枚举=01 / 02 |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30} |
| MaxMin32AlphaNumericText | simpleType | base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| MaxMin4AlphaNumericText | simpleType | base=xs:string; minLength=4; maxLength=4; pattern=[a-zA-Z0-9]{1,4} |
| MaxMin6AlphaNumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{1,6} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin9NumericNoText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| PercentageRate | simpleType | base=xs:string |
| SetDistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| SignUpMarkCode | simpleType | base=xs:string; 枚举=SU00 / SU01 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| StlResult | simpleType | base=xs:string; 枚举=R20 / R21 / R23 |
| CurrencyAndAmount | complexType |  |
