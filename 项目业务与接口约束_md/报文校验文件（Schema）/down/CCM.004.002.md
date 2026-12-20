# CCM.004.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CCM.004.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 7 |
| 全局简单类型数 | 7 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 21 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `SysStsInf` | min=1 | max=1 | ref=`SysStsInf`
    - `SysStsInf` | min=1 | max=1
      - `OrgnlSysDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `SysDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `OrgnlSysSts` | min=1 | max=1 | type=`SysSts`；约束：base=xs:string; 枚举=SS00 / SS01
      - `CurSysSts` | min=1 | max=1 | type=`SysSts`；约束：base=xs:string; 枚举=SS00 / SS01
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=1 | max=unbounded | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | ref=`CdesSgntr`
  - `CdesSgntr` | min=1 | max=1 | type=`xs:string`

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| CdesSignature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| SysSts | simpleType | base=xs:string; 枚举=SS00 / SS01 |
