# CIM.018.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CIM.018.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 8 |
| 全局简单类型数 | 26 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 34 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `OrgnlMsgId` | min=1 | max=1 | ref=`OrgnlMsgId`
    - `OrgnlMsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `NtInf` | min=1 | max=1 | ref=`NtInf`
    - `NtInf` | min=1 | max=1
      - `NtType` | min=1 | max=1 | type=`NtTp`；约束：base=xs:string; 枚举=NT01 / NT02 / NT03 / NT04 / NT05 / NT06 / NT07 / NT08 / NT09 / NT10 / NT11 / NT12
      - `Dt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `ClrRsn` | min=0 | max=1 | type=`ClrRsn`；约束：base=xs:string; 枚举=CR00 / CR01 / CR02 / CR03 / CR04 / CR05
      - `SgnUpMk` | min=0 | max=1 | type=`SignUpMarkCode`；约束：base=xs:string; 枚举=SU00 / SU01 / SU02
      - `StlRst` | min=0 | max=1 | type=`StlResult`；约束：base=xs:string; 枚举=R20 / R21 / R23
      - `SgnUpCode` | min=0 | max=1 | type=`MaxMin4AlphaNumericText`；约束：base=xs:string; minLength=4; maxLength=4; pattern=[a-zA-Z0-9]{1,4}
      - `ApvOpi` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `Note` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
    - `DraftBasicInf` | min=0 | max=1 | ref=`DraftBasicInf`
    - `DraftBasicInf` | min=1 | max=1
      - `CdNo` | min=0 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
      - `CdRange` | min=0 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25
      - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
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
| ClrRsn | simpleType | base=xs:string; 枚举=CR00 / CR01 / CR02 / CR03 / CR04 / CR05 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max2000Text | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25 |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max40AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=40; pattern=[a-zA-Z0-9]{1,40} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin4AlphaNumericText | simpleType | base=xs:string; minLength=4; maxLength=4; pattern=[a-zA-Z0-9]{1,4} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9} |
| NtTp | simpleType | base=xs:string; 枚举=NT01 / NT02 / NT03 / NT04 / NT05 / NT06 / NT07 / NT08 / NT09 / NT10 / NT11 / NT12 |
| ProxySignatureCode | simpleType | base=xs:string; 枚举=PS00 / PS01 |
| SignUpMarkCode | simpleType | base=xs:string; 枚举=SU00 / SU01 / SU02 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| StlResult | simpleType | base=xs:string; 枚举=R20 / R21 / R23 |
| YON | simpleType | base=xs:string; 枚举=1 / 0 |
| CurrencyAndAmount | complexType |  |
