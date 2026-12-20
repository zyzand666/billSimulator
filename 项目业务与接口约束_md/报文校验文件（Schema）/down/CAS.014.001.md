# CAS.014.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CAS.014.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 14 |
| 全局简单类型数 | 24 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 67 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `BrCorpInf` | min=1 | max=1 | ref=`BrCorpInf`
    - `BrCorpInf` | min=1 | max=1
      - `BrCorpId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `ClrInf` | min=1 | max=1 | ref=`ClrInf`
    - `ClrInf` | min=1 | max=1
      - `ClrDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `ClrCct` | min=1 | max=1 | type=`MaxMin3NumericText`；约束：base=xs:string; minLength=3; maxLength=3; pattern=[0-9]{1,3}
      - `ClrNo` | min=1 | max=1 | type=`Max20NumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[0-9]{1,20}
    - `BtchInf` | min=1 | max=1 | ref=`BtchInf`
    - `BtchInf` | min=1 | max=1
      - `PayInf` | min=1 | max=1 | ref=`PayInf`
      - `PayInf` | min=1 | max=1
        - `PayDrftNm` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
        - `PaySuccDrftNm` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
        - `PayFailDrftNm` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
        - `PaySumAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `PaySuccDrftAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `PayFailDrftAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `PayInnerSumAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `PayInnerSumNm` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
        - `PayActlSumAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `RcvInf` | min=1 | max=1 | ref=`RcvInf`
      - `RcvInf` | min=1 | max=1
        - `RcvDrftNm` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
        - `RcvSuccDrftNm` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
        - `RcvFailDrftNm` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
        - `RcvSumAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `RcvSuccDrftAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `RcvFailDrftAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `RcvInnerSumAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `RcvInnerSumNm` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
        - `RcvActlSumAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `CcpcMsgInf` | min=0 | max=1 | ref=`CcpcMsgInf`
      - `CcpcMsgInf` | min=1 | max=1
        - `PayCcpcMsgId` | min=0 | max=unbounded | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
        - `PayCcpcSumAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `RcvCcpcMsgId` | min=0 | max=unbounded | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
        - `RcvCcpcSumAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
    - `Sgmntn` | min=1 | max=1 | ref=`Sgmntn`
    - `Sgmntn` | min=1 | max=1
      - `SeqNb` | min=1 | max=1 | type=`MaxMin8NumericText`；约束：base=xs:string; minLength=8; maxLength=8; pattern=[0-9]{1,8}
      - `NbOfSgmnts` | min=1 | max=1 | type=`MaxMin8NumericText`；约束：base=xs:string; minLength=8; maxLength=8; pattern=[0-9]{1,8}
      - `Blist` | min=0 | max=1 | ref=`Blist`
      - `Blist` | min=1 | max=1
        - `Bill` | min=1 | max=unbounded | ref=`Bill`
        - `Bill` | min=1 | max=1
          - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
          - `CdRange` | min=0 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25
          - `HldrAcct` | min=0 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
          - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
          - `StlTp` | min=1 | max=1 | type=`StlRequestType`；约束：base=xs:string; 枚举=RE1011 / RE1021 / RE1022 / RE1031 / RE1032 / RE2011 / RE2021 / T10008 / RE1023 / RE1024 / RE3011 / RE3021 / RE3022 / RE3023 / RE3024 / RE5011 / RE4011 / RE6011 / RE7011 / RE4021 / RE4022
          - `InnerClrFlag` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=1 / 0
          - `PayRcvFlag` | min=0 | max=1 | type=`PayRcvFlag`；约束：base=xs:string; 枚举=PR00 / PR01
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
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max20NumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[0-9]{1,20} |
| Max24AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=24; pattern=[a-zA-Z0-9]{1,24} |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25 |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12} |
| MaxMin18AlphaNumericSymbolText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{1,18} |
| MaxMin3NumericText | simpleType | base=xs:string; minLength=3; maxLength=3; pattern=[0-9]{1,3} |
| MaxMin8NumericText | simpleType | base=xs:string; minLength=8; maxLength=8; pattern=[0-9]{1,8} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| PayRcvFlag | simpleType | base=xs:string; 枚举=PR00 / PR01 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| StlRequestType | simpleType | base=xs:string; 枚举=RE1011 / RE1021 / RE1022 / RE1031 / RE1032 / RE2011 / RE2021 / T10008 / RE1023 / RE1024 / RE3011 / RE3021 / RE3022 / RE3023 / RE3024 / RE5011 / RE4011 / RE6011 / RE7011 / RE4021 / RE4022 |
| YON | simpleType | base=xs:string; 枚举=1 / 0 |
| CurrencyAndAmount | complexType |  |
