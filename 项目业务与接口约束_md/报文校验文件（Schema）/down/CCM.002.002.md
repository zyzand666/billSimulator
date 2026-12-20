# CCM.002.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CCM.002.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 6 |
| 全局简单类型数 | 11 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 23 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `CmonDt` | min=1 | max=unbounded | ref=`CmonDt`
    - `CmonDt` | min=1 | max=1
      - `AltrnTp` | min=1 | max=1 | type=`ModType`；约束：base=xs:string; 枚举=CC00 / CC01 / CC02
      - `FctvTp` | min=1 | max=1 | type=`FctvTp`；约束：base=xs:string; 枚举=FT00 / FT01
      - `FctvDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `CmonDtClss` | min=1 | max=1 | type=`Max8Text`；约束：base=xs:string; minLength=1; maxLength=8
      - `CmonDtCd` | min=1 | max=1 | type=`Max8Text`；约束：base=xs:string; minLength=1; maxLength=8
      - `CmonDtTp` | min=1 | max=1 | type=`CmonDtTp`；约束：base=xs:string; 枚举=CT00 / CT01 / CT02 / CT03 / CT04
      - `CmonDtVal` | min=1 | max=1 | type=`Max300Text`；约束：base=xs:string; minLength=1; maxLength=300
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
| CmonDtTp | simpleType | base=xs:string; 枚举=CT00 / CT01 / CT02 / CT03 / CT04 |
| FctvTp | simpleType | base=xs:string; 枚举=FT00 / FT01 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max300Text | simpleType | base=xs:string; minLength=1; maxLength=300 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max8Text | simpleType | base=xs:string; minLength=1; maxLength=8 |
| ModType | simpleType | base=xs:string; 枚举=CC00 / CC01 / CC02 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
