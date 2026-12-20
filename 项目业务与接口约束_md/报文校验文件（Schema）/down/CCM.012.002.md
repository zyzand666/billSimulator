# CCM.012.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CCM.012.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 8 |
| 全局简单类型数 | 7 |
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
    - `OrgnlMsgId` | min=1 | max=1 | ref=`OrgnlMsgId`
    - `OrgnlMsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `BizCtrlInf` | min=1 | max=1 | ref=`BizCtrlInf`
    - `BizCtrlInf` | min=1 | max=1
      - `PrcCd` | min=1 | max=1 | type=`MaxMin9AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `PrcMsg` | min=1 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
    - `AnsInf` | min=0 | max=1 | ref=`AnsInf`
    - `AnsInf` | min=1 | max=1
      - `ForMsgId` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `ChkDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `OrgnlMsg` | min=0 | max=1
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=1 | max=unbounded | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
