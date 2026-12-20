# MEM.002.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/MEM.002.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 4 |
| 全局简单类型数 | 25 |
| 全局复杂类型数 | 3 |
| 构造成员引用数 | 44 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | type=`MessageIdentification1`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `BrInfElmt` | min=1 | max=unbounded | type=`BranchInformationElement1`
      - `AltrnTp` | min=1 | max=1 | type=`AltrnTp`；约束：base=xs:string; 枚举=AT01 / AT02
      - `AltrnTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
      - `MbrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `BrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `BrCd` | min=1 | max=1 | type=`MaxMin21NumericText`；约束：base=xs:string; minLength=21; maxLength=21; pattern=[0-9]{1,21}
      - `BrTp` | min=1 | max=1 | type=`BranchType`；约束：base=xs:string; 枚举=1 / 2 / 3 / 4 / 5 / 6 / 7 / 8
      - `BrClss` | min=1 | max=1 | type=`BranchClass`；约束：base=xs:string; 枚举=101 / 201 / 202 / 203 / 204 / 205 / 206 / 207 / 208 / 301 / 302 / 303 / 304 / 305 / 306 / 307 / 308 / 309 / 310 / 311 / 401 / 402 / 403 / 404 / 405 / 406 / 407 / 408 / 409 / 410 / 411 / 412 / 413 / 501 / 502 / 503 / 504 / 505 / 506 / 507 / 508 / 509 / 510 / 511 / 601 / 602 / 603 / 604 / 605 / 701 / 702 / 703 / 704 / 705 / 706 / 707 / 708 / 709 / 801 / 802 / 803 / 804 / 805 / 806 / 807 / 808 / 809 / 312
      - `FullNmZh` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `FullNmEn` | min=0 | max=1 | type=`Max200Text`；约束：base=xs:string; minLength=1; maxLength=200
      - `ShrtNmZh` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `ShrtNmEn` | min=0 | max=1 | type=`Max90Text`；约束：base=xs:string; minLength=1; maxLength=90
      - `SocCode` | min=0 | max=1 | type=`MaxMin18AlphaNumericSymbolText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[-a-zA-Z0-9]{1,18}
      - `PrCd` | min=1 | max=1 | type=`Province`；约束：base=xs:string; 枚举=11 / 12 / 31 / 50 / 13 / 14 / 21 / 22 / 23 / 32 / 33 / 34 / 35 / 36 / 37 / 41 / 42 / 43 / 44 / 45 / 46 / 51 / 52 / 53 / 61 / 62 / 63 / 15 / 54 / 64 / 65 / 81 / 82 / 71
      - `BrCorpClss` | min=1 | max=1 | type=`CorpClass`；约束：base=xs:string; 枚举=CC00 / CC01 / CC02
      - `ProdBegDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `ProdEndDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `BrSts` | min=1 | max=1 | type=`BrStatus`；约束：base=xs:string; 枚举=ST01 / ST02 / ST03
      - `TxAcctSts` | min=0 | max=1 | type=`BrStatus`；约束：base=xs:string; 枚举=ST01 / ST02 / ST03
      - `RegAcctSts` | min=0 | max=1 | type=`BrStatus`；约束：base=xs:string; 枚举=ST01 / ST02 / ST03
      - `CorpRep` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `RegCap` | min=0 | max=1 | type=`CurrencyAndAmountRegCap`
      - `Addr` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `Attn` | min=1 | max=1 | type=`Max20Text1`；约束：base=xs:string; minLength=1; maxLength=20
      - `Tel` | min=1 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[-0-9]{1,20}
      - `FxCd` | min=1 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[-0-9]{1,20}
      - `ZpCd` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `SysPartyAcctSvcr` | min=0 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
      - `EcdsAcctSvcr` | min=0 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
      - `EcdsAcctId` | min=0 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `Note` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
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
| AltrnTp | simpleType | base=xs:string; 枚举=AT01 / AT02 |
| BrStatus | simpleType | base=xs:string; 枚举=ST01 / ST02 / ST03 |
| BranchClass | simpleType | base=xs:string; 枚举=101 / 201 / 202 / 203 / 204 / 205 / 206 / 207 / 208 / 301 / 302 / 303 / 304 / 305 / 306 / 307 / 308 / 309 / 310 / 311 / 401 / 402 / 403 / 404 / 405 / 406 / 407 / 408 / 409 / 410 / 411 / 412 / 413 / 501 / 502 / 503 / 504 / 505 / 506 / 507 / 508 / 509 / 510 / 511 / 601 / 602 / 603 / 604 / 605 / 701 / 702 / 703 / 704 / 705 / 706 / 707 / 708 / 709 / 801 / 802 / 803 / 804 / 805 / 806 / 807 / 808 / 809 / 312 |
| BranchType | simpleType | base=xs:string; 枚举=1 / 2 / 3 / 4 / 5 / 6 / 7 / 8 |
| CorpClass | simpleType | base=xs:string; 枚举=CC00 / CC01 / CC02 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,13})\|(\\d{1,13}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max200Text | simpleType | base=xs:string; minLength=1; maxLength=200 |
| Max20Text | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[-0-9]{1,20} |
| Max20Text1 | simpleType | base=xs:string; minLength=1; maxLength=20 |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max90Text | simpleType | base=xs:string; minLength=1; maxLength=90 |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12} |
| MaxMin18AlphaNumericSymbolText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[-a-zA-Z0-9]{1,18} |
| MaxMin21NumericText | simpleType | base=xs:string; minLength=21; maxLength=21; pattern=[0-9]{1,21} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| Province | simpleType | base=xs:string; 枚举=11 / 12 / 31 / 50 / 13 / 14 / 21 / 22 / 23 / 32 / 33 / 34 / 35 / 36 / 37 / 41 / 42 / 43 / 44 / 45 / 46 / 51 / 52 / 53 / 61 / 62 / 63 / 15 / 54 / 64 / 65 / 81 / 82 / 71 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| BranchInformationElement1 | complexType |  |
| CurrencyAndAmountRegCap | complexType |  |
| MessageIdentification1 | complexType |  |
