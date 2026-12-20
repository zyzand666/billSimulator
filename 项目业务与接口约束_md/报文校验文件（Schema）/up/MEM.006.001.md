# MEM.006.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/MEM.006.001.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 7 |
| 全局简单类型数 | 15 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 29 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `Brinfo` | min=1 | max=1 | ref=`Brinfo`
    - `Brinfo` | min=1 | max=1
      - `MbrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `MainBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `InfElmt` | min=1 | max=1 | ref=`InfElmt`
    - `InfElmt` | min=1 | max=1
      - `CorpRep` | min=0 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `RegCap` | min=0 | max=1 | type=`CurrencyAndAmountRegCap`
      - `Addr` | min=0 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `Attn` | min=0 | max=1 | type=`Max20Text`；约束：base=xs:string; minLength=1; maxLength=20
      - `Tel` | min=0 | max=1 | type=`Max20Text2`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[-0-9]{1,20}
      - `FxCd` | min=0 | max=1 | type=`Max20Text1`；约束：base=xs:string; minLength=1; maxLength=20; pattern=(0[0-9]{2,3}-)?([2-9][0-9]{6,7})+(-[0-9]{1,4})?
      - `ZpCd` | min=0 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `Note` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
      - `Email` | min=0 | max=1 | type=`Max75Text`；约束：base=xs:string; minLength=1; maxLength=75; pattern=[a-zA-Z0-9_-]+@[a-zA-Z0-9_-]+(\.[a-zA-Z0-9_-]+)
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
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,13})\|(\\d{1,13}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20Text | simpleType | base=xs:string; minLength=1; maxLength=20 |
| Max20Text1 | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=(0[0-9]{2,3}-)?([2-9][0-9]{6,7})+(-[0-9]{1,4})? |
| Max20Text2 | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[-0-9]{1,20} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max75Text | simpleType | base=xs:string; minLength=1; maxLength=75; pattern=[a-zA-Z0-9_-]+@[a-zA-Z0-9_-]+(\\.[a-zA-Z0-9_-]+) |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| MemSysStatus | simpleType | base=xs:string; 枚举=FA00 / FA01 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmountRegCap | complexType |  |
