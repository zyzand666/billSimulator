# PAY.011.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/PAY.011.001.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 6 |
| 全局简单类型数 | 12 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 20 |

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
      - `FnclInstsTp` | min=1 | max=1 | type=`TrgtCode`；约束：base=xs:string; 枚举=TG01 / TG02 / TG03 / TG04
      - `PymntId` | min=1 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
      - `DtlMk` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=1 / 0
      - `Note` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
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
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| TrgtCode | simpleType | base=xs:string; 枚举=TG01 / TG02 / TG03 / TG04 |
| YON | simpleType | base=xs:string; 枚举=1 / 0 |
