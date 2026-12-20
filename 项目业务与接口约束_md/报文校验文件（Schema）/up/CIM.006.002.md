# CIM.006.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/CIM.006.002.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 8 |
| 全局简单类型数 | 16 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 30 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `RqInf` | min=1 | max=1 | ref=`RqInf`
    - `RqInf` | min=1 | max=1
      - `UplBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
      - `UpldMd` | min=1 | max=1 | type=`UpldMode`；约束：base=xs:string; 枚举=UM01 / UM02
    - `ComrclDrft` | min=0 | max=1 | ref=`ComrclDrft`
    - `ComrclDrft` | min=1 | max=1
      - `CdType` | min=1 | max=1 | type=`DraftTypeCode`；约束：base=xs:string; 枚举=AC01 / AC02
      - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
      - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `DueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `AcptAcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{12}
    - `ImgInf` | min=1 | max=1 | ref=`ImgInf`
    - `ImgInf` | min=1 | max=1
      - `ImgType` | min=0 | max=1 | type=`ImgType`；约束：base=xs:string; 枚举=IM01 / IM02 / IM03 / IM04 / IM05 / IM06 / IM07 / IM08 / IM09 / IM10 / IM11 / IM12
      - `Img` | min=1 | max=1 | type=`File`；约束：base=xs:string; minLength=1; maxLength=2000000
      - `FileSuffix` | min=1 | max=1 | type=`Max4AlphaNumericText`；约束：base=xs:string; 枚举=jpg / jpG / jPg / Jpg / jPG / JpG / JPg / JPG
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
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; 枚举=CNY |
| DraftTypeCode | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| File | simpleType | base=xs:string; minLength=1; maxLength=2000000 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| ImgType | simpleType | base=xs:string; 枚举=IM01 / IM02 / IM03 / IM04 / IM05 / IM06 / IM07 / IM08 / IM09 / IM10 / IM11 / IM12 |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max4AlphaNumericText | simpleType | base=xs:string; 枚举=jpg / jpG / jPg / Jpg / jPG / JpG / JPg / JPG |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{12} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| UpldMode | simpleType | base=xs:string; 枚举=UM01 / UM02 |
| CurrencyAndAmount | complexType |  |
