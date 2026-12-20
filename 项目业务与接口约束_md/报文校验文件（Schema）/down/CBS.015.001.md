# CBS.015.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CBS.015.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 8 |
| 全局简单类型数 | 14 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 30 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `CdInf` | min=1 | max=1 | ref=`CdInf`
    - `CdInf` | min=1 | max=1
      - `BpNo` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30,30}
      - `CdRange` | min=1 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25
      - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `CdNum` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=12; pattern=[0-9]{1,12}
      - `StdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
    - `ChgInf` | min=1 | max=1 | ref=`ChgInf`
    - `ChgInf` | min=1 | max=1
      - `ChgTp` | min=1 | max=1 | type=`ChangeType`；约束：base=xs:string; 枚举=CT01 / CT02 / CT03 / CT04
    - `CdStaInf` | min=1 | max=1 | ref=`CdStaInf`
    - `CdStaInf` | min=1 | max=1
      - `CdStatus` | min=1 | max=1 | type=`MaxMin6AlphaNumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6,6}
    - `HldrPsnInf` | min=1 | max=1 | ref=`HldrPsnInf`
    - `HldrPsnInf` | min=1 | max=1
      - `EnterNo` | min=1 | max=1 | type=`MaxMin9AlphaNumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{9,9}
      - `Name` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `SocCode` | min=0 | max=1 | type=`MaxMin18AlphaNumericText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{18,18}
      - `HldrCode` | min=0 | max=1 | type=`MaxMin6AlphaNumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6,6}
    - `NoteInf` | min=0 | max=1 | ref=`NoteInf`
    - `NoteInf` | min=1 | max=1
      - `Note` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
  - `CdesSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| ChangeType | simpleType | base=xs:string; 枚举=CT01 / CT02 / CT03 / CT04 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODateTime | simpleType | base=xs:dateTime |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=12; pattern=[0-9]{1,12} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25 |
| Max35AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin18AlphaNumericText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{18,18} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30,30} |
| MaxMin6AlphaNumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6,6} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{9,9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
