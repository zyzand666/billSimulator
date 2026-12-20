# CBS.018.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/CBS.018.001.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 7 |
| 全局简单类型数 | 23 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 34 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `DpstInf` | min=1 | max=1 | ref=`DpstInf`
    - `DpstInf` | min=1 | max=1
      - `DpstReqDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `FinRtUp` | min=1 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(\d{1,1})|(\d{1,1}\.\d{1,6})
      - `FinRtDown` | min=1 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(\d{1,1})|(\d{1,1}\.\d{1,6})
      - `SetMode` | min=1 | max=1 | type=`SettleType`；约束：base=xs:string; 枚举=ST01 / ST02
    - `DpstReqMemInf` | min=1 | max=1 | ref=`DpstReqMemInf`
    - `DpstReqMemInf` | min=1 | max=1
      - `SocCode` | min=1 | max=1 | type=`MaxMin18AlphaNumericSymbolText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\-]{1,18}
      - `PlatCode` | min=1 | max=1 | type=`MaxMin6AlphaNumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{1,6}
      - `BnkCode` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
      - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `Eres` | min=1 | max=1 | type=`Max2000Text`；约束：base=xs:string; minLength=1; maxLength=2000
    - `StdCdPrdtInf` | min=1 | max=1 | ref=`StdCdPrdtInf`
    - `StdCdPrdtInf` | min=1 | max=1
      - `StdCdPrdtCd` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
    - `CdInf` | min=1 | max=unbounded | ref=`CdInf`
    - `CdInf` | min=1 | max=1
      - `BpNo` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30}
      - `BpRange` | min=1 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}\,[0-9]{12}
      - `BpAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `DpstAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `DpstNum` | min=1 | max=1 | type=`Max18NumericText`；约束：base=xs:string; minLength=1; maxLength=18; pattern=[0-9]{1,18}
      - `DpstRange` | min=1 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}\,[0-9]{12}
      - `BpStd` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `DueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
  - `PtcptSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10} |
| Max18NumericText | simpleType | base=xs:string; minLength=1; maxLength=18; pattern=[0-9]{1,18} |
| Max2000Text | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}\\,[0-9]{12} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max450Text | simpleType | base=xs:string; minLength=1; maxLength=450 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin10NumericText | simpleType | base=xs:string; minLength=10; maxLength=10; pattern=[0-9]{10} |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12} |
| MaxMin18AlphaNumericSymbolText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\\-]{1,18} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30} |
| MaxMin6AlphaNumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{1,6} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9} |
| PercentageRate | simpleType | base=xs:string; pattern=(\\d{1,1})\|(\\d{1,1}\\.\\d{1,6}) |
| SettleType | simpleType | base=xs:string; 枚举=ST01 / ST02 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
