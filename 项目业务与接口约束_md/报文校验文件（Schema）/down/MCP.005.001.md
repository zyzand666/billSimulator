# MCP.005.001

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/down/MCP.005.001.xsd |
| --- | --- |
| 方向 | 下行 |
| 全局元素数 | 10 |
| 全局简单类型数 | 27 |
| 全局复杂类型数 | 1 |
| 构造成员引用数 | 64 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `DrftStsAltrnInf` | min=1 | max=1 | ref=`DrftStsAltrnInf`
    - `DrftStsAltrnInf` | min=1 | max=1
      - `Dt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
      - `BusiScnarsCode` | min=0 | max=1 | type=`MCPBusiScenariosCode`；约束：base=xs:string; 枚举=MP0501 / MP0502 / MP0503 / MP0504 / MP0505 / MP0506 / MP0507 / MP0508 / MP0509 / MP0510 / MP0511 / MP0512 / MP0513 / MP0514 / MP0515 / MP0516 / MP0517 / MP0518 / MP0519 / MP0520
      - `Note` | min=0 | max=1 | type=`Max300Text`；约束：base=xs:string; minLength=1; maxLength=300
    - `DraftBasicInf` | min=1 | max=1 | ref=`DraftBasicInf`
    - `DraftBasicInf` | min=1 | max=1
      - `CdNo` | min=1 | max=1 | type=`MaxMin30NumericText`；约束：base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30}
      - `CdAmt` | min=1 | max=1 | type=`CurrencyAndAmount`
    - `CdStatus` | min=1 | max=1 | type=`MaxMin6AlphaNumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{1,6}
    - `Sgnr` | min=1 | max=1 | ref=`Sgnr`
    - `Sgnr` | min=1 | max=1
      - `Nm` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
      - `CmonId` | min=1 | max=1 | type=`CmonCd`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[\-a-zA-Z0-9]{1,10}
      - `Acct` | min=1 | max=1 | ref=`Acct`
      - `Acct` | min=1 | max=1
        - `Id` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
        - `AcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
      - `BrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
    - `MigrationDrftHisInfo` | min=1 | max=1 | ref=`MigrationDrftHisInfo`
    - `MigrationDrftHisInfo` | min=1 | max=1
      - `ComrclDrft` | min=1 | max=1
      - `HistoryInf` | min=0 | max=unbounded | ref=`HistoryInf`
      - `HistoryInf` | min=1 | max=1
        - `Rqstr` | min=1 | max=1 | ref=`Rqstr`
        - `Rqstr` | min=1 | max=1
          - `Nm` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
          - `CmonId` | min=1 | max=1 | type=`CmonCd`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[\-a-zA-Z0-9]{1,10}
          - `Acct` | min=1 | max=1 | ref=`Acct`
          - `Acct` | min=1 | max=1
            - `Id` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
            - `AcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
          - `BrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `PrxyPropstn` | min=0 | max=1 | type=`ProxyPropositionCode`；约束：base=xs:string; 枚举=PP00 / PP01
        - `Sgnr` | min=0 | max=1 | ref=`Sgnr`
        - `Sgnr` | min=1 | max=1
          - `Nm` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
          - `CmonId` | min=1 | max=1 | type=`CmonCd`；约束：base=xs:string; minLength=1; maxLength=10; pattern=[\-a-zA-Z0-9]{1,10}
          - `Acct` | min=1 | max=1 | ref=`Acct`
          - `Acct` | min=1 | max=1
            - `Id` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
            - `AcctSvcr` | min=1 | max=1 | type=`MaxMin12NumericText`；约束：base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}
          - `BrId` | min=0 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}
        - `PrxySgntr` | min=0 | max=1 | type=`ProxySignatureCode`；约束：base=xs:string; 枚举=PS00 / PS01
        - `MCPEndorTp` | min=1 | max=1 | type=`MCPEndorTp`；约束：base=xs:string; 枚举=MT01 / MT02
        - `Amt` | min=1 | max=1 | type=`CurrencyAndAmount`
        - `DlAmt` | min=0 | max=1 | type=`CurrencyAndAmount`
        - `Tp` | min=0 | max=1 | type=`RecourseTypeCode`；约束：base=xs:string; 枚举=RT00 / RT01
        - `ReqDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `RspDt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
        - `SgnUpMk` | min=1 | max=1 | type=`SignUpMarkCode`；约束：base=xs:string; 枚举=SU00 / SU01 / SU02
        - `RcrsRsnCd` | min=0 | max=1 | type=`RecourseReasonCode`；约束：base=xs:string; 枚举=RC00 / RC01
        - `ReqNote` | min=0 | max=1 | type=`Max500Text`；约束：base=xs:string; minLength=1; maxLength=500
        - `DshnrCd` | min=0 | max=1 | type=`EcdsDishonorCode`；约束：base=xs:string; 枚举=DC00 / DC01 / DC02 / DC03 / DC04 / DC05 / DC06 / DC07 / DC08 / DC09
        - `RspNote` | min=0 | max=1 | type=`Max500Text`；约束：base=xs:string; minLength=1; maxLength=500
        - `RcrsrRspNote` | min=0 | max=1 | type=`Max500Text`；约束：base=xs:string; minLength=1; maxLength=500
  - `CdesSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| BanEndorsementMarkCode | simpleType | base=xs:string; 枚举=EM00 / EM01 |
| CmonCd | simpleType | base=xs:string; minLength=1; maxLength=10; pattern=[\\-a-zA-Z0-9]{1,10} |
| CurrencyAndAmount_SimpleType | simpleType | base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyCode | simpleType | base=xs:string; pattern=CNY |
| DraftTypeCode | simpleType | base=xs:string; 枚举=AC01 / AC02 |
| EcdsDishonorCode | simpleType | base=xs:string; 枚举=DC00 / DC01 / DC02 / DC03 / DC04 / DC05 / DC06 / DC07 / DC08 / DC09 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| MCPBusiScenariosCode | simpleType | base=xs:string; 枚举=MP0501 / MP0502 / MP0503 / MP0504 / MP0505 / MP0506 / MP0507 / MP0508 / MP0509 / MP0510 / MP0511 / MP0512 / MP0513 / MP0514 / MP0515 / MP0516 / MP0517 / MP0518 / MP0519 / MP0520 |
| MCPEndorTp | simpleType | base=xs:string; 枚举=MT01 / MT02 |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max300Text | simpleType | base=xs:string; minLength=1; maxLength=300 |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin12NumericText | simpleType | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12} |
| MaxMin30NumericText | simpleType | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30} |
| MaxMin6AlphaNumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{1,6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| ProxyPropositionCode | simpleType | base=xs:string; 枚举=PP00 / PP01 |
| ProxySignatureCode | simpleType | base=xs:string; 枚举=PS00 / PS01 |
| RecourseReasonCode | simpleType | base=xs:string; 枚举=RC00 / RC01 |
| RecourseTypeCode | simpleType | base=xs:string; 枚举=RT00 / RT01 |
| RoleCode | simpleType | base=xs:string; 枚举=RC00 / RC01 / RC02 / RC03 / RC04 / RC05 |
| SignUpMarkCode | simpleType | base=xs:string; 枚举=SU00 / SU01 / SU02 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
| CurrencyAndAmount | complexType |  |
