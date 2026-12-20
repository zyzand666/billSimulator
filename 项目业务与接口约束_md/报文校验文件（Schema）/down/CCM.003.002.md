# CCM.003.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CCM.003.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 10 |
| 全局简单类型数 | 15 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 43 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `PcInf` | min=1 | max=1 | ref=`PcInf`
    - `PcInf` | min=1 | max=1
      - `ChngNb` | min=1 | max=1 | type=`Max8NumericText`；约束：base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8}
      - `TtlNb` | min=1 | max=1 | type=`Max8NumericText`；约束：base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8}
      - `StartNb` | min=1 | max=1 | type=`Max8NumericText`；约束：base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8}
      - `EndNb` | min=1 | max=1 | type=`Max8NumericText`；约束：base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8}
      - `ChngRcrdNb` | min=1 | max=1 | type=`Max8NumericText`；约束：base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8}
    - `ChngInf` | min=1 | max=unbounded | ref=`ChngInf`
    - `ChngInf` | min=1 | max=1
      - `ChngTp` | min=1 | max=1 | ref=`ChngTp`
      - `ChngTp` | min=1 | max=1；约束：base=xs:string; 枚举=CC00 / CC01 / CC02
      - `FctvTp` | min=1 | max=1 | ref=`FctvTp`
      - `FctvTp` | min=1 | max=1；约束：base=xs:string; 枚举=FT00 / FT01
      - `FctvDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `IfctvDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `BkCd` | min=1 | max=1 | type=`Max14Text`；约束：base=xs:string; minLength=1; maxLength=14
      - `PtcptTp` | min=1 | max=1 | ref=`PtcptTp`
      - `PtcptTp` | min=1 | max=1；约束：base=xs:string; 枚举=01 / 02 / 03 / 04 / 05 / 06 / 07 / 08
      - `BkCtgyCd` | min=1 | max=1 | type=`MaxMin3NumericText`；约束：base=xs:string; minLength=3; maxLength=3; pattern=[0-9]{1,3}
      - `DrctBkCd` | min=1 | max=1 | type=`Max14Text`；约束：base=xs:string; minLength=1; maxLength=14
      - `LglPrsn` | min=1 | max=1 | type=`Max14Text`；约束：base=xs:string; minLength=1; maxLength=14
      - `HghPtcpt` | min=0 | max=1 | type=`Max70Text`；约束：base=xs:string; minLength=1; maxLength=70
      - `BrBkCd` | min=0 | max=1 | type=`Max14Text`；约束：base=xs:string; minLength=1; maxLength=14
      - `ChrgBkCd` | min=0 | max=1 | type=`Max14Text`；约束：base=xs:string; minLength=1; maxLength=14
      - `NdCd` | min=1 | max=1 | type=`MaxMin4NumericText`；约束：base=xs:string; minLength=4; maxLength=4; pattern=[0-9]{1,4}
      - `CityCd` | min=1 | max=1 | type=`Max6NumericText`；约束：base=xs:string; minLength=1; maxLength=6; pattern=[0-9]{1,6}
      - `PtcptNm` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `Sgn` | min=1 | max=1 | type=`MaxMin1NumericText`；约束：base=xs:string; minLength=1; maxLength=1; pattern=[0-9]{1,1}
      - `Tel` | min=0 | max=1 | type=`Max50Text`；约束：base=xs:string; minLength=1; maxLength=50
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
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max14Text | simpleType | base=xs:string; minLength=1; maxLength=14 |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max50Text | simpleType | base=xs:string; minLength=1; maxLength=50 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| Max6NumericText | simpleType | base=xs:string; minLength=1; maxLength=6; pattern=[0-9]{1,6} |
| Max70Text | simpleType | base=xs:string; minLength=1; maxLength=70 |
| Max8NumericText | simpleType | base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8} |
| MaxMin1NumericText | simpleType | base=xs:string; minLength=1; maxLength=1; pattern=[0-9]{1,1} |
| MaxMin3NumericText | simpleType | base=xs:string; minLength=3; maxLength=3; pattern=[0-9]{1,3} |
| MaxMin4NumericText | simpleType | base=xs:string; minLength=4; maxLength=4; pattern=[0-9]{1,4} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
