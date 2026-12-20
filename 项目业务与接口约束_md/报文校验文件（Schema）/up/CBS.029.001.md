# CBS.029.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/CBS.029.001.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 8 |
| 全局简单类型数 | 24 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 16 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `SupId` | min=1 | max=1 | type=`MaxMin6AlphaNumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9\-]{6}
    - `DevCert` | min=1 | max=1 | ref=`DevCert`
    - `DevCert` | min=1 | max=1
      - `DevSn` | min=1 | max=1 | type=`MaxMin16AlphaNumericText`；约束：base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{16}
      - `DevMn` | min=1 | max=1 | type=`Max64AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=64; pattern=[a-zA-Z0-9]{1,64}
      - `DevPubkey` | min=1 | max=1 | type=`Max512AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=512; pattern=[a-zA-Z0-9]{1,512}
      - `Signdata` | min=1 | max=1 | type=`Max2048AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=2048; pattern=[a-zA-Z0-9\-/+=]{1,2048}
    - `PdevSgntr` | min=1 | max=1 | type=`Max2048AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=2048; pattern=[a-zA-Z0-9\-/+=]{1,2048}
  - `PtcptSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| AltrnTp | simpleType | base=xs:string; 枚举=AT01 / AT02 |
| AttTypeCode | simpleType | base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT06 / FT07 |
| CorpScale | simpleType | base=xs:string; 枚举=SC00 / SC01 / SC02 / SC03 / SC04 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Industry | simpleType | base=xs:string; 枚举=A0000 / B0000 / C0000 / D0000 / E0000 / F0000 / G0000 / H0000 / I0000 / J0000 / K0000 / L0000 / M0000 / N0000 / O0000 / P0000 / Q0000 / R0000 / S0000 / T0000 / U0000 |
| Max150Text | simpleType | base=xs:string; minLength=0; maxLength=150 |
| Max2048AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=2048; pattern=[a-zA-Z0-9\\-/+=]{1,2048} |
| Max35AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max512AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=512; pattern=[a-zA-Z0-9]{1,512} |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max64AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=64; pattern=[a-zA-Z0-9]{1,64} |
| MaxMin136AlphaNumericText | simpleType | base=xs:string; minLength=136; maxLength=136; pattern=[a-zA-Z0-9\\-]{136} |
| MaxMin16AlphaNumericText | simpleType | base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{16} |
| MaxMin18AlphaNumericText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{18} |
| MaxMin32AlphaNumericText | simpleType | base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9\\-]{32} |
| MaxMin6AlphaNumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9\\-]{6} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9} |
| Province | simpleType | base=xs:string; 枚举=11 / 12 / 31 / 50 / 13 / 14 / 21 / 22 / 23 / 32 / 33 / 34 / 35 / 36 / 37 / 41 / 42 / 43 / 44 / 45 / 46 / 51 / 52 / 53 / 61 / 62 / 63 / 15 / 54 / 64 / 65 / 81 / 82 / 71 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| TypMrkCode | simpleType | base=xs:int; 枚举=0 / 1 |
| YON | simpleType | base=xs:int; 枚举=0 / 1 |
