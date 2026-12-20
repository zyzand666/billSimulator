# CPP.022.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/CPP.022.002.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 14 |
| 全局简单类型数 | 21 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 59 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `StlInf` | min=1 | max=1 | ref=`StlInf`
    - `StlInf` | min=1 | max=1
      - `RequestNo` | min=0 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
      - `DealNo` | min=1 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
      - `StlDt` | min=0 | max=1 | type=`ISODate`；约束：base=xs:date
      - `DraftAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `Rate` | min=0 | max=1 | type=`PercentageRate`；约束：base=xs:string; pattern=(0\.\d{1,6})|[0,1]{1}|1\.[0]{1,6}
      - `StlAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `IntAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `SettleMode` | min=0 | max=1 | ref=`SettleMode`
      - `SettleMode` | min=1 | max=1；约束：base=xs:string; 枚举=ST01 / ST02 / OLN01 / OLN02
      - `ReqType` | min=1 | max=1 | ref=`ReqType`
      - `ReqType` | min=1 | max=1；约束：base=xs:string; 枚举=RE5011
      - `ReqStatus` | min=1 | max=1 | type=`Max4AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=4; pattern=[a-zA-Z0-9]{1,4}
      - `BrokerInf` | min=0 | max=1 | ref=`BrokerInf`
      - `BrokerInf` | min=1 | max=1
        - `BranchId` | min=1 | max=1 | type=`Max9AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `SellInf` | min=0 | max=1 | ref=`SellInf`
      - `SellInf` | min=1 | max=1
        - `SellBrhId` | min=1 | max=1 | type=`MaxMin18AlphaNumericText`；约束：base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{18,18}
        - `SellAccBkCode` | min=0 | max=1 | type=`Max14NumericText`；约束：base=xs:string; minLength=1; maxLength=14; pattern=[0-9]{1,14}
        - `SellAccNo` | min=0 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `BrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9}
        - `Acct` | min=0 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `Name` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `CdAcctNo` | min=0 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
      - `BuyInf` | min=0 | max=1 | ref=`BuyInf`
      - `BuyInf` | min=1 | max=1
        - `BuyBrhId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9}
        - `BuyAccBkCode` | min=0 | max=1 | type=`Max14NumericText`；约束：base=xs:string; minLength=1; maxLength=14; pattern=[0-9]{1,14}
        - `BuyAccNo` | min=0 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `TAcctNo` | min=0 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `TAcctNm` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `FAcctNo` | min=0 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `FAcctNm` | min=0 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
    - `DraftInf` | min=1 | max=1 | ref=`DraftInf`
    - `DraftInf` | min=1 | max=1
      - `DftCode` | min=1 | max=1 | type=`Max30NumericText`；约束：base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}
      - `CdRange` | min=0 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25
      - `DftTp` | min=1 | max=1 | ref=`DftTp`
      - `DftTp` | min=1 | max=1；约束：base=xs:string; 枚举=AC01 / AC02
      - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
      - `DftMed` | min=1 | max=1 | ref=`DftMed`
      - `DftMed` | min=1 | max=1；约束：base=xs:string; 枚举=ME01 / ME02
      - `DftMatDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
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
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max10AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max14NumericText | simpleType | base=xs:string; minLength=1; maxLength=14; pattern=[0-9]{1,14} |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25 |
| Max30NumericText | simpleType | base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30} |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max32NumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max4AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=4; pattern=[a-zA-Z0-9]{1,4} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max9AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin18AlphaNumericText | simpleType | base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{18,18} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9} |
| PercentageRate | simpleType | base=xs:string; pattern=(0\\.\\d{1,6})\|[0,1]{1}\|1\\.[0]{1,6} |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
