# shcpe.371.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/shcpe.371.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 5 |
| 全局简单类型数 | 5 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 14 |

## 根结构

- `Document` | min=1 | max=1
  - `CommercialDraft371` | min=1 | max=1 | ref=`CommercialDraft371`
  - `CommercialDraft371` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `SummryDt` | min=1 | max=1 | ref=`SummryDt`
    - `SummryDt` | min=1 | max=1
      - `Dt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
    - `Ptcpt` | min=1 | max=unbounded | ref=`Ptcpt`
    - `Ptcpt` | min=1 | max=1
      - `ReqMsgType` | min=1 | max=1 | type=`ReqMsgTypeCode`；约束：base=xs:string; 枚举=shcpe.301.001 / shcpe.302.001
      - `IdNb` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30}

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30} |
| ReqMsgTypeCode | simpleType | base=xs:string; 枚举=shcpe.301.001 / shcpe.302.001 |
