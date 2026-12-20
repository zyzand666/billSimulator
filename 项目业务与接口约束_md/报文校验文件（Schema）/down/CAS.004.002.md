# CAS.004.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CAS.004.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 12 |
| 全局简单类型数 | 12 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 38 |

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
      - `PrcCd` | min=1 | max=1 | type=`MaxMin9AlphaNumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `PrcMsg` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
    - `AnsInf` | min=0 | max=unbounded | ref=`AnsInf`
    - `AnsInf` | min=1 | max=1
      - `StlReqNo` | min=0 | max=1 | type=`Max24AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=24; pattern=[a-zA-Z0-9]{1,24}
      - `StlTp` | min=1 | max=1 | ref=`StlTp`
      - `StlTp` | min=1 | max=1；约束：base=xs:string; 枚举=RE1011 / RE1021 / RE1022 / RE1023 / RE1024 / RE1031 / RE1032 / RE2011 / RE2021 / RE3011 / RE3021 / RE3022 / RE3023 / RE3024 / RE4011 / RE6011 / RE7011 / RE4021 / RE4022 / RE8011 / RE8012
      - `IsBatch` | min=1 | max=1 | ref=`IsBatch`
      - `IsBatch` | min=1 | max=1；约束：base=xs:string; 枚举=1 / 0
      - `DealId` | min=0 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
      - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
      - `CdRange` | min=0 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25
      - `StlRlt` | min=1 | max=1 | ref=`StlRlt`
      - `StlRlt` | min=1 | max=1；约束：base=xs:string; 枚举=MS00 / MS01 / MS02 / MS03 / MS04 / MS05 / MS06
      - `PayBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `RcvBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `StlFailRsn` | min=0 | max=1 | ref=`StlFailRsn`
      - `StlFailRsn` | min=1 | max=1；约束：base=xs:string; 枚举=SF00 / SF01 / SF02 / SF03 / SF04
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
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max24AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=24; pattern=[a-zA-Z0-9]{1,24} |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25 |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
