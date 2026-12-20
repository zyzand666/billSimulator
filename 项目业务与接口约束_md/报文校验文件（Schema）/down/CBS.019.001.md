# CBS.019.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CBS.019.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 6 |
| 全局简单类型数 | 10 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 20 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `DpstAplyInf` | min=1 | max=1 | ref=`DpstAplyInf`
    - `DpstAplyInf` | min=1 | max=1
      - `ApplyId` | min=1 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
    - `WthdRqInf` | min=1 | max=1 | ref=`WthdRqInf`
    - `WthdRqInf` | min=1 | max=1
      - `WthdTp` | min=1 | max=1 | type=`WthdTp`；约束：base=xs:string; 枚举=WT01 / WT02 / WT03
      - `WthdInf` | min=0 | max=1 | type=`Max2000Text`；约束：base=xs:string; minLength=1; maxLength=2000
      - `RtnCdInf` | min=0 | max=unbounded | ref=`RtnCdInf`
      - `RtnCdInf` | min=1 | max=1
        - `BpNo` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30}
        - `BpRange` | min=1 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}\,[0-9]{12}
        - `BpAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
  - `CdesSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODateTime | simpleType | base=xs:dateTime |
| Max2000Text | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}\\,[0-9]{12} |
| Max35AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| WthdTp | simpleType | base=xs:string; 枚举=WT01 / WT02 / WT03 |
| CurrencyAndAmount | complexType |  |
