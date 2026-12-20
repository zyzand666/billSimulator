# CBS.016.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/CBS.016.001.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 7 |
| 全局简单类型数 | 26 |
| 全局复杂类型数 | 2 |
| 构造成员引用数 | 47 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `CdInf` | min=1 | max=1 | ref=`CdInf`
    - `CdInf` | min=1 | max=1
      - `BpNo` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30}
      - `CdRange` | min=1 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}\,[0-9]{12}
    - `DsctInf` | min=1 | max=1 | ref=`DsctInf`
    - `DsctInf` | min=1 | max=1
      - `DsctRange` | min=1 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}\,[0-9]{12}
      - `DsctAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `DsctType` | min=1 | max=1 | type=`RepurchasedMarkCode`；约束：base=xs:string; 枚举=BT01 / BT02
      - `DsctRgtDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `DsctRt` | min=1 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(0\.\d{1,6})|[0,1]{1}|1\.[0]{1,6}
      - `DsctOptAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `BnedMtmrk` | min=1 | max=1 | type=`BanEndorsementMarkCode`；约束：base=xs:string; 枚举=EM00 / EM01
      - `ClrTp` | min=1 | max=1 | type=`SettlementMarkCode`；约束：base=xs:string; 枚举=CR01 / CR02
      - `DsctBBDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `DsctBBRate` | min=0 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(0\.\d{1,6})|[0,1]{1}|1\.[0]{1,6}
      - `DsctBBAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `TrdCtNo` | min=0 | max=1 | type=`Max500NumericText`；约束：base=xs:string; minLength=1; maxLength=500; pattern=[0-9]{1,500}
      - `InvInf` | min=0 | max=300 | type=`InvInfInfo`
        - `InvNum` | min=0 | max=1 | type=`Max100NumericText`；约束：base=xs:string; minLength=1; maxLength=100; pattern=[0-9]{1,100}
        - `InCode` | min=0 | max=1 | type=`Max100NumericText`；约束：base=xs:string; minLength=1; maxLength=100; pattern=[0-9]{1,100}
        - `InoDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
        - `InoAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `BtNo` | min=0 | max=1 | type=`Max100NumericText`；约束：base=xs:string; minLength=1; maxLength=100; pattern=[0-9]{1,100}
      - `Note` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
    - `DsctApplyInf` | min=1 | max=1 | ref=`DsctApplyInf`
    - `DsctApplyInf` | min=1 | max=1
      - `Name` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `EnterNo` | min=1 | max=1 | type=`MaxMin9AlphaNumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `Code` | min=1 | max=1 | type=`MaxMin6AlphaNumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{1,6}
      - `SocCode` | min=1 | max=1 | type=`MaxMin18AlphaNumericSymbolText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[-a-zA-Z0-9]{18}
      - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `AcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{12}
      - `Eres` | min=1 | max=1 | type=`Max2000Text`；约束：base=xs:string; minLength=1; maxLength=2000
    - `DsctBranchInf` | min=1 | max=1 | ref=`DsctBranchInf`
    - `DsctBranchInf` | min=1 | max=1
      - `Name` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `AcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{12}
  - `PtcptSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| BanEndorsementMarkCode | simpleType | base=xs:string; 枚举=EM00 / EM01 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max100NumericText | simpleType | base=xs:string; minLength=1; maxLength=100; pattern=[0-9]{1,100} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max2000Text | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}\\,[0-9]{12} |
| Max30AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[a-zA-Z0-9]{1,30} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max32NumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[0-9]{1,32} |
| Max35AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max500NumericText | simpleType | base=xs:string; minLength=1; maxLength=500; pattern=[0-9]{1,500} |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin100NumericText | simpleType | base=xs:string; minLength=100; maxLength=100; pattern=[0-9]{100} |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{12} |
| MaxMin18AlphaNumericSymbolText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[-a-zA-Z0-9]{18} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30} |
| MaxMin6AlphaNumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{1,6} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| PercentageRate | simpleType | base=xs:string; pattern=(0\\.\\d{1,6})\|[0,1]{1}\|1\\.[0]{1,6} |
| RepurchasedMarkCode | simpleType | base=xs:string; 枚举=BT01 / BT02 |
| SettlementMarkCode | simpleType | base=xs:string; 枚举=CR01 / CR02 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
| InvInfInfo | complexType |  |
