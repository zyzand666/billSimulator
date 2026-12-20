# CPP.032.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CPP.032.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 1 |
| 全局简单类型数 | 20 |
| 全局复杂类型数 | 9 |
| 构造成员引用数 | 30 |

## 根结构

- `Document` | min=1 | max=1 | type=`Document`
  - `MainBody` | min=1 | max=1 | type=`MainBody`
    - `MsgId` | min=1 | max=1 | type=`MsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `IoiReqInf` | min=1 | max=1 | type=`IoiReqInf`
      - `ReqId` | min=1 | max=1 | type=`MaxMin16AlphaNumericText`；约束：base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16}
      - `BusiType` | min=1 | max=1 | type=`DCBusiType`；约束：base=xs:string; 枚举=RE4011
    - `RecInf` | min=1 | max=1 | type=`RecInf`
      - `RecBranch` | min=1 | max=1 | type=`Max9AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,10}
      - `RecUser` | min=0 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
      - `RecCmd` | min=1 | max=1 | type=`MaxMin1NumericText`；约束：base=xs:string; minLength=1; maxLength=1; pattern=[0-9]{1,1}
    - `ReqFctInf` | min=0 | max=1 | type=`ReqFctInf`
      - `CdChannel` | min=0 | max=1 | type=`CdSource`；约束：base=xs:string; 枚举=CS01 / CS02 / CS03
      - `DrftNm` | min=0 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `SumAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `TrdRate` | min=0 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(0\.\d{1,6})|[0,1]{1}|1\.[0]{1,6}
      - `TenorDays` | min=0 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `SetDate` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `SetSpeed` | min=0 | max=1 | type=`ClearSpeed`；约束：base=xs:string; 枚举=CS00
      - `SettleMode` | min=0 | max=1 | type=`SettleType`；约束：base=xs:string; 枚举=ST01 / ST02
      - `PayInt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `SetAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `DcTerReason` | min=0 | max=1 | type=`DcTerReason`；约束：base=xs:string; 枚举=RS01 / RS02 / RS03 / RS04 / RS05
      - `Note` | min=0 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=1; maxLength=1000
    - `ExtInfs` | min=0 | max=1 | type=`ExtInfs`
      - `ExtInf` | min=1 | max=unbounded | type=`ExtInf`
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`PtcptSgntr`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| CdSource | simpleType | base=xs:string; 枚举=CS01 / CS02 / CS03 |
| ClearSpeed | simpleType | base=xs:string; 枚举=CS00 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DCBusiType | simpleType | base=xs:string; 枚举=RE4011 |
| DcTerReason | simpleType | base=xs:string; 枚举=RS01 / RS02 / RS03 / RS04 / RS05 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max1000Text | simpleType | base=xs:string; minLength=1; maxLength=1000 |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max9AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,10} |
| MaxMin16AlphaNumericText | simpleType | base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16} |
| MaxMin1NumericText | simpleType | base=xs:string; minLength=1; maxLength=1; pattern=[0-9]{1,1} |
| PercentageRate | simpleType | base=xs:string; pattern=(0\\.\\d{1,6})\|[0,1]{1}\|1\\.[0]{1,6} |
| PtcptSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| SettleType | simpleType | base=xs:string; 枚举=ST01 / ST02 |
| CurrencyAndAmount | complexType |  |
| Document | complexType |  |
| ExtInf | complexType |  |
| ExtInfs | complexType |  |
| IoiReqInf | complexType |  |
| MainBody | complexType |  |
| MsgId | complexType |  |
| RecInf | complexType |  |
| ReqFctInf | complexType |  |
