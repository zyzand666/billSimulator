# CCM.010.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CCM.010.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 10 |
| 全局简单类型数 | 10 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 35 |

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
    - `Qryr` | min=1 | max=1 | ref=`Qryr`
    - `Qryr` | min=1 | max=1
      - `MbrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `BrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `Rspnr` | min=1 | max=1 | ref=`Rspnr`
    - `Rspnr` | min=1 | max=1
      - `MbrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}
      - `BrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `BizQryInf` | min=1 | max=1 | ref=`BizQryInf`
    - `BizQryInf` | min=1 | max=1
      - `QryDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `QryId` | min=1 | max=1 | type=`MaxMin8NumericText`；约束：base=xs:string; minLength=8; maxLength=8; pattern=[0-9]{1,8}
    - `BizRspnInf` | min=1 | max=1 | ref=`BizRspnInf`
    - `BizRspnInf` | min=1 | max=1
      - `RspnDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `RspnId` | min=1 | max=1 | type=`MaxMin8NumericText`；约束：base=xs:string; minLength=8; maxLength=8; pattern=[0-9]{1,8}
      - `Cnts` | min=1 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=1; maxLength=1000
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
| Max1000Text | simpleType | base=xs:string; minLength=1; maxLength=1000 |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6} |
| MaxMin8NumericText | simpleType | base=xs:string; minLength=8; maxLength=8; pattern=[0-9]{1,8} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
