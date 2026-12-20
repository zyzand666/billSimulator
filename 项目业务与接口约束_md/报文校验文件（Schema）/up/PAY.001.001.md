# PAY.001.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/PAY.001.001.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 9 |
| 全局简单类型数 | 24 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 33 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `RqInf` | min=1 | max=1 | ref=`RqInf`
    - `RqInf` | min=1 | max=1
      - `BndOprtTp` | min=1 | max=1 | type=`BndOprtTpCode`；约束：base=xs:string; 枚举=BN01 / BN02
      - `SignTyp` | min=0 | max=1 | type=`SignType`；约束：base=xs:string; 枚举=SGT0 / SGT1
      - `Rmrk` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
    - `BndOprInf` | min=1 | max=1 | ref=`BndOprInf`
    - `BndOprInf` | min=1 | max=1
      - `PltfrmId` | min=1 | max=1 | type=`Max6NumericText`；约束：base=xs:string; minLength=1; maxLength=6; pattern=[0-9]{1,6}
      - `EntrprsUnfdSclCrdtCd` | min=1 | max=1 | type=`MaxMin18AlphaNumericSymbolText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\-]{1,18}
      - `EntrprsNm` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `EntrprsPlafrmAcct` | min=0 | max=1 | ref=`EntrprsPlafrmAcct`
      - `EntrprsPlafrmAcct` | min=1 | max=1
        - `Id` | min=1 | max=unbounded | type=`Max50Text`；约束：base=xs:string; minLength=1; maxLength=50
      - `CdAcctInf` | min=1 | max=1 | ref=`CdAcctInf`
      - `CdAcctInf` | min=1 | max=1
        - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6,6}
        - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9}
        - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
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
| BndOprtTpCode | simpleType | base=xs:string; 枚举=BN01 / BN02 |
| ISODateTime | simpleType | base=xs:dateTime |
| Max128Text | simpleType | base=xs:string; minLength=1; maxLength=128 |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-z][A-Z][0-9]{1,20} |
| Max20Text | simpleType | base=xs:string; minLength=1; maxLength=20 |
| Max20Text1 | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[-0-9]{1,20} |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25 |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-z][A-Z][0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max50Text | simpleType | base=xs:string; minLength=1; maxLength=50 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max6NumericText | simpleType | base=xs:string; minLength=1; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin18AlphaNumericSymbolText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\\-]{1,18} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30,30} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6,6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9} |
| MemSysStatus | simpleType | base=xs:string; 枚举=FA00 / FA01 |
| SignType | simpleType | base=xs:string; 枚举=SGT0 / SGT1 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| YON | simpleType | base=xs:string; minLength=1; maxLength=1; pattern=[0-9]{1,1} |
