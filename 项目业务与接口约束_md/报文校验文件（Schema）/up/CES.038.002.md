# CES.038.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/CES.038.002.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 1 |
| 全局简单类型数 | 20 |
| 全局复杂类型数 | 13 |
| 构造成员引用数 | 37 |

## 根结构

- `Document` | min=1 | max=1 | type=`Document`
  - `MainBody` | min=1 | max=1 | type=`MainBody`
    - `MsgId` | min=1 | max=1 | type=`MsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `ModBranch ` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9}
    - `BusiType` | min=1 | max=1 | type=`BusiType`；约束：base=xs:string; 枚举=BT01 / BT02
    - `TrdType` | min=1 | max=1 | type=`TradeType`；约束：base=xs:string; 枚举=TT02 / TT03
    - `ReqMember` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6,6}
    - `ReqBranch` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9}
    - `ValidFlag` | min=1 | max=1 | type=`MaxMin1NumericText`；约束：base=xs:string; minLength=1; maxLength=1; pattern=[0-9]{1,1}
    - `CreParamType` | min=1 | max=1 | type=`CreParamType`；约束：base=xs:string; 枚举=CPT01 / CPT02
    - `CreParamTypeA` | min=0 | max=1 | type=`CreParamTypeA`
      - `MemberType` | min=1 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=0; maxLength=1000
      - `MemberList` | min=0 | max=unbounded | type=`MemberList`
        - `CpMember` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6,6}
        - `CpBranch` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9}
      - `CreParamModel` | min=1 | max=1 | type=`MaxMin1NumericText`；约束：base=xs:string; minLength=1; maxLength=1; pattern=[0-9]{1,1}
    - `CreParamTypeB` | min=0 | max=1 | type=`CreParamTypeB`
      - `MemberList` | min=0 | max=1 | type=`MemberListB`
        - `OpFlag` | min=1 | max=1 | type=`MaxMin1NumericText`；约束：base=xs:string; minLength=1; maxLength=1; pattern=[0-9]{1,1}
        - `Member` | min=1 | max=unbounded | type=`Member`
          - `CpMember` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6,6}
          - `CpBranch` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9}
          - `SelAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
          - `BuyAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
      - `ParamList` | min=0 | max=1 | type=`ParamList`
        - `OpFlag` | min=1 | max=1 | type=`MaxMin1NumericText`；约束：base=xs:string; minLength=1; maxLength=1; pattern=[0-9]{1,1}
        - `Param` | min=1 | max=unbounded | type=`Param`
          - `CreditType` | min=1 | max=1 | type=`CreditType`；约束：base=xs:string; 枚举=201 / 202 / 203 / 204 / 205 / 206 / 207 / 208 / 301
          - `TenorCode` | min=1 | max=1 | type=`TenorCode`；约束：base=xs:string; 枚举=TM000 / TM001 / TM007 / TM014 / TM030 / TM090 / TM180 / TM270 / TM360
          - `DeductCoff` | min=1 | max=1 | type=`DeductCoff`；约束：base=xs:string; pattern=(\d{1,2})|(\d{1,2}.\d{1,2})
    - `ExtInfs` | min=0 | max=1 | type=`ExtInfs`
      - `ExtInf` | min=1 | max=500 | type=`ExtInf`
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `PtcptSgntr` | min=1 | max=1 | type=`PtcptSgntr`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| BusiType | simpleType | base=xs:string; 枚举=BT01 / BT02 |
| CreParamType | simpleType | base=xs:string; 枚举=CPT01 / CPT02 |
| CreditType | simpleType | base=xs:string; 枚举=201 / 202 / 203 / 204 / 205 / 206 / 207 / 208 / 301 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,12})\|(\\d{1,12}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DeductCoff | simpleType | base=xs:string; pattern=(\\d{1,2})\|(\\d{1,2}.\\d{1,2}) |
| ISODateTime | simpleType | base=xs:dateTime |
| Max1000Text | simpleType | base=xs:string; minLength=0; maxLength=1000 |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin1NumericText | simpleType | base=xs:string; minLength=1; maxLength=1; pattern=[0-9]{1,1} |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6,6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9} |
| MemberType | simpleType | base=xs:string; 枚举=MT01 / MT02 / MT03 |
| OptType | simpleType | base=xs:string; 枚举=OPT01 / OPT02 / OPT03 |
| PowerModel | simpleType | base=xs:string; 枚举=PM00 / PM01 |
| PtcptSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| TenorCode | simpleType | base=xs:string; 枚举=TM000 / TM001 / TM007 / TM014 / TM030 / TM090 / TM180 / TM270 / TM360 |
| TradeType | simpleType | base=xs:string; 枚举=TT02 / TT03 |
| CreParamTypeA | complexType |  |
| CreParamTypeB | complexType |  |
| CurrencyAndAmount | complexType |  |
| Document | complexType |  |
| ExtInf | complexType |  |
| ExtInfs | complexType |  |
| MainBody | complexType |  |
| Member | complexType |  |
| MemberList | complexType |  |
| MemberListB | complexType |  |
| MsgId | complexType |  |
| Param | complexType |  |
| ParamList | complexType |  |
