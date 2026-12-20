# CBS.012.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CBS.012.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 8 |
| 全局简单类型数 | 12 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 31 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `PayInf` | min=1 | max=1 | ref=`PayInf`
    - `PayInf` | min=1 | max=1
      - `PayDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
    - `ComrclDrft` | min=1 | max=1 | ref=`ComrclDrft`
    - `ComrclDrft` | min=1 | max=1
      - `BpNo` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30}
      - `BpAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
    - `AcptPsnInf` | min=1 | max=1 | ref=`AcptPsnInf`
    - `AcptPsnInf` | min=1 | max=1
      - `Name` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `AcptCode` | min=1 | max=1 | type=`MaxMin6AlphaNumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6}
      - `AcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{12}
      - `EnterNo` | min=1 | max=1 | type=`MaxMin9AlphaNumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{9}
    - `HldrList` | min=1 | max=1 | ref=`HldrList`
    - `HldrList` | min=1 | max=1
      - `HldrPsnInf` | min=1 | max=unbounded | ref=`HldrPsnInf`
      - `HldrPsnInf` | min=1 | max=1
        - `CdRange` | min=1 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}\,[0-9]{12}
        - `Name` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `HldrCode` | min=1 | max=1 | type=`MaxMin6AlphaNumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6}
        - `AcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{12}
        - `EnterNo` | min=1 | max=1 | type=`MaxMin9AlphaNumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{9}
        - `CdStatus` | min=1 | max=1 | type=`MaxMin6AlphaNumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6}
  - `CdesSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,10})\|(\\d{1,10}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; 枚举=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}\\,[0-9]{12} |
| Max35AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{12} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30} |
| MaxMin6AlphaNumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
