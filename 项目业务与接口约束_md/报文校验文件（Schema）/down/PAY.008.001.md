# PAY.008.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/PAY.008.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 12 |
| 全局简单类型数 | 23 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 48 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `OrgnlMsgId` | min=0 | max=1 | ref=`OrgnlMsgId`
    - `OrgnlMsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `BizCtrlInf` | min=0 | max=1 | ref=`BizCtrlInf`
    - `BizCtrlInf` | min=1 | max=1
      - `PrcCd` | min=1 | max=1 | type=`MaxMin9AlphaNumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9}
      - `PrcMsg` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
    - `NtfyInf` | min=0 | max=1 | ref=`NtfyInf`
    - `NtfyInf` | min=1 | max=1
      - `PymntId` | min=1 | max=1 | type=`Max20AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}
      - `PymntUpdtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
      - `NtfyTrgt` | min=1 | max=1 | type=`TrgtCode`；约束：base=xs:string; 枚举=TG01 / TG02 / TG03 / TG04
      - `DrftNtfyTp` | min=1 | max=1 | type=`OrdrNtfyTpCode`；约束：base=xs:string; 枚举=DNT01 / DNT02 / DNT03 / DNT04
      - `Ticket` | min=0 | max=1 | type=`Max128Text`；约束：base=xs:string; minLength=1; maxLength=128
    - `DrftLst` | min=0 | max=1 | ref=`DrftLst`
    - `DrftLst` | min=1 | max=1
      - `DrftListInf` | min=1 | max=unbounded | ref=`DrftListInf`
      - `DrftListInf` | min=1 | max=1
        - `DraftBasicInf` | min=1 | max=1 | ref=`DraftBasicInf`
        - `DraftBasicInf` | min=1 | max=1
          - `BpNo` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30}
          - `CdRange` | min=0 | max=1 | type=`Max25Text`；约束：base=xs:string; minLength=1; maxLength=25
          - `BpAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
          - `StdAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `DraftStatusInf` | min=1 | max=1 | ref=`DraftStatusInf`
        - `DraftStatusInf` | min=1 | max=1
          - `BnedMtmrk` | min=1 | max=1 | type=`BanEndorsementMarkCode`；约束：base=xs:string; 枚举=EM00 / EM01
          - `RiskStatus` | min=1 | max=1 | type=`MaxMin4AlphaNumericText`；约束：base=xs:string; minLength=4; maxLength=4; pattern=[a-zA-Z0-9]{4,4}
          - `CdStatus` | min=0 | max=1 | type=`MaxMin4AlphaNumericText`；约束：base=xs:string; minLength=4; maxLength=4; pattern=[a-zA-Z0-9]{4,4}
          - `CdTransFlag` | min=0 | max=1 | type=`MaxMin6AlphaNumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6,6}
          - `PymnSts` | min=0 | max=1 | type=`MaxMin4AlphaNumericText`；约束：base=xs:string; minLength=4; maxLength=4; pattern=[a-zA-Z0-9]{4,4}
        - `PrrxySi` | min=1 | max=1 | type=`YON`；约束：base=xs:string; 枚举=1 / 0
      - `Rmrk` | min=0 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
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
| BanEndorsementMarkCode | simpleType | base=xs:string; 枚举=EM00 / EM01 |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DftTypeCode | simpleType | base=xs:string; 枚举=DT00 / DT01 / DT02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max128Text | simpleType | base=xs:string; minLength=1; maxLength=128 |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max20AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20} |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max25Text | simpleType | base=xs:string; minLength=1; maxLength=25 |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max4096Text | simpleType | base=xs:string; minLength=1; maxLength=4096 |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30} |
| MaxMin4AlphaNumericText | simpleType | base=xs:string; minLength=4; maxLength=4; pattern=[a-zA-Z0-9]{4,4} |
| MaxMin6AlphaNumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6,6} |
| MaxMin9AlphaNumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| OrdrNtfyTpCode | simpleType | base=xs:string; 枚举=DNT01 / DNT02 / DNT03 / DNT04 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| TrgtCode | simpleType | base=xs:string; 枚举=TG01 / TG02 / TG03 / TG04 |
| YON | simpleType | base=xs:string; 枚举=1 / 0 |
| CurrencyAndAmount | complexType |  |
