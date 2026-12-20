# MEM.001.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/MEM.001.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 6 |
| 全局简单类型数 | 14 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 26 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `MbrInfElmt` | min=1 | max=unbounded | ref=`MbrInfElmt`
    - `MbrInfElmt` | min=1 | max=1
      - `AltrnTp` | min=1 | max=1 | type=`AltrnTp`；约束：base=xs:string; 枚举=AT01 / AT02
      - `AltrnTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
      - `MbrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `MbrTp` | min=1 | max=1 | type=`MemberType`；约束：base=xs:string; 枚举=MT01 / MT02 / MT03 / MT04 / MT05 / MT06
      - `MbrNm` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `MbrSts` | min=1 | max=1 | type=`Status`；约束：base=xs:string; 枚举=ST01 / ST02
      - `SocCode` | min=0 | max=1 | type=`MaxMin18AlphaNumericSymbolText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\-]{1,18}
      - `MbrAcctSvcr` | min=0 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
      - `ClearMode` | min=0 | max=1 | type=`ClearMode`；约束：base=xs:string; 枚举=CLE001 / CLE002 / CLE003
      - `SettleConfirm` | min=0 | max=1 | type=`SettleConfirm`；约束：base=xs:string; 枚举= / 1 / 2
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
| ClearMode | simpleType | base=xs:string; 枚举=CLE001 / CLE002 / CLE003 |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12} |
| MaxMin18AlphaNumericSymbolText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\\-]{1,18} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MemberType | simpleType | base=xs:string; 枚举=MT01 / MT02 / MT03 / MT04 / MT05 / MT06 |
| SettleConfirm | simpleType | base=xs:string; 枚举= / 1 / 2 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| Status | simpleType | base=xs:string; 枚举=ST01 / ST02 |
| YON | simpleType | base=xs:string; 枚举=0 / 1 |
