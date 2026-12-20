# MEM.009.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/MEM.009.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 19 |
| 全局简单类型数 | 33 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 82 |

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
    - `PrtPtInfs` | min=0 | max=1 | ref=`PrtPtInfs`
    - `PrtPtInfs` | min=1 | max=1
      - `Name` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `SocCode` | min=1 | max=1 | type=`MaxMin18AlphaNumericSymbolText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\-]{1,18}
    - `QryType` | min=0 | max=1 | type=`CustQryTp`；约束：base=xs:string; 枚举=CT01 / CT02
    - `RspnrInf` | min=0 | max=1 | ref=`RspnrInf`
    - `RspnrInf` | min=1 | max=1
      - `CorpAcctInfs` | min=0 | max=1 | ref=`CorpAcctInfs`
      - `CorpAcctInfs` | min=1 | max=1
        - `Qty` | min=1 | max=1 | type=`Max8NumericText`；约束：base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8}
        - `CorpAcctInf` | min=1 | max=unbounded | ref=`CorpAcctInf`
        - `CorpAcctInf` | min=1 | max=1
          - `AcctNm` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
          - `AcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{12}
          - `AutoClsFlag` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=1 / 0
          - `AcctType` | min=0 | max=1 | type=`AcctTp`；约束：base=xs:string; 枚举=AT01 / AT02 / AT03 / AT04 / AT05 / AT06
          - `AcctFctvDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
          - `AcctDueDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
          - `RegRcdDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
          - `AcctAgentInf` | min=0 | max=1 | ref=`AcctAgentInf`
          - `AcctAgentInf` | min=1 | max=1
            - `AcctAgentName` | min=0 | max=1 | type=`Max200Text`；约束：base=xs:string; minLength=1; maxLength=200
            - `AcctAgentPhone` | min=0 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
            - `AcctAgentCertiNum` | min=0 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
      - `CorpBasicInfs` | min=0 | max=1 | ref=`CorpBasicInfs`
      - `CorpBasicInfs` | min=1 | max=1
        - `CorpAttr` | min=1 | max=1 | ref=`CorpAttr`
        - `CorpAttr` | min=1 | max=1
          - `Name` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
          - `SocCode` | min=1 | max=1 | type=`MaxMin18AlphaNumericSymbolText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\-]{1,18}
          - `LccCode` | min=0 | max=1 | type=`Max32Text`；约束：base=xs:string; minLength=1; maxLength=32
          - `LeiCode` | min=0 | max=1 | type=`Max32Text`；约束：base=xs:string; minLength=1; maxLength=32
          - `Email` | min=0 | max=1 | type=`Max75Text`；约束：base=xs:string; minLength=1; maxLength=75
          - `ResiAddr` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
          - `MainBusiAddr` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `CorpProp` | min=1 | max=1 | ref=`CorpProp`
        - `CorpProp` | min=1 | max=1
          - `CorpScale` | min=0 | max=1 | type=`CorpScale`；约束：base=xs:string; 枚举=SC00 / SC01 / SC02 / SC03 / SC04
          - `IndCls` | min=0 | max=1 | type=`Industry`；约束：base=xs:string; 枚举=A0000 / B0000 / C0000 / D0000 / E0000 / F0000 / G0000 / H0000 / I0000 / J0000 / K0000 / L0000 / M0000 / N0000 / O0000 / P0000 / Q0000 / R0000 / S0000 / T0000 / U0000
          - `DrAcg` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=1 / 0
          - `IsGr` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=1 / 0
          - `CorpTp` | min=0 | max=1 | type=`CorpTp`；约束：base=xs:string; 枚举=CT01 / CT02 / CT03 / CT04 / CT05 / CT06
          - `IsTech` | min=0 | max=1 | type=`YON`；约束：base=xs:string; 枚举=1 / 0
        - `CorpCdtRatgsInf` | min=0 | max=1 | ref=`CorpCdtRatgsInf`
        - `CorpCdtRatgsInf` | min=1 | max=1
          - `CdtRatgs` | min=1 | max=1 | type=`CreditRatings`；约束：base=xs:string; pattern=[0-9a-zA-Z\+\-]{1,6}
          - `RatgSub` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
          - `RatgDueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `PsnInf` | min=1 | max=1 | ref=`PsnInf`
        - `PsnInf` | min=1 | max=1
          - `Name` | min=0 | max=1 | type=`Max200Text`；约束：base=xs:string; minLength=1; maxLength=200
          - `DocTp` | min=0 | max=1 | type=`DocTp`；约束：base=xs:string; 枚举=DC01 / DC02 / DC03 / DC04
          - `DocNb` | min=0 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
        - `AttInfCol` | min=0 | max=1 | ref=`AttInfCol`
        - `AttInfCol` | min=1 | max=1
          - `AttInf` | min=1 | max=unbounded | ref=`AttInf`
          - `AttInf` | min=1 | max=1
            - `AttType` | min=0 | max=1 | type=`AttTypeCode`；约束：base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT06 / FT07 / FT08
            - `AttBtNo` | min=1 | max=1 | type=`MaxMin32AlphaNumericText`；约束：base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{32}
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
| AcctTp | simpleType | base=xs:string; 枚举=AT01 / AT02 / AT03 / AT04 / AT05 / AT06 |
| AttTypeCode | simpleType | base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT06 / FT07 / FT08 |
| CorpScale | simpleType | base=xs:string; 枚举=SC00 / SC01 / SC02 / SC03 / SC04 |
| CorpTp | simpleType | base=xs:string; 枚举=CT01 / CT02 / CT03 / CT04 / CT05 / CT06 |
| CreditRatings | simpleType | base=xs:string; pattern=[0-9a-zA-Z\\+\\-]{1,6} |
| CustQryTp | simpleType | base=xs:string; 枚举=CT01 / CT02 |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| DocTp | simpleType | base=xs:string; 枚举=DC01 / DC02 / DC03 / DC04 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Industry | simpleType | base=xs:string; 枚举=A0000 / B0000 / C0000 / D0000 / E0000 / F0000 / G0000 / H0000 / I0000 / J0000 / K0000 / L0000 / M0000 / N0000 / O0000 / P0000 / Q0000 / R0000 / S0000 / T0000 / U0000 |
| Max1000Text | simpleType | base=xs:string; minLength=1; maxLength=1000 |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max200Text | simpleType | base=xs:string; minLength=1; maxLength=200 |
| Max20Text | simpleType | base=xs:string; minLength=1; maxLength=20 |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max32Text | simpleType | base=xs:string; minLength=1; maxLength=32 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max75Text | simpleType | base=xs:string; minLength=1; maxLength=75 |
| Max8NumericText | simpleType | base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8} |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{12} |
| MaxMin18AlphaNumericSymbolText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\\-]{1,18} |
| MaxMin32AlphaNumericText | simpleType | base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{32} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin8NumericText | simpleType | base=xs:string; minLength=8; maxLength=8; pattern=[0-9]{1,8} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| YON | simpleType | base=xs:string; 枚举=1 / 0 |
