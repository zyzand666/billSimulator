# CPR.018.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/CPR.018.001.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 7 |
| 全局简单类型数 | 8 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 21 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `QryTp` | min=1 | max=1 | ref=`QryTp`
    - `QryTp` | min=1 | max=1
      - `QryTpCode` | min=1 | max=1 | type=`QryTp`；约束：base=xs:string; 枚举=QT01 / QT02
    - `BpInf` | min=0 | max=1 | ref=`BpInf`
    - `BpInf` | min=1 | max=1
      - `BpNo` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30}
      - `CdRange` | min=1 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25; pattern=|0|[0-9]{12}\,[0-9]{12}
    - `VtCdInf` | min=0 | max=1 | ref=`VtCdInf`
    - `VtCdInf` | min=1 | max=1
      - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
    - `QryInf` | min=1 | max=1 | ref=`QryInf`
    - `QryInf` | min=1 | max=1
      - `QryBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,12}
  - `PtcptSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| ISODateTime | simpleType | base=xs:dateTime |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=\|0\|[0-9]{12}\\,[0-9]{12} |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,12} |
| QryTp | simpleType | base=xs:string; 枚举=QT01 / QT02 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
