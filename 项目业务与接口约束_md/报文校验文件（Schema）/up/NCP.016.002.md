# NCP.016.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/NCP.016.002.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 12 |
| 全局简单类型数 | 12 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 34 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `CdInf` | min=1 | max=1 | ref=`CdInf`
    - `CdInf` | min=1 | max=1
      - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
      - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
    - `RqInf` | min=1 | max=1 | ref=`RqInf`
    - `RqInf` | min=1 | max=1
      - `CfmAppDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `CfmAppBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,12}
      - `CfmTp` | min=1 | max=1 | ref=`CfmTp`
      - `CfmTp` | min=1 | max=1；约束：base=xs:string; 枚举=VM01 / VM02
      - `CfmAddTp` | min=1 | max=1 | ref=`CfmAddTp`
      - `CfmAddTp` | min=1 | max=1；约束：base=xs:string; 枚举=VN01 / VN02 / VN03 / VN04
      - `ImgInfs` | min=0 | max=1 | ref=`ImgInfs`
      - `ImgInfs` | min=1 | max=1
        - `ImgInf` | min=1 | max=unbounded | ref=`ImgInf`
        - `ImgInf` | min=1 | max=1
          - `ImgType` | min=1 | max=1 | ref=`ImgType`
          - `ImgType` | min=1 | max=1；约束：base=xs:string; 枚举=IM01 / IM03 / IM04 / IM05 / IM06 / IM07 / IM08 / IM09 / IM10
          - `ImgBtNo` | min=1 | max=1 | type=`MaxMin32AlphaNumericText`；约束：base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `Note` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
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
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin32AlphaNumericText | simpleType | base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,12} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
