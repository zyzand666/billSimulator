# CAS.012.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CAS.012.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 7 |
| 全局简单类型数 | 19 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 35 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `BusiInf` | min=1 | max=1 | ref=`BusiInf`
    - `BusiInf` | min=1 | max=1
      - `FAcctNo` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `OIADtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
      - `MovAccountTyp` | min=1 | max=1 | type=`MovAccountTyp`；约束：base=xs:string; 枚举=T10001 / T10002 / T10003 / T10005 / T10006 / T10008 / T80000 / T90000 / RE1011 / RE1021 / RE1022 / RE1023 / RE1024 / RE1031 / RE1032 / RE2011 / RE2021 / RE3011 / RE3021 / RE3022 / RE3023 / RE3024 / RE4011 / RE6011 / RE7011 / RE4021 / RE4022 / RE4032 / RE4041 / RE4051 / RE4061 / RE4071
      - `MovAccountNo` | min=1 | max=1 | type=`Max20NumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[0-9]{1,20}
      - `Amt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `PayRcvFlag` | min=1 | max=1 | type=`PayRcvFlag`；约束：base=xs:string; 枚举=PR00 / PR01
      - `FAcctBal` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `BusiNo` | min=0 | max=1 | type=`Max24AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=24; pattern=[a-zA-Z0-9]{1,24}
      - `CdNo` | min=0 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
      - `CdRange` | min=0 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25
      - `BrInf` | min=0 | max=1 | ref=`BrInf`
      - `BrInf` | min=1 | max=1
        - `BrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `PayOpBkId` | min=0 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
        - `AcctNm` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `AcctNo` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `IntPeriod` | min=0 | max=1 | type=`Max8NumericText`；约束：base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8}
      - `IntStartDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `IntEndDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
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
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2})\|(\\-\\d{1,15})\|(\\-\\d{1,15}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20NumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[0-9]{1,20} |
| Max24AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=24; pattern=[a-zA-Z0-9]{1,24} |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25 |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max8NumericText | simpleType | base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8} |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| MovAccountTyp | simpleType | base=xs:string; 枚举=T10001 / T10002 / T10003 / T10005 / T10006 / T10008 / T80000 / T90000 / RE1011 / RE1021 / RE1022 / RE1023 / RE1024 / RE1031 / RE1032 / RE2011 / RE2021 / RE3011 / RE3021 / RE3022 / RE3023 / RE3024 / RE4011 / RE6011 / RE7011 / RE4021 / RE4022 / RE4032 / RE4041 / RE4051 / RE4061 / RE4071 |
| PayRcvFlag | simpleType | base=xs:string; 枚举=PR00 / PR01 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
