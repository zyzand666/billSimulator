# MCP.001.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/MCP.001.001.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 9 |
| 全局简单类型数 | 18 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 44 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `OrgnlMsgId` | min=0 | max=1 | ref=`OrgnlMsgId`
    - `OrgnlMsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `DraftBasicInf` | min=1 | max=1 | ref=`DraftBasicInf`
    - `DraftBasicInf` | min=1 | max=1
      - `CdNo` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30}
      - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
    - `BusiInf` | min=1 | max=1 | ref=`BusiInf`
    - `BusiInf` | min=1 | max=1
      - `Dt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `BusiCategory` | min=1 | max=1 | type=`MCPBusiCategory`；约束：base=xs:string; 枚举=MC01 / MC02 / MC03
      - `Tp` | min=0 | max=1 | type=`RecourseTypeCode`；约束：base=xs:string; 枚举=RT00 / RT01
      - `Amt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `RcrsRsnCd` | min=0 | max=1 | type=`RecourseReasonCode`；约束：base=xs:string; 枚举=RC00 / RC01
      - `Note` | min=0 | max=1 | type=`Max500Text`；约束：base=xs:string; minLength=1; maxLength=500
      - `PrxyPropstn` | min=0 | max=1 | type=`ProxyPropositionCode`；约束：base=xs:string; 枚举=PP00 / PP01
      - `ElctrncSgntr` | min=1 | max=1 | type=`Max4000Text`；约束：base=xs:string; minLength=1; maxLength=4000
    - `Rqstr` | min=1 | max=1 | ref=`Rqstr`
    - `Rqstr` | min=1 | max=1
      - `Nm` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `CmonId` | min=1 | max=1 | type=`CmonCd`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[\-a-zA-Z0-9]{1,10}
      - `Acct` | min=1 | max=1 | ref=`Acct`
      - `Acct` | min=1 | max=1
        - `Id` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `AcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
      - `BrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `Sgnr` | min=0 | max=1 | ref=`Sgnr`
    - `Sgnr` | min=1 | max=1
      - `Nm` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `CmonId` | min=1 | max=1 | type=`CmonCd`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[\-a-zA-Z0-9]{1,10}
      - `Acct` | min=1 | max=1 | ref=`Acct`
      - `Acct` | min=1 | max=1
        - `Id` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `AcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
      - `BrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
  - `PtcptSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| CmonCd | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[\\-a-zA-Z0-9]{1,10} |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| MCPBusiCategory | simpleType | base=xs:string; 枚举=MC01 / MC02 / MC03 |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max4000Text | simpleType | base=xs:string; minLength=1; maxLength=4000 |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| ProxyPropositionCode | simpleType | base=xs:string; 枚举=PP00 / PP01 |
| RecourseReasonCode | simpleType | base=xs:string; 枚举=RC00 / RC01 |
| RecourseTypeCode | simpleType | base=xs:string; 枚举=RT00 / RT01 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
