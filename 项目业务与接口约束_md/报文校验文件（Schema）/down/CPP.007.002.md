# CPP.007.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CPP.007.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 17 |
| 全局简单类型数 | 37 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 105 |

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
      - `PrcMsg` | min=1 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
    - `DiscInf` | min=0 | max=1 | ref=`DiscInf`
    - `DiscInf` | min=1 | max=1
      - `BasicInf` | min=1 | max=1 | ref=`BasicInf`
      - `BasicInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `SocCode` | min=1 | max=1 | type=`MaxMin18AlphaNumericText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{1,18}
        - `Status` | min=0 | max=1 | type=`RelStatus`；约束：base=xs:string; 枚举=DRS01 / DRS02
        - `LccCode` | min=0 | max=1 | type=`Max32Text`；约束：base=xs:string; minLength=1; maxLength=32
        - `PrCd` | min=1 | max=1 | type=`Province`；约束：base=xs:string; 枚举=11 / 12 / 31 / 50 / 13 / 14 / 21 / 22 / 23 / 32 / 33 / 34 / 35 / 36 / 37 / 41 / 42 / 43 / 44 / 45 / 46 / 51 / 52 / 53 / 61 / 62 / 63 / 15 / 54 / 64 / 65 / 81 / 82 / 71
        - `Addr` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Ctgy` | min=0 | max=1 | type=`MaxMin4NumericText`；约束：base=xs:string; minLength=4; maxLength=4; pattern=[0-9]{1,4}
        - `CorpTp` | min=0 | max=1 | type=`CorpTp`；约束：base=xs:string; 枚举=CT01 / CT02 / CT03 / CT04 / CT05 / CT06
        - `RegCap` | min=0 | max=1 | type=`CurrencyOfTenThous`
        - `IndCls` | min=1 | max=1 | type=`Industry`；约束：base=xs:string; 枚举=A0000 / B0000 / C0000 / D0000 / E0000 / F0000 / G0000 / H0000 / I0000 / J0000 / K0000 / L0000 / M0000 / N0000 / O0000 / P0000 / Q0000 / R0000 / S0000 / T0000 / U0000
        - `Busiinc` | min=0 | max=1 | type=`CurrencyOfTenThous`
        - `TotalAssets` | min=0 | max=1 | type=`CurrencyOfTenThous`
        - `Employees` | min=0 | max=1 | type=`Max20NumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[0-9]{1,20}
        - `CorpScale` | min=1 | max=1 | type=`CorpScale`；约束：base=xs:string; 枚举=SC00 / SC01 / SC02 / SC03 / SC04
        - `ArcFlag` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
        - `GrnFlag` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
        - `SciFlag` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
        - `PopFlag` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
        - `FctvDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
        - `XpryDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
        - `BusinessScope` | min=0 | max=1 | type=`Max500Text`；约束：base=xs:string; minLength=1; maxLength=500
        - `Note` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `AgentInf` | min=0 | max=1 | ref=`AgentInf`
      - `AgentInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
        - `DocNb` | min=1 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
        - `Tel` | min=0 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
        - `Email` | min=0 | max=1 | type=`Max75Text`；约束：base=xs:string; minLength=1; maxLength=75
      - `LegalInf` | min=0 | max=1 | ref=`LegalInf`
      - `LegalInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
        - `Nationality` | min=1 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
        - `DocTp` | min=1 | max=1 | type=`DocTp`；约束：base=xs:string; 枚举=DC01 / DC02 / DC03 / DC04
        - `DocNb` | min=1 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
        - `DocDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `DocDueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `Area` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `ShareholderInf` | min=0 | max=unbounded | ref=`ShareholderInf`
      - `ShareholderInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
        - `YieldRate` | min=0 | max=1 | type=`PercentRate`；约束：base=xs:string; pattern=([-]{0,1}\d{1,7})|([-]{0,1}\d{1,7}\.\d{1,6})
        - `DocTp` | min=1 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
        - `DocNb` | min=1 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
        - `DocDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `DocDueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `Area` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `BnfcInf` | min=0 | max=unbounded | ref=`BnfcInf`
      - `BnfcInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
        - `DocTp` | min=1 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
        - `DocNb` | min=1 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
        - `DocDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `DocDueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `Tel` | min=1 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
        - `Adr` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `InvInf` | min=0 | max=1 | ref=`InvInf`
      - `InvInf` | min=1 | max=1
        - `NeedInv` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=0 / 1
        - `InvType` | min=0 | max=1 | type=`InvTp`；约束：base=xs:string; 枚举=IT01 / IT02
        - `TaxerType` | min=0 | max=1 | type=`TaxpayerTp`；约束：base=xs:string; 枚举=TP01 / TP02
        - `TaxerName` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `TaxerCode` | min=0 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
        - `InvAddr` | min=0 | max=1 | type=`Max100Text`；约束：base=xs:string; minLength=1; maxLength=100
        - `Tel` | min=0 | max=1 | type=`Max20AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9\-]{1,20}
        - `AcctBkName` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Acct` | min=0 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
    - `AttInfCol` | min=0 | max=1 | ref=`AttInfCol`
    - `AttInfCol` | min=1 | max=1
      - `AttInf` | min=1 | max=80 | ref=`AttInf`
      - `AttInf` | min=1 | max=1
        - `AttType` | min=1 | max=1 | type=`AttTypeCode`；约束：base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT06 / FT07 / FT08 / FT09 / FT10
        - `AttBtNo` | min=1 | max=1 | type=`MaxMin32AlphaNumericText`；约束：base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `FileName` | min=1 | max=1 | type=`Max261Text`；约束：base=xs:string; minLength=1; maxLength=261
    - `CrtInf` | min=0 | max=1 | ref=`CrtInf`
    - `CrtInf` | min=1 | max=1
      - `CrtDate` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `CrtBrId` | min=1 | max=1 | type=`Max9AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `LtMdNm` | min=1 | max=1 | type=`Max90Text`；约束：base=xs:string; minLength=1; maxLength=90
      - `LtMdTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=1 | max=unbounded | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`PtcptSgntr`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| AttTypeCode | simpleType | base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT06 / FT07 / FT08 / FT09 / FT10 |
| CorpScale | simpleType | base=xs:string; 枚举=SC00 / SC01 / SC02 / SC03 / SC04 |
| CorpTp | simpleType | base=xs:string; 枚举=CT01 / CT02 / CT03 / CT04 / CT05 / CT06 |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| CurrencyOfTenThous_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,12})\|(\\d{1,12}\\.\\d{1,2}) |
| DocTp | simpleType | base=xs:string; 枚举=DC01 / DC02 / DC03 / DC04 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Industry | simpleType | base=xs:string; 枚举=A0000 / B0000 / C0000 / D0000 / E0000 / F0000 / G0000 / H0000 / I0000 / J0000 / K0000 / L0000 / M0000 / N0000 / O0000 / P0000 / Q0000 / R0000 / S0000 / T0000 / U0000 |
| InvTp | simpleType | base=xs:string; 枚举=IT01 / IT02 |
| Max100Text | simpleType | base=xs:string; minLength=1; maxLength=100 |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9\\-]{1,20} |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max20NumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[0-9]{1,20} |
| Max20Text | simpleType | base=xs:string; minLength=1; maxLength=20 |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max261Text | simpleType | base=xs:string; minLength=1; maxLength=261 |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max32Text | simpleType | base=xs:string; minLength=1; maxLength=32 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max75Text | simpleType | base=xs:string; minLength=1; maxLength=75 |
| Max90Text | simpleType | base=xs:string; minLength=1; maxLength=90 |
| Max9AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin18AlphaNumericText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{1,18} |
| MaxMin32AlphaNumericText | simpleType | base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| MaxMin4NumericText | simpleType | base=xs:string; minLength=4; maxLength=4; pattern=[0-9]{1,4} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| PercentRate | simpleType | base=xs:string; pattern=([-]{0,1}\\d{1,7})\|([-]{0,1}\\d{1,7}\\.\\d{1,6}) |
| Province | simpleType | base=xs:string; 枚举=11 / 12 / 31 / 50 / 13 / 14 / 21 / 22 / 23 / 32 / 33 / 34 / 35 / 36 / 37 / 41 / 42 / 43 / 44 / 45 / 46 / 51 / 52 / 53 / 61 / 62 / 63 / 15 / 54 / 64 / 65 / 81 / 82 / 71 |
| PtcptSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| RelStatus | simpleType | base=xs:string; 枚举=DRS01 / DRS02 |
| TaxpayerTp | simpleType | base=xs:string; 枚举=TP01 / TP02 |
| TypMrkCode | simpleType | base=xs:string; 枚举=0 / 1 |
| YON | simpleType | base=xs:string; 枚举=0 / 1 |
| CurrencyOfTenThous | complexType |  |
