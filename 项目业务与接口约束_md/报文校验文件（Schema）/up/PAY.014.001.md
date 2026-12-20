# PAY.014.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/PAY.014.001.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 6 |
| 全局简单类型数 | 22 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 28 |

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
      - `FnclInstsTp` | min=1 | max=1 | type=`TrgtCode`；约束：base=xs:string; 枚举=TG01 / TG04
      - `PltfrmId` | min=1 | max=1 | type=`Max6NumericText`；约束：base=xs:string; minLength=1; maxLength=6; pattern=[0-9]{1,6}
      - `OrdrId` | min=1 | max=1 | type=`Max35AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35}
      - `PymntId` | min=1 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
      - `Endrsr` | min=1 | max=1 | ref=`Endrsr`
      - `Endrsr` | min=1 | max=1
        - `EntrprsNm` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `SocCode` | min=1 | max=1 | type=`MaxMin18AlphaNumericText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{1,18}
        - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
        - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
        - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
        - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `PtcptSgntr` | min=0 | max=1 | type=`Max4000Text`；约束：base=xs:string; minLength=1; maxLength=4000
      - `QryType` | min=1 | max=1 | type=`Max4Text`；约束：base=xs:string; minLength=1; maxLength=4
      - `BpNo` | min=0 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30}
      - `StartDueDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `EndDueDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `Rmrk` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
  - `PtcptSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max10Text | simpleType | base=xs:string; minLength=1; maxLength=10 |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max2000Text | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max30Text | simpleType | base=xs:string; minLength=1; maxLength=30 |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{1,32} |
| Max35AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max4000Text | simpleType | base=xs:string; minLength=1; maxLength=4000 |
| Max4Text | simpleType | base=xs:string; minLength=1; maxLength=4 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max6NumericText | simpleType | base=xs:string; minLength=1; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin18AlphaNumericText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{1,18} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9} |
| ProxySignatureCode | simpleType | base=xs:string; 枚举=PS00 / PS01 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| TrgtCode | simpleType | base=xs:string; 枚举=TG01 / TG04 |
