# CBS.020.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CBS.020.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 8 |
| 全局简单类型数 | 20 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 40 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `Dpstnf` | min=1 | max=1 | ref=`Dpstnf`
    - `Dpstnf` | min=1 | max=1
      - `DpstDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
    - `PrdtSts` | min=1 | max=1 | type=`PrdStt`；约束：base=xs:string; 枚举=PS01
    - `DpstAplyInf` | min=1 | max=unbounded | ref=`DpstAplyInf`
    - `DpstAplyInf` | min=1 | max=1
      - `ApplyId` | min=1 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
      - `DpstNo` | min=1 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
      - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `FinRt` | min=1 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(\d{1,1})|(\d{1,1}\.\d{1,6})
      - `SetAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `SetDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `SetMode` | min=1 | max=1 | type=`SettleType`；约束：base=xs:string; 枚举=ST01 / ST02
      - `CdInf` | min=1 | max=unbounded | ref=`CdInf`
      - `CdInf` | min=1 | max=1
        - `BpNo` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30}
        - `BpRange` | min=1 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}\,[0-9]{12}
        - `BpAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `BpStd` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `BpTerm` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
        - `PayInt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `SetAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `DpstReqMemInf` | min=1 | max=unbounded | ref=`DpstReqMemInf`
      - `DpstReqMemInf` | min=1 | max=1
        - `SocCode` | min=1 | max=1 | type=`MaxMin18AlphaNumericText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[-a-zA-Z0-9]{1,18}
        - `PlatCode` | min=1 | max=1 | type=`MaxMin6AlphaNumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6}
        - `BhCode` | min=1 | max=1 | type=`MaxMin9AlphaNumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{9}
        - `BnkCode` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
    - `PrdtInf` | min=1 | max=1 | ref=`PrdtInf`
    - `PrdtInf` | min=1 | max=1
      - `PrdtName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `PrdtNo` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
  - `CdesSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10} |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}\\,[0-9]{12} |
| Max35AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin10NumericText | simpleType | base=xs:string; minLength=10; maxLength=10; pattern=[0-9]{10} |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12} |
| MaxMin18AlphaNumericText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[-a-zA-Z0-9]{1,18} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30} |
| MaxMin6AlphaNumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{9} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9} |
| PercentageRate | simpleType | base=xs:string; pattern=(\\d{1,1})\|(\\d{1,1}\\.\\d{1,6}) |
| PrdStt | simpleType | base=xs:string; 枚举=PS01 |
| SettleType | simpleType | base=xs:string; 枚举=ST01 / ST02 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
