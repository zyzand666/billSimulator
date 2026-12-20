# shcpe.355.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/shcpe.355.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 8 |
| 全局简单类型数 | 8 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 28 |

## 根结构

- `Document` | min=1 | max=1
  - `CommercialDraft355` | min=1 | max=1 | ref=`CommercialDraft355`
  - `CommercialDraft355` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `SettleInfo` | min=1 | max=1 | ref=`SettleInfo`
    - `SettleInfo` | min=1 | max=1
      - `RequestType` | min=1 | max=1 | type=`rqTp`；约束：base=xs:string; 枚举=RT01
      - `Dt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
    - `ComrclDrft` | min=1 | max=2000 | ref=`ComrclDrft`
    - `ComrclDrft` | min=1 | max=1
      - `IdNb` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30}
      - `RqInfo` | min=1 | max=1 | ref=`RqInfo`
      - `RqInfo` | min=1 | max=1
        - `Acct` | min=1 | max=1 | ref=`Acct`
        - `Acct` | min=1 | max=1
          - `AcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
          - `Id` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
          - `Nm` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `RvInfo` | min=1 | max=1 | ref=`RvInfo`
      - `RvInfo` | min=1 | max=1
        - `Acct` | min=1 | max=1 | ref=`Acct`
        - `Acct` | min=1 | max=1
          - `AcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
          - `Id` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
          - `Nm` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30} |
| rqTp | simpleType | base=xs:string; 枚举=RT01 |
