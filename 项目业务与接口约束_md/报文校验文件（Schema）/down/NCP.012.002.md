# NCP.012.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/NCP.012.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 16 |
| 全局简单类型数 | 19 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 57 |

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
    - `CdInf` | min=0 | max=1 | ref=`CdInf`
    - `CdInf` | min=1 | max=1
      - `CdType` | min=1 | max=1 | ref=`CdType`
      - `CdType` | min=1 | max=1；约束：base=xs:string; 枚举=AC01 / AC02
      - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
      - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `DueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `AcptAcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
      - `CdStatus` | min=1 | max=1 | type=`MaxMin4AlphaNumericText`；约束：base=xs:string; minLength=4; maxLength=4; pattern=[a-zA-Z0-9]{1,4}
      - `CdTransStatus` | min=1 | max=1 | type=`MaxMin6AlphaNumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{1,6}
      - `RiskStatus` | min=1 | max=1 | ref=`RiskStatus`
      - `RiskStatus` | min=1 | max=1；约束：base=xs:string; 枚举=RS00 / RS01 / RS02 / RS03 / RS05 / RS06
    - `AcptRgtInf` | min=0 | max=1 | ref=`AcptRgtInf`
    - `AcptRgtInf` | min=1 | max=1
      - `IssDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `AcptDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `DwrName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `PyeeName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `AcptName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `PayAcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
      - `Note` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
    - `ImgInfs` | min=0 | max=1 | ref=`ImgInfs`
    - `ImgInfs` | min=1 | max=1
      - `ImgInf` | min=1 | max=unbounded | ref=`ImgInf`
      - `ImgInf` | min=1 | max=1
        - `ImgType` | min=1 | max=1 | ref=`ImgType`
        - `ImgType` | min=1 | max=1；约束：base=xs:string; 枚举=IM01 / IM02 / IM03 / IM04 / IM05 / IM06 / IM07 / IM08 / IM09 / IM10
        - `ImgBtNo` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
    - `QryDtlInfs` | min=0 | max=1 | ref=`QryDtlInfs`
    - `QryDtlInfs` | min=1 | max=1
      - `Num` | min=1 | max=1 | type=`Max9NumericText`；约束：base=xs:string; minLength=1; maxLength=9; pattern=[0-9]{1,9}
      - `QryDtlInf` | min=1 | max=unbounded | ref=`QryDtlInf`
      - `QryDtlInf` | min=1 | max=1
        - `QryDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `BrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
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
| CurrencyCode | simpleType | base=xs:string; 枚举=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max9NumericText | simpleType | base=xs:string; minLength=1; maxLength=9; pattern=[0-9]{1,9} |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12} |
| MaxMin32AlphaNumericText | simpleType | base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| MaxMin4AlphaNumericText | simpleType | base=xs:string; minLength=4; maxLength=4; pattern=[a-zA-Z0-9]{1,4} |
| MaxMin6AlphaNumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{1,6} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
