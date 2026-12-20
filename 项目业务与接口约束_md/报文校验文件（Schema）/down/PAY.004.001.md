# PAY.004.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/PAY.004.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 11 |
| 全局简单类型数 | 23 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 36 |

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
    - `BizCtrlInf` | min=0 | max=1 | ref=`BizCtrlInf`
    - `BizCtrlInf` | min=1 | max=1
      - `PrcCd` | min=1 | max=1 | type=`MaxMin9AlphaNumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `PrcMsg` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
    - `NtfyInf` | min=0 | max=1 | ref=`NtfyInf`
    - `NtfyInf` | min=1 | max=1
      - `PymntId` | min=1 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
      - `PymntUpdtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
      - `NtfyTrgt` | min=0 | max=1 | type=`TrgtCode`；约束：base=xs:string; 枚举=TG01 / TG02 / TG03 / TG04
      - `OrdrNtfyMa` | min=0 | max=1 | type=`OrdrNtfyMaCode`；约束：base=xs:string; 枚举=ONT01 / ONT02 / ONT03
      - `PymnIdSts` | min=1 | max=1 | type=`PymnIdStsCode`；约束：base=xs:string; 枚举=PIS00 / PIS01 / PIS02
      - `DftType` | min=1 | max=1 | type=`DftTypeCode`；约束：base=xs:string; 枚举=DT00 / DT01 / DT02
      - `Endrsr` | min=0 | max=1
      - `Endrsee` | min=0 | max=1
      - `DrftPyAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `AddtnCshPyInfo` | min=0 | max=1
      - `OrdrInf` | min=0 | max=1
      - `Rmrk` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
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
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DftTypeCode | simpleType | base=xs:string; 枚举=DT00 / DT01 / DT02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max128Text | simpleType | base=xs:string; minLength=1; maxLength=128 |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max6NumericText | simpleType | base=xs:string; minLength=1; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin18AlphaNumericText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{1,18} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| OrdrNtfyMaCode | simpleType | base=xs:string; 枚举=ONT01 / ONT02 / ONT03 |
| PymnIdStsCode | simpleType | base=xs:string; 枚举=PIS00 / PIS01 / PIS02 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| TrgtCode | simpleType | base=xs:string; 枚举=TG01 / TG02 / TG03 / TG04 |
| CurrencyAndAmount | complexType |  |
