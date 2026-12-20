# PAY.012.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/PAY.012.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 14 |
| 全局简单类型数 | 25 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 28 |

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
    - `AnsInf` | min=0 | max=1 | ref=`AnsInf`
    - `AnsInf` | min=1 | max=1
      - `PymntId` | min=1 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
      - `PymntUpdtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
      - `DrftLst` | min=1 | max=1
      - `RdtnLst` | min=0 | max=1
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
| BanEndorsementMarkCode | simpleType | base=xs:string; 枚举=EM00 / EM01 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DftTypeCode | simpleType | base=xs:string; 枚举=DT00 / DT01 / DT02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max128Text | simpleType | base=xs:string; minLength=1; maxLength=128 |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25 |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max50Text | simpleType | base=xs:string; minLength=1; maxLength=50 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max6NumericText | simpleType | base=xs:string; minLength=1; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30} |
| MaxMin4AlphaNumericText | simpleType | base=xs:string; minLength=4; maxLength=4; pattern=[a-zA-Z0-9]{4,4} |
| MaxMin6AlphaNumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6,6} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| PymnMthdCode | simpleType | base=xs:string; 枚举=PM01 / PM02 / PM03 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
