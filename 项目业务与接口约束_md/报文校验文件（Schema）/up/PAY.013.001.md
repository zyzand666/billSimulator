# PAY.013.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/PAY.013.001.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 15 |
| 全局简单类型数 | 18 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 55 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `OrdrInf` | min=1 | max=1 | ref=`OrdrInf`
    - `OrdrInf` | min=1 | max=1
      - `PltfrmId` | min=1 | max=1 | type=`Max10NumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}
      - `OrdrId` | min=1 | max=1 | type=`Max35AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35}
    - `OrdrAddtnlInf` | min=0 | max=1 | ref=`OrdrAddtnlInf`
    - `OrdrAddtnlInf` | min=1 | max=1
      - `OrdrStsInf` | min=1 | max=1 | ref=`OrdrStsInf`
      - `OrdrStsInf` | min=1 | max=1
        - `OrdrSts` | min=1 | max=1 | type=`OrdrStsCode`；约束：base=xs:string; 枚举=OS00 / OS01 / OS02
        - `OrdrDscrb` | min=1 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
    - `ContInf` | min=0 | max=unbounded | ref=`ContInf`
    - `ContInf` | min=1 | max=1
      - `TraInfTyp` | min=1 | max=1 | type=`TraInfTp`；约束：base=xs:string; 枚举=TIT01 / TIT02
      - `TraMod` | min=1 | max=1 | type=`TraMod`；约束：base=xs:string; 枚举=TM01 / TM02 / TM03
      - `ContNo` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `Dt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `ContAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `AnxNos` | min=0 | max=1 | ref=`AnxNos`
      - `AnxNos` | min=1 | max=1
        - `AnxNo` | min=1 | max=unbounded | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
    - `InvInf` | min=0 | max=unbounded | ref=`InvInf`
    - `InvInf` | min=1 | max=1
      - `InvNum` | min=1 | max=1 | type=`Max100NumericText`；约束：base=xs:string; minLength=1; maxLength=100; pattern=[0-9]{1,100}
      - `InvCd` | min=1 | max=1 | type=`Max100NumericText`；约束：base=xs:string; minLength=1; maxLength=100; pattern=[0-9]{1,100}
      - `InvAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `InvTyp` | min=1 | max=1 | type=`InvTpe`；约束：base=xs:string; 枚举=IT01 / IT02
      - `InvAnxNos` | min=0 | max=1 | ref=`InvAnxNos`
      - `InvAnxNos` | min=1 | max=1
        - `InvAnxNo` | min=1 | max=unbounded | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `Note` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
    - `RskWrnInf` | min=0 | max=1 | ref=`RskWrnInf`
    - `RskWrnInf` | min=1 | max=1
      - `SspcsMk` | min=1 | max=1 | type=`SspcsMkCode`；约束：base=xs:string; 枚举=SM00 / SM01
      - `SspcsCntnt` | min=1 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
    - `OthVouInf` | min=0 | max=unbounded | ref=`OthVouInf`
    - `OthVouInf` | min=1 | max=1
      - `OthVouNum` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `OthVouPur` | min=0 | max=1 | type=`Max500Text`；约束：base=xs:string; minLength=1; maxLength=500
      - `OthVouNos` | min=0 | max=1 | ref=`OthVouNos`
      - `OthVouNos` | min=1 | max=1
        - `OthVouNo` | min=1 | max=unbounded | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=1 | max=unbounded | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `PtcptSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; 枚举=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| InvTpe | simpleType | base=xs:string; 枚举=IT01 / IT02 |
| Max100NumericText | simpleType | base=xs:string; minLength=1; maxLength=100; pattern=[0-9]{1,100} |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max10NumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| OrdrStsCode | simpleType | base=xs:string; 枚举=OS00 / OS01 / OS02 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| SspcsMkCode | simpleType | base=xs:string; 枚举=SM00 / SM01 |
| TraInfTp | simpleType | base=xs:string; 枚举=TIT01 / TIT02 |
| TraMod | simpleType | base=xs:string; 枚举=TM01 / TM02 / TM03 |
| CurrencyAndAmount | complexType |  |
