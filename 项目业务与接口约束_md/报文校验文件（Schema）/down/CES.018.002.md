# CES.018.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CES.018.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 1 |
| 全局简单类型数 | 30 |
| 全局复杂类型数 | 16 |
| 构造成员引用数 | 64 |

## 根结构

- `Document` | min=1 | max=1 | type=`Document`
  - `MainBody` | min=1 | max=1 | type=`MainBody`
    - `MsgId` | min=1 | max=1 | type=`MsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `OrgnlMsgId` | min=1 | max=1 | type=`OrgnlMsgId`
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `IoiReqInf` | min=1 | max=1 | type=`IoiReqInf`
      - `ReqId` | min=1 | max=1 | type=`MaxMin16AlphaNumericText`；约束：base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16}
      - `ReqTime` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `QuoteOp` | min=1 | max=1 | type=`QuoteOp`；约束：base=xs:string; 枚举=0 / 1
      - `ModTimes` | min=0 | max=1 | type=`Max3NumericText`；约束：base=xs:string; minLength=1; maxLength=3; pattern=[1-9]\d{0,2}
      - `BusiType` | min=1 | max=1 | type=`BusiType`；约束：base=xs:string; 枚举=BT03
      - `TrdDir` | min=1 | max=1 | type=`CrDir`；约束：base=xs:string; 枚举=CRD01 / CRD02
      - `SendRange` | min=1 | max=1 | type=`SendRange`；约束：base=xs:string; 枚举=0 / 1
      - `SndList` | min=0 | max=1 | type=`SndList`
        - `UserId` | min=1 | max=unbounded | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
    - `ReqInf` | min=1 | max=1 | type=`ReqInf`
      - `BranchId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `ProductId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
      - `UserId` | min=1 | max=1 | type=`Max10AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10}
    - `ReqFctInf` | min=1 | max=1 | type=`ReqFctInf`
      - `CdType` | min=1 | max=1 | type=`CdType`；约束：base=xs:string; 枚举=AC01 / AC02
      - `CdMedia` | min=1 | max=1 | type=`CdMedia`；约束：base=xs:string; 枚举=ME01 / ME02
      - `SumAmt` | min=0 | max=1 | type=`CurrencyOfTenThous`
      - `MinTenorDays` | min=0 | max=1 | type=`TenorCode`；约束：base=xs:string; 枚举=TM000 / TM001 / TM007 / TM014 / TM030 / TM090 / TM180 / TM270 / TM360
      - `MaxTenorDays` | min=0 | max=1 | type=`TenorCode`；约束：base=xs:string; 枚举=TM000 / TM001 / TM007 / TM014 / TM030 / TM090 / TM180 / TM270 / TM360
      - `TrdRate` | min=0 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(\d{1,1})|(\d{1,1}\.\d{1,6})
      - `TrdRate2` | min=0 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(\d{1,1})|(\d{1,1}\.\d{1,6})
      - `YieldRate` | min=0 | max=1 | type=`PercentRate`；约束：base=xs:string; pattern=([-]{0,1}\d{1,7})|([-]{0,1}\d{1,7}\.\d{1,6})
      - `TradeCpType` | min=0 | max=1 | type=`Max1000Text`；约束：base=xs:string; minLength=1; maxLength=1000
      - `AcceptType` | min=0 | max=1 | type=`Max2000Text`；约束：base=xs:string; minLength=1; maxLength=2000
      - `AcptbhType` | min=0 | max=1 | type=`Max2000Text`；约束：base=xs:string; minLength=1; maxLength=2000
      - `Notes` | min=0 | max=1 | type=`Max50Text`；约束：base=xs:string; minLength=1; maxLength=50
    - `AddBlist` | min=0 | max=1 | type=`AddBlist`
      - `Bill` | min=1 | max=500 | type=`Bill`
        - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
        - `CdRange` | min=0 | max=1 | type=`CdRangeType`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}|[0]
        - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `DueDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `MatDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `DsctDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `IssDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `DwrName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `PayName` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `AcptSvcrBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `DsctBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `AddGrntBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `AcptCfmBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `AcptGrntBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `DsctGrntBrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `AcceptType` | min=0 | max=1 | type=`CreditType`；约束：base=xs:string; 枚举=201 / 202 / 203 / 204 / 205 / 206 / 207 / 208 / 301
        - `AcptbhType` | min=0 | max=1 | type=`CreditType`；约束：base=xs:string; 枚举=201 / 202 / 203 / 204 / 205 / 206 / 207 / 208 / 301
    - `DelBlist` | min=0 | max=1 | type=`DelBlist`
      - `Bill` | min=1 | max=500 | type=`DelBill`
        - `CdNo` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
        - `CdRange` | min=0 | max=1 | type=`CdRangeType`；约束：base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}|[0]
    - `ExtInfs` | min=0 | max=1 | type=`ExtInfs`
      - `ExtInf` | min=1 | max=500 | type=`ExtInf`
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `CdesSgntr` | min=1 | max=1 | type=`CdesSgntr`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| BusiType | simpleType | base=xs:string; 枚举=BT03 |
| CdMedia | simpleType | base=xs:string; 枚举=ME01 / ME02 |
| CdRangeType | simpleType | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}\|[0] |
| CdSelectMode | simpleType | base=xs:string; 枚举=CSM01 / CSM02 |
| CdType | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| CdesSgntr | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CrDir | simpleType | base=xs:string; 枚举=CRD01 / CRD02 |
| CreditType | simpleType | base=xs:string; 枚举=201 / 202 / 203 / 204 / 205 / 206 / 207 / 208 / 301 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| CurrencyOfTenThous_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,12})\|(\\d{1,12}\\.\\d{1,2}) |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max1000Text | simpleType | base=xs:string; minLength=1; maxLength=1000 |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max2000Text | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max3NumericText | simpleType | base=xs:string; minLength=1; maxLength=3; pattern=[1-9]\\d{0,2} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max50Text | simpleType | base=xs:string; minLength=1; maxLength=50 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin16AlphaNumericText | simpleType | base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| PercentRate | simpleType | base=xs:string; pattern=([-]{0,1}\\d{1,7})\|([-]{0,1}\\d{1,7}\\.\\d{1,6}) |
| PercentageRate | simpleType | base=xs:string; pattern=(\\d{1,1})\|(\\d{1,1}\\.\\d{1,6}) |
| QuoteOp | simpleType | base=xs:string; 枚举=0 / 1 |
| SendRange | simpleType | base=xs:string; 枚举=0 / 1 |
| TenorCode | simpleType | base=xs:string; 枚举=TM000 / TM001 / TM007 / TM014 / TM030 / TM090 / TM180 / TM270 / TM360 |
| AddBlist | complexType |  |
| Bill | complexType |  |
| CurrencyAndAmount | complexType |  |
| CurrencyOfTenThous | complexType |  |
| DelBill | complexType |  |
| DelBlist | complexType |  |
| Document | complexType |  |
| ExtInf | complexType |  |
| ExtInfs | complexType |  |
| IoiReqInf | complexType |  |
| MainBody | complexType |  |
| MsgId | complexType |  |
| OrgnlMsgId | complexType |  |
| ReqFctInf | complexType |  |
| ReqInf | complexType |  |
| SndList | complexType |  |
