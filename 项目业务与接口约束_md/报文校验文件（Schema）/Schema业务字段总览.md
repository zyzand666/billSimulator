# Schema 业务字段与约束总览

| 统计项 | 结果 |
| --- | --- |
| XSD 数量 | 269 |
| 不同字段名 | 329 |
| 不同简单类型名 | 274 |
| 说明 | 本总览从全部 XSD 聚合生成；字段出现次数不等于业务重要性。 |

## 高频字段

以下字段按在 269 份 XSD 中出现的次数排序，适合优先抽象公共组件和数据库字段。

| 字段名 | 出现次数 | 所属Schema数 | 数据类型 | 出现次数范围 |
| --- | --- | --- | --- | --- |
| Document | 269 | 269 | Document / 匿名 complexType | 1..1 |
| MsgId | 217 | 217 | 匿名 complexType | 1..1 |
| MainBody | 215 | 215 | 匿名 complexType | 1..1 |
| ExtInfs | 167 | 167 | 匿名 complexType | 1..1 |
| ExtInf | 167 | 167 | 匿名 complexType | 1..1 |
| OrgnlMsgId | 54 | 54 | 匿名 complexType | 1..1 |
| DrtPtcptInf | 51 | 51 | 匿名 complexType | 1..1 |
| NoDrtPtcptInf | 51 | 51 | 匿名 complexType | 1..1 |
| CdAcctInf | 51 | 51 | 匿名 complexType | 1..1 |
| BrAcctInf | 50 | 50 | 匿名 complexType | 1..1 |
| DraftBasicInf | 44 | 44 | 匿名 complexType | 1..1 |
| BizCtrlInf | 37 | 37 | 匿名 complexType | 1..1 |
| SgntrMk | 33 | 33 | 匿名 complexType | 1..1 |
| CdInf | 32 | 32 | 匿名 complexType | 1..1 |
| AttInf | 27 | 27 | 匿名 complexType | 1..1 |
| BusiInf | 26 | 26 | 匿名 complexType | 1..1 |
| RqInf | 26 | 26 | 匿名 complexType | 1..1 |
| RrIdRel | 25 | 25 | 匿名 complexType | 1..1 |
| DiscInf | 22 | 22 | 匿名 complexType | 1..1 |
| AttInfCol | 22 | 22 | 匿名 complexType | 1..1 |
| BtNoInf | 21 | 21 | 匿名 complexType | 1..1 |
| OtherOpInf | 20 | 20 | 匿名 complexType | 1..1 |
| BnedMtmrkInf | 19 | 19 | 匿名 complexType | 1..1 |
| RgtBrInf | 16 | 16 | 匿名 complexType | 1..1 |
| ImgInf | 12 | 12 | 匿名 complexType | 1..1 |
| AnsInf | 11 | 11 | 匿名 complexType | 1..1 |
| DsctInInf | 10 | 10 | 匿名 complexType | 1..1 |
| ImgInfs | 10 | 10 | 匿名 complexType | 1..1 |
| AcctInf | 10 | 10 | 匿名 complexType | 1..1 |
| RgtInf | 10 | 10 | 匿名 complexType | 1..1 |
| Bill | 9 | 9 | 匿名 complexType | 1..1 |
| ApplyAppInf | 9 | 9 | 匿名 complexType | 1..1 |
| DwrInf | 9 | 9 | 匿名 complexType | 1..1 |
| CdInfs | 9 | 9 | 匿名 complexType | 1..1 |
| CdType | 9 | 9 | 匿名 simpleType | 1..1 |
| OrdrInf | 9 | 9 | 匿名 complexType | 1..1 |
| SettleInf | 8 | 8 | 匿名 complexType | 1..1 |
| AcptPsnInf | 8 | 8 | 匿名 complexType | 1..1 |
| DraftInf | 8 | 8 | 匿名 complexType | 1..1 |
| Acct | 8 | 8 | 匿名 complexType | 1..1 |
| Endrsr | 8 | 8 | 匿名 complexType | 1..1 |
| PayInf | 7 | 7 | 匿名 complexType | 1..1 |
| ComrclDrft | 7 | 7 | 匿名 complexType | 1..1 |
| PyeeInf | 7 | 7 | 匿名 complexType | 1..1 |
| Endrsee | 7 | 7 | 匿名 complexType | 1..1 |
| StlTp | 6 | 6 | 匿名 simpleType | 1..1 |
| Blist | 6 | 6 | 匿名 complexType | 1..1 |
| SgnUpInf | 6 | 6 | 匿名 complexType | 1..1 |
| Rqstr | 6 | 6 | 匿名 complexType | 1..1 |
| Sgnr | 6 | 6 | 匿名 complexType | 1..1 |
| CorpAttr | 6 | 6 | 匿名 complexType | 1..1 |
| RcvInf | 5 | 5 | 匿名 complexType | 1..1 |
| RqBrInf | 5 | 5 | 匿名 complexType | 1..1 |
| InvInf | 5 | 5 | 匿名 complexType | 1..1 |
| DrftList | 5 | 5 | 匿名 complexType | 1..1 |
| ImgType | 5 | 5 | 匿名 simpleType | 1..1 |
| QryInf | 5 | 5 | 匿名 complexType | 1..1 |
| StlInf | 4 | 4 | 匿名 complexType | 1..1 |
| CertNtfctnInf | 4 | 4 | 匿名 complexType | 1..1 |
| DpstAplyInf | 4 | 4 | 匿名 complexType | 1..1 |
| NtInf | 4 | 4 | 匿名 complexType | 1..1 |
| Rspnr | 4 | 4 | 匿名 complexType | 1..1 |
| Qryr | 4 | 4 | 匿名 complexType | 1..1 |
| BizQryInf | 4 | 4 | 匿名 complexType | 1..1 |
| CpBrInf | 4 | 4 | 匿名 complexType | 1..1 |
| AplPsnInf | 4 | 4 | 匿名 complexType | 1..1 |
| DraftStatusInf | 4 | 4 | 匿名 complexType | 1..1 |
| PsnInf | 4 | 4 | 匿名 complexType | 1..1 |
| AcmtAcctInfo | 4 | 4 | 匿名 complexType | 1..1 |
| DrftListInf | 4 | 4 | 匿名 complexType | 1..1 |
| QryPsnInf | 4 | 4 | 匿名 complexType | 1..1 |
| AbnRsInf | 3 | 3 | 匿名 complexType | 1..1 |
| SetMode | 3 | 3 | 匿名 simpleType | 1..1 |
| ClrTp | 3 | 3 | 匿名 simpleType | 1..1 |
| StlRlt | 3 | 3 | 匿名 simpleType | 1..1 |
| StlFailRsn | 3 | 3 | 匿名 simpleType | 1..1 |
| VtCdInf | 3 | 3 | 匿名 complexType | 1..1 |
| EntInf | 3 | 3 | 匿名 complexType | 1..1 |
| ChngTp | 3 | 3 | 匿名 simpleType | 1..1 |
| SysStsInf | 3 | 3 | 匿名 complexType | 1..1 |

## 全局简单类型与约束

同名类型在不同报文中的约束可能略有差异，因此同一类型名可能展示多组约束。实现时应以具体报文 XSD 的约束为准。

| 类型名 | 使用Schema数 | 约束 |
| --- | --- | --- |
| AbnStt | 1 | base=xs:string; 枚举=AS01 / AS02 / AS03 / AS04 |
| AccessTp | 1 | base=xs:string; 枚举=SM01 / SM02 |
| AcctGrantInf | 2 | base=xs:string; pattern=([CG0-9\\\|])*<br>base=xs:string; pattern=CG(0[0-9]\|1[0-3])(\\\|CG(0[0-9]\|1[0-3]))* |
| AcctTp | 2 | base=xs:string; 枚举=AT01 / AT02 / AT03 / AT04 / AT05 / AT06<br>base=xs:string; 枚举=AT01 / AT02 / AT03 / AT04 / AT05 / AT06 / |
| AltrnRsn | 1 | base=xs:string; 枚举=AR01 / AR02 / AR03 / AR04 / AR05 / AR06 / AR07 / AR08 / AR09 / AR10 / AR11 / AR12 / AR13 / AR14 / AR15 |
| AltrnTp | 22 | base=xs:string; 枚举=AT01 / AT02<br>base=xs:string; 枚举=AT01 / AT02 / AT03 |
| AmQuoteStatus | 1 | base=xs:string; 枚举=AQS01 / AQS02 / AQS03 / AQS04 / AQS05 / AQS06 |
| AnsTime | 1 | base=xs:string; pattern=(([0-1]\\d{0,1}\|2[0-4]):([0-5]\\d{0,1})) |
| AssetsTp | 1 | base=xs:string; 枚举=DBT01 / DBT02 |
| AttFile | 4 | base=xs:string; minLength=1; maxLength=16809216<br>base=xs:string; minLength=1; maxLength=2000000<br>base=xs:string; minLength=1; maxLength=2097152 |
| AttTypeCode | 33 | base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT06 / FT07<br>base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT06 / FT07 / FT08<br>base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT06 / FT07 / FT08 / FT09 / FT10<br>base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT06 / FT07 / FT08 / FT09 / FT10 / FT11 / FT12<br>base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT06 / FT07 / FT08 / FT09 / FT10 / FT11 / FT12 / FT13<br>base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT07<br>base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT07 / FT11 / FT12<br>base=xs:string; 枚举=FT07<br>base=xs:string; 枚举=FT11 / FT12 |
| BanEndorsementMarkCode | 35 | base=xs:string; 枚举=EM00<br>base=xs:string; 枚举=EM00 / EM01<br>base=xs:string; 枚举=PS01 |
| BillBeh | 6 | base=xs:string; 枚举=BB01 / BB02 |
| BltInfCode | 1 | base=xs:string; 枚举=BLT01 / BLT02 |
| BndOprtTpCode | 1 | base=xs:string; 枚举=BN01 / BN02 |
| BpTp | 4 | base=xs:string; 枚举=BP01 / BP02 / BP03<br>base=xs:string; 枚举=BP01 / BP02 / BP03 / BP04 |
| BrStatus | 2 | base=xs:string; 枚举=ST01 / ST02 / ST03 |
| BranchClass | 2 | base=xs:string; 枚举=101 / 201 / 202 / 203 / 204 / 205 / 206 / 207 / 208 / 301 / 302 / 303 / 304 / 305 / 306 / 307 / 308 / 309 / 310 / 311 / 401 / 402 / 403 / 404 / 405 / 406 / 407 / 408 / 409 / 410 / 411 / 412 / 413 / 501 / 502 / 503 / 504 / 505 / 506 / 507 / 508 / 509 / 510 / 511 / 601 / 602 / 603 / 604 / 605 / 701 / 702 / 703 / 704 / 705 / 706 / 707 / 708 / 709 / 801 / 802 / 803 / 804 / 805 / 806 / 807 / 808 / 809 / 312 |
| BranchType | 2 | base=xs:string; 枚举=1 / 2 / 3 / 4 / 5 / 6 / 7 / 8 |
| BusiCategory | 25 | base=xs:string; 枚举=BC01<br>base=xs:string; 枚举=BC01 / BC02 / BC03 / BC04 / BC05 / BC06 / BC07 / BC08 / BC09 / BC10 / BC11 / BC12 / BC13 / BC14 / BC15 / BC16 / BC17 / BC18 / BC19 / BC20 / BC21 / BC22 / BC23 / BC24 / BC25 / BC26 / BC27 / BC28 / BC29<br>base=xs:string; 枚举=BC02<br>base=xs:string; 枚举=BC03<br>base=xs:string; 枚举=BC04<br>base=xs:string; 枚举=BC05 / BC06<br>base=xs:string; 枚举=BC07<br>base=xs:string; 枚举=BC08 / BC09<br>base=xs:string; 枚举=BC10<br>base=xs:string; 枚举=BC11<br>base=xs:string; 枚举=BC12<br>base=xs:string; 枚举=BC13<br>base=xs:string; 枚举=BC14 / BC15<br>base=xs:string; 枚举=BC16<br>base=xs:string; 枚举=BC19<br>base=xs:string; 枚举=BC20<br>base=xs:string; 枚举=BC44<br>base=xs:string; 枚举=BC45<br>base=xs:string; 枚举=BC54<br>base=xs:string; 枚举=BS03 |
| BusiType | 37 | base=xs:string; 枚举=BT01<br>base=xs:string; 枚举=BT01 / BT02<br>base=xs:string; 枚举=BT01 / BT02 / BT03<br>base=xs:string; 枚举=BT01 / BT02 / BT03 / RBT01 / RBT02 / BT07<br>base=xs:string; 枚举=BT02<br>base=xs:string; 枚举=BT03<br>base=xs:string; 枚举=RBT01<br>base=xs:string; 枚举=RBT01 / RBT02<br>base=xs:string; 枚举=RBT02 |
| CDMedia | 17 | base=xs:string; 枚举=ME01 / ME02 |
| CdMedia | 23 | base=xs:string; 枚举=ME01 / ME02<br>base=xs:string; 枚举=ME02 |
| CdQryTp | 2 | base=xs:string; 枚举=CQT01 / CQT03 |
| CdRangeType | 39 | base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}[,][0-9]{12}\|[0] |
| CdSelectMode | 4 | base=xs:string; 枚举=CSM01 / CSM02 |
| CdSource | 18 | base=xs:string; 枚举=CS01 / CS02 / CS03 |
| CdType | 17 | base=xs:string; 枚举=AC01 / AC02 |
| CdesSgntr | 15 | base=xs:string; minLength=1; maxLength=2000 |
| CdesSignature | 3 | base=xs:string; minLength=1; maxLength=2000 |
| ChangeCode | 2 | base=xs:string; 枚举=CC00 / CC02 |
| ChangeType | 1 | base=xs:string; 枚举=CT01 / CT02 / CT03 / CT04 |
| ClearMode | 3 | base=xs:string; 枚举=CLE001 / CLE002<br>base=xs:string; 枚举=CLE001 / CLE002 / CLE003 |
| ClearSpeed | 14 | base=xs:string; 枚举=CS00<br>base=xs:string; 枚举=CS00 / CS01 |
| ClearType | 16 | base=xs:string; 枚举=CT01<br>base=xs:string; 枚举=CT01 / CT02 |
| ClrRsn | 1 | base=xs:string; 枚举=CR00 / CR01 / CR02 / CR03 / CR04 / CR05 |
| ClrTp | 11 | base=xs:string; 枚举=CT01 / CT02 |
| CmonCd | 7 | base=xs:string; minLength=1; maxLength=10; pattern=[\\-a-zA-Z0-9]{1,10} |
| CmonDtTp | 1 | base=xs:string; 枚举=CT00 / CT01 / CT02 / CT03 / CT04 |
| ConsignmentCode | 3 | base=xs:string; 枚举=CC00 / CC01 |
| CorpCategory | 1 | base=xs:string; 枚举=1100 / 1200 / 2100 / 2200 / 3100 / 3200 / 3300 / 3400 / 3500 / 4100 / 4200 / 4300 / 4400 / 4500 / 4600 / 4700 / 5100 / 5200 / 5300 / 5400 / 5800 / 6100 / 6200 / 6300 / 6400 / 6800 / 7100 / 7200 / 7300 / 8100 / 8500 / 9100 / 9200 / 9500 / 9600 / 9900 |
| CorpClass | 2 | base=xs:string; 枚举=CC00 / CC01 / CC02 |
| CorpScale | 22 | base=xs:string; minLength=1; maxLength=30<br>base=xs:string; 枚举=SC00 / SC01 / SC02 / SC03 / SC04 |
| CorpTp | 4 | base=xs:string; 枚举=CT01 / CT02 / CT03 / CT04 / CT05 / CT06 |
| CrDir | 4 | base=xs:string; 枚举=CRD01 / CRD02 |
| CrDirection | 4 | base=xs:string; 枚举=CRD01 / CRD02<br>base=xs:string; 枚举=CRD02 |
| CrdDir | 6 | base=xs:string; 枚举=CRD01 / CRD02 |
| CreParamType | 1 | base=xs:string; 枚举=CPT01 / CPT02 |
| CreditRatings | 3 | base=xs:string; minLength=1; maxLength=6; pattern=[0-9A-Za-z\\-\\+]{1,6}<br>base=xs:string; pattern=[0-9a-zA-Z\\+\\-]{1,6} |
| CreditType | 14 | base=xs:string; 枚举=201 / 202 / 203 / 204 / 205 / 206 / 207 / 208 / 301 |
| CurrencyAndAmount_SimpleType | 153 | base=xs:decimal; pattern=([-]{0,1}\\d{1,16})\|([-]{0,1}\\d{1,16}\\.\\d{1,2})<br>base=xs:decimal; pattern=(\\d{1,10})\|(\\d{1,10}\\.\\d{1,2})<br>base=xs:decimal; pattern=(\\d{1,12})\|(\\d{1,12}\\.\\d{1,2})<br>base=xs:decimal; pattern=(\\d{1,13})\|(\\d{1,13}\\.\\d{1,2})<br>base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2})<br>base=xs:decimal; pattern=(\\d{1,16})\|(\\d{1,16}\\.\\d{1,2})\|(\\-\\d{1,15})\|(\\-\\d{1,15}\\.\\d{1,2})<br>base=xs:decimal; pattern=(\\d{1,18})\|(\\d{1,18}\\.)\|(\\d{1,17}\\.\\d{0,1})\|(\\d{1,16}\\.\\d{0,2})\|(\\.\\d{1,2}) |
| CurrencyAndAmount_SimpleType2 | 1 | base=xs:decimal; pattern=([\\-]{0,1}\\d{1,16})\|(\\d{1,16}\\.\\d{1,2}) |
| CurrencyAndAmount_SimpleType_Minus | 1 | base=xs:decimal; pattern=((\\d{1,16})\|(\\-\\d{1,16})\|(\\d{1,16}\\.\\d{1,2})\|(\\-\\d{1,16}\\.\\d{1,2})) |
| CurrencyCode | 162 | base=xs:string; pattern=CNY<br>base=xs:string; 枚举=CNY |
| CurrencyOfTenThous_SimpleType | 13 | base=xs:decimal; pattern=(\\d{1,12})\|(\\d{1,12}\\.\\d{1,2}) |
| CustChgCd | 1 | base=xs:string; 枚举=CC00 / CC01 / CC02 |
| CustQryTp | 2 | base=xs:string; 枚举=CT01 / CT02 |
| DCBusiType | 17 | base=xs:string; 枚举=RE4011 |
| DCTrdType | 2 | base=xs:string; 枚举=TT01 / TT02 |
| DcClearMode | 5 | base=xs:string; 枚举=OLN01 / OLN02 |
| DcTerReason | 2 | base=xs:string; 枚举=RS01 / RS02 / RS03 / RS04 / RS05 |
| DealSta | 3 | base=xs:string; 枚举=DS01 / DS02 |
| DealStatus | 5 | base=xs:string; 枚举=DS01<br>base=xs:string; 枚举=DS01 / DS02 / DS03 / DS04 / DS05<br>base=xs:string; 枚举=DS01 / DS02 / DS03 / DS05 |
| DeductCoff | 1 | base=xs:string; pattern=(\\d{1,2})\|(\\d{1,2}.\\d{1,2}) |
| DftTypeCode | 11 | base=xs:string; 枚举=DT00 / DT01 / DT02 |
| DishonorCode | 1 | base=xs:string; 枚举=CP01 / CP02 / CP03 / CP04 / CP05 / CP06 / CP07 / CP08 / CP09 / CP10 / CP11 / CP12 / CP13 / CP14 / CP15 / CP16 / CP17 / RR02 / RR03 / RR05 / EC00 / EC01 / EC02 / EC03 |
| DistTp | 64 | base=xs:string; 枚举=DT01 / DT02 |
| DocTp | 4 | base=xs:string; 枚举=DC01 / DC02 / DC03 / DC04 |
| DpstResTp | 1 | base=xs:string; 枚举=DRT01 / DRT02 |
| DraftAttr | 1 | base=xs:string; 枚举=ME01 / ME02 |
| DraftTypeCode | 33 | base=xs:string; 枚举=AC01 / AC02<br>base=xs:string; 枚举=AC02 |
| DsctQryTp | 1 | base=xs:string; 枚举=DT01 / DT02 |
| DsctSignStatus | 5 | base=xs:string; 枚举=ST01 / ST02 / ST03 / ST04 / ST05 / ST06 / ST07<br>base=xs:string; 枚举=ST02 / ST05 |
| EcdsDishonorCode | 4 | base=xs:string; 枚举=DC00 / DC01 / DC02 / DC03 / DC04 / DC05 / DC06 / DC07 / DC08 / DC09 |
| EndorTp | 2 | base=xs:string |
| FctvTp | 1 | base=xs:string; 枚举=FT00 / FT01 |
| File | 2 | base=xs:string; minLength=1; maxLength=2000000 |
| ISODate | 183 | base=xs:date |
| ISODateTime | 269 | base=xs:dateTime |
| ISOTime | 17 | base=xs:time |
| ImgType | 3 | base=xs:string; 枚举=IM01 / IM02 / IM03 / IM04 / IM05 / IM06 / IM07 / IM08 / IM09 / IM10 / IM11 / IM12<br>base=xs:string; 枚举=IM12 |
| Industry | 22 | base=xs:string; minLength=1; maxLength=131<br>base=xs:string; 枚举=A0000 / B0000 / C0000 / D0000 / E0000 / F0000 / G0000 / H0000 / I0000 / J0000 / K0000 / L0000 / M0000 / N0000 / O0000 / P0000 / Q0000 / R0000 / S0000 / T0000 / U0000 |
| InfType | 1 | base=xs:string; 枚举=CI01 / CI02 / CI03 / CI04 |
| InfoCls | 1 | base=xs:string; 枚举=IFC01 / IFC02 / IFC03 |
| InvTp | 6 | base=xs:string; 枚举=IT01 / IT02<br>base=xs:string; 枚举=IT01 / IT02 / IT03 |
| InvTpe | 1 | base=xs:string; 枚举=IT01 / IT02 |
| LauchTpCode | 1 | base=xs:string; 枚举=LT01 / LT02 |
| MCPBusiCategory | 1 | base=xs:string; 枚举=MC01 / MC02 / MC03 |
| MCPBusiScenariosCode | 1 | base=xs:string; 枚举=MP0501 / MP0502 / MP0503 / MP0504 / MP0505 / MP0506 / MP0507 / MP0508 / MP0509 / MP0510 / MP0511 / MP0512 / MP0513 / MP0514 / MP0515 / MP0516 / MP0517 / MP0518 / MP0519 / MP0520 |
| MCPEndorTp | 2 | base=xs:string; 枚举=MT01 / MT02 |
| Max1000Text | 41 | base=xs:string; minLength=0; maxLength=1000<br>base=xs:string; minLength=1; maxLength=1000 |
| Max100NumericText | 7 | base=xs:string; minLength=0; maxLength=100; pattern=\|[0-9]{1,100}<br>base=xs:string; minLength=1; maxLength=100; pattern=[0-9]{1,100} |
| Max100Text | 2 | base=xs:string; minLength=1; maxLength=100 |
| Max10AlphaNumericText | 58 | base=xs:string; minLength=0; maxLength=10; pattern=\|[a-zA-Z0-9]{1,10}<br>base=xs:string; minLength=1; maxLength=10; pattern=[a-zA-Z0-9]{1,10} |
| Max10NumericText | 46 | base=xs:string; minLength=1; maxLength=10; pattern=[0-9]{1,10}<br>base=xs:string; minLength=1; maxLength=12; pattern=[0-9]{1,12} |
| Max10Text | 1 | base=xs:string; minLength=1; maxLength=10 |
| Max128Text | 14 | base=xs:string; minLength=1; maxLength=128 |
| Max12NumericText | 3 | base=xs:string; minLength=1; maxLength=12; pattern=[0-9]{1,12} |
| Max14NumericText | 7 | base=xs:string; maxLength=14; pattern=[0-9]{1,14}<br>base=xs:string; minLength=1; maxLength=14; pattern=[0-9]{1,14} |
| Max14Text | 1 | base=xs:string; minLength=1; maxLength=14 |
| Max150AlphaNumericText | 17 | base=xs:string; minLength=1; maxLength=150; pattern=[a-zA-Z0-9]{1,150} |
| Max150Text | 232 | base=xs:string; maxLength=150<br>base=xs:string; minLength=0; maxLength=150<br>base=xs:string; minLength=1; maxLength=150<br>base=xs:string; minLength=1; maxLength=50<br>base=xs:string; minLength=1; maxLength=500 |
| Max166Text | 2 | base=xs:string; minLength=0; maxLength=166<br>base=xs:string; minLength=1; maxLength=166 |
| Max16AlphaNumericText | 2 | base=xs:string; maxLength=16; pattern=[a-zA-Z0-9]{1,16}<br>base=xs:string; minLength=1; maxLength=16; pattern=[a-zA-Z0-9]{1,16} |
| Max18AlphaNumericSymbolText | 4 | base=xs:string; minLength=1; maxLength=18; pattern=[a-zA-Z0-9\\-]{1,18} |
| Max18NumericText | 3 | base=xs:string; minLength=1; maxLength=18; pattern=[0-9]{1,18}<br>base=xs:string; minLength=1; maxLength=18; pattern=[a-zA-Z0-9]{1,10} |
| Max1NumericText | 2 | base=xs:string; maxLength=1; minLength=1; pattern=[0-9]{1,1}<br>base=xs:string; maxLength=1; pattern=[0-9]{1,1} |
| Max2000Text | 24 | base=xs:string; maxLength=2000<br>base=xs:string; minLength=1; maxLength=2000 |
| Max200AlphaNumericSymbolText | 1 | base=xs:string; minLength=1; maxLength=200; pattern=[a-zA-Z0-9\\-,]{1,200} |
| Max200Text | 4 | base=xs:string; minLength=1; maxLength=200 |
| Max2048AlphaNumericSymbolText | 2 | base=xs:string; minLength=1; maxLength=2048; pattern=[a-zA-Z0-9\\-/+=]{1,2048} |
| Max20AlphaNumericSymbolText | 2 | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9\\-]{1,20} |
| Max20AlphaNumericText | 44 | base=xs:string; minLength=1; maxLength=20; pattern=[a-zA-Z0-9]{1,20}<br>base=xs:string; minLength=1; maxLength=20; pattern=[a-z][A-Z][0-9]{1,20} |
| Max20NumericText | 8 | base=xs:string; minLength=1; maxLength=20; pattern=[0-9]{1,20} |
| Max20Text | 11 | base=xs:string; minLength=1; maxLength=20<br>base=xs:string; minLength=1; maxLength=20; pattern=[-0-9]{1,20} |
| Max20Text1 | 6 | base=xs:string; minLength=1; maxLength=20<br>base=xs:string; minLength=1; maxLength=20; pattern=(0[0-9]{2,3}-)?([2-9][0-9]{6,7})+(-[0-9]{1,4})?<br>base=xs:string; minLength=1; maxLength=20; pattern=[-0-9]{1,20} |
| Max20Text2 | 1 | base=xs:string; minLength=1; maxLength=20; pattern=[-0-9]{1,20} |
| Max24AlphaNumericText | 8 | base=xs:string; minLength=1; maxLength=24; pattern=[a-zA-Z0-9]{1,24} |
| Max256Text | 64 | base=xs:string; maxLength=256<br>base=xs:string; minLength=0; maxLength=256<br>base=xs:string; minLength=1; maxLength=256 |
| Max25Text | 74 | base=xs:string; maxLength=25<br>base=xs:string; minLength=0; maxLength=25; pattern=\|0\|[0-9]{12},[0-9]{12}<br>base=xs:string; minLength=1; maxLength=150<br>base=xs:string; minLength=1; maxLength=25<br>base=xs:string; minLength=1; maxLength=25; pattern=[0-9]{12}\\,[0-9]{12}<br>base=xs:string; minLength=1; maxLength=25; pattern=\|0\|[0-9]{12},[0-9]{12}<br>base=xs:string; minLength=1; maxLength=25; pattern=\|0\|[0-9]{12}\\,[0-9]{12} |
| Max261Text | 1 | base=xs:string; minLength=1; maxLength=261 |
| Max2NumericText | 1 | base=xs:string; minLength=1; maxLength=2; pattern=[0-9]{1,2} |
| Max300Text | 7 | base=xs:string; minLength=1; maxLength=300 |
| Max30AlphaNumericText | 4 | base=xs:string; minLength=1; maxLength=30; pattern=[a-zA-Z0-9]{1,30} |
| Max30NumericText | 88 | base=xs:string; maxLength=30; pattern=[0-9]{1,30}<br>base=xs:string; minLength=1; maxLength=30; pattern=[0-9]{1,30}<br>base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max30Text | 2 | base=xs:string; minLength=1; maxLength=30 |
| Max32AlphaNumericNoSymbolText | 13 | base=xs:string; minLength=0; maxLength=32; pattern=[a-zA-Z0-9\\-]{0,32}<br>base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{1,32} |
| Max32AlphaNumericNoText | 13 | base=xs:string; maxLength=32; pattern=[a-zA-Z0-9]{32}<br>base=xs:string; minLength=0; maxLength=32; pattern=[a-zA-Z0-9]{0,32}<br>base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max32AlphaNumericSymbolText | 80 | base=xs:string; minLength=0; maxLength=32; pattern=\|[a-zA-Z0-9\\-]{1,32}<br>base=xs:string; minLength=1; maxLength=32; pattern=[-a-zA-Z0-9]{1,32}<br>base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9-]{1,32}<br>base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{1,32}<br>base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max32AlphaNumericText | 111 | base=xs:string; minLength=0; maxLength=32; pattern=\|[a-zA-Z0-9]{1,32}<br>base=xs:string; minLength=1; maxLength=30; pattern=[a-zA-Z0-9]{1,32}<br>base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}<br>base=xs:string; minLength=1; maxLength=32; pattern=[a-z][A-Z][0-9]{1,32} |
| Max32AlphaNumericText | 1 | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max32NumericText | 4 | base=xs:string; maxLength=32; pattern=[0-9]{1,32}<br>base=xs:string; minLength=1; maxLength=32; pattern=[0-9]{1,32} |
| Max32Text | 8 | base=xs:string; minLength=1; maxLength=32 |
| Max35AlphaNumericText | 51 | base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max35NumericText | 238 | base=xs:string; minLength=0; maxLength=35; pattern=[0-9]{1,35}<br>base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}<br>base=xs:string; minLength=1; maxLength=35; pattern=[a-zA-Z0-9]{1,35} |
| Max360Text | 2 | base=xs:string; minLength=1; maxLength=360 |
| Max3NumericText | 6 | base=xs:string; minLength=1; maxLength=3; pattern=[1-9]\\d{0,2} |
| Max3Text | 1 | base=xs:string; minLength=1; maxLength=3 |
| Max4000Text | 48 | base=xs:string; minLength=1; maxLength=4000 |
| Max4096Text | 2 | base=xs:string; minLength=1; maxLength=4096 |
| Max40AlphaNumericText | 3 | base=xs:string; minLength=1; maxLength=40; pattern=[a-zA-Z0-9\\-]{1,40}<br>base=xs:string; minLength=1; maxLength=40; pattern=[a-zA-Z0-9]{1,40} |
| Max450Text | 2 | base=xs:string; minLength=1; maxLength=450 |
| Max4AlphaNumericText | 7 | base=xs:string; minLength=1; maxLength=4; pattern=[a-zA-Z0-9]{1,4}<br>base=xs:string; 枚举=jpg / jpG / jPg / Jpg / jPG / JpG / JPg / JPG<br>base=xs:string; 枚举=jpg / jpG / jPg / Jpg / jPG / JpG / JPg / JPG / jPeG / jPeg / jPEg / jPEG / jpEg / jpEG / jpeG / jpeg / JPEg / JPEG / JPeg / JPeG / JpEg / JpEG / Jpeg / JpeG / png / pNg / pNg / pnG / Png / PnG / PNg / PNG / gif / giF / gIf / gIF / Gif / GiF / GIF / GIf / bmp / bmP / bMp / bMP / Bmp / BmP / BMp / BMP / xls / xlS / xLs / xLS / Xls / XlS / XLs / XLS / xLsx / xLsX / xLSx / xLSX / xlsx / xlsX / xlSx / xlSX / XLsx / XLsX / XLSx / XLSX / Xlsx / XlsX / XlSx / XlSX / et / eT / Et / ET / doc / doC / dOc / dOC / Doc / DoC / DOc / DOC / docx / doCx / doCX / docX / dOcx / dOcX / dOCx / dOCX / Docx / DocX / DoCx / DoCX / DOcx / DOCX / DOCx / DOCX / wps / wpS / wPs / wPS / Wps / WpS / WPs / WPS / ppt / ppT / pPt / pPT / Ppt / PpT / PPt / PPT / pps / ppS / pPs / pPS / PPs / PPS / Pps / PpS / dps / dpS / dPs / dPS / Dps / DpS / DPS / DPs / pdf / pdF / pDf / pDF / PDf / PDF / Pdf / PdF / zip / ziP / zIp / zIP / Zip / ZiP / ZIp / ZIP / rar / raR / rAr / rAR / Rar / RaR / RAr / RAR / pptx / pptX / ppTx / ppTX / pPtx / pPtX / pPTx / pPTX / Pptx / PptX / PpTx / PpTX / PPtx / PPtX / PPTx / PPTX |
| Max4NumericText | 3 | base=xs:string; minLength=1; maxLength=4; pattern=[0-9]{1,4} |
| Max4Text | 1 | base=xs:string; minLength=1; maxLength=4 |
| Max500NumericText | 1 | base=xs:string; minLength=1; maxLength=500; pattern=[0-9]{1,500} |
| Max500TText | 1 | base=xs:string; minLength=1; maxLength=500 |
| Max500Text | 215 | base=xs:string; minLength=0; maxLength=500<br>base=xs:string; minLength=1; maxLength=500 |
| Max50Text | 24 | base=xs:string; minLength=1; maxLength=50<br>base=xs:string; minLength=1; maxLength=500 |
| Max512AlphaNumericSymbolText | 8 | base=xs:string; minLength=1; maxLength=512; pattern=[a-zA-Z0-9\\-]{1,512} |
| Max512AlphaNumericText | 2 | base=xs:string; minLength=1; maxLength=512; pattern=[a-zA-Z0-9]{1,512} |
| Max5NumericText | 11 | base=xs:string; maxLength=5; pattern=[0-9]{5}<br>base=xs:string; minLength=0; maxLength=5; pattern=[0-9]{1,5}<br>base=xs:string; minLength=0; maxLength=5; pattern=\|[0-9]{1,5}<br>base=xs:string; minLength=1; maxLength=5; pattern=[0-9]{1,5} |
| Max5Text | 2 | base=xs:string; minLength=1; maxLength=5 |
| Max60Text | 136 | base=xs:string; minLength=0; maxLength=60<br>base=xs:string; minLength=1; maxLength=60 |
| Max64AlphaNumericText | 2 | base=xs:string; minLength=1; maxLength=64; pattern=[a-zA-Z0-9]{1,64} |
| Max6AlphaNumericText | 2 | base=xs:string; minLength=1; maxLength=6; pattern=[a-zA-Z0-9]{1,6} |
| Max6NumericText | 14 | base=xs:string; minLength=1; maxLength=6; pattern=[0-9]{1,6} |
| Max70Text | 1 | base=xs:string; minLength=1; maxLength=70 |
| Max75Text | 6 | base=xs:string; minLength=1; maxLength=75<br>base=xs:string; minLength=1; maxLength=75; pattern=[a-zA-Z0-9_-]+@[a-zA-Z0-9_-]+(\\.[a-zA-Z0-9_-]+) |
| Max8NumericText | 10 | base=xs:string; minLength=1; maxLength=8; pattern=[0-9]{1,8} |
| Max8Text | 1 | base=xs:string; minLength=1; maxLength=8 |
| Max90Text | 3 | base=xs:string; minLength=1; maxLength=90 |
| Max9AlphaNumericText | 21 | base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,10}<br>base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9} |
| Max9Min6NumericText | 1 | base=xs:string; minLength=6; maxLength=9; pattern=[0-9]{6,9} |
| Max9NumericText | 3 | base=xs:string; minLength=1; maxLength=9; pattern=[0-9]{1,9} |
| Max9Text | 1 | base=xs:string; minLength=1; maxLength=9 |
| MaxMin100NumericText | 1 | base=xs:string; minLength=100; maxLength=100; pattern=[0-9]{100} |
| MaxMin10NumericText | 3 | base=xs:string; minLength=10; maxLength=10; pattern=[0-9]{10} |
| MaxMin128Text | 3 | base=xs:string; minLength=128; maxLength=128 |
| MaxMin12NumericText | 63 | base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{1,12}<br>base=xs:string; minLength=12; maxLength=12; pattern=[0-9]{12} |
| MaxMin136AlphaNumericText | 4 | base=xs:string; minLength=136; maxLength=136; pattern=[a-zA-Z0-9\\-]{136} |
| MaxMin14NumericText | 1 | base=xs:string; minLength=14; maxLength=14; pattern=[0-9]{1,14} |
| MaxMin16AlphaNumericText | 45 | base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{1,16}<br>base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{16,16}<br>base=xs:string; minLength=16; maxLength=16; pattern=[a-zA-Z0-9]{16} |
| MaxMin16NumericText | 2 | base=xs:string; minLength=16; maxLength=16; pattern=[0-9]{16} |
| MaxMin17AlphaNumericText | 6 | base=xs:string; minLength=17; maxLength=17; pattern=[a-zA-Z0-9]{1,17} |
| MaxMin18AlphaNumericSymbolText | 43 | base=xs:string; minLength=18; maxLength=18; pattern=[-a-zA-Z0-9]{1,18}<br>base=xs:string; minLength=18; maxLength=18; pattern=[-a-zA-Z0-9]{18}<br>base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\\-]{1,18}<br>base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9\\-]{18}<br>base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{1,18} |
| MaxMin18AlphaNumericText | 36 | base=xs:string; minLength=18; maxLength=18; pattern=[-a-zA-Z0-9]{1,18}<br>base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{1,18}<br>base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{18,18}<br>base=xs:string; minLength=18; maxLength=18; pattern=[a-zA-Z0-9]{18} |
| MaxMin1NumericText | 7 | base=xs:string; minLength=1; maxLength=1; pattern=[0-9]{1,1} |
| MaxMin21NumericText | 2 | base=xs:string; minLength=21; maxLength=21; pattern=[0-9]{1,21} |
| MaxMin25Text | 6 | base=xs:string; minLength=25; maxLength=25 |
| MaxMin272AlphaNumericText | 6 | base=xs:string; minLength=272; maxLength=272; pattern=[a-zA-Z0-9\\-]{272} |
| MaxMin2NumericText | 1 | base=xs:string; 枚举=01 / 02 |
| MaxMin30AlphaNumericText | 1 | base=xs:string; minLength=30; maxLength=30; pattern=[a-zA-Z0-9]{1,9} |
| MaxMin30NumericText | 66 | base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{1,30}<br>base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30,30}<br>base=xs:string; minLength=30; maxLength=30; pattern=[0-9]{30} |
| MaxMin32AlphaNumericText | 52 | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{32}<br>base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9\\-]{32}<br>base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{1,32}<br>base=xs:string; minLength=32; maxLength=32; pattern=[a-zA-Z0-9]{32} |
| MaxMin3NumericText | 2 | base=xs:string; minLength=3; maxLength=3; pattern=[0-9]{1,3} |
| MaxMin3YONGroup | 1 | base=xs:string; pattern=[0,1]{3} |
| MaxMin4AlphaNumericText | 12 | base=xs:string; minLength=0; maxLength=4; pattern=[a-zA-Z0-9]{0,4}<br>base=xs:string; minLength=4; maxLength=4; pattern=[a-zA-Z0-9]{1,4}<br>base=xs:string; minLength=4; maxLength=4; pattern=[a-zA-Z0-9]{4,4} |
| MaxMin4NumericText | 4 | base=xs:string; minLength=4; maxLength=4; pattern=[0-9]{1,4} |
| MaxMin4Text | 1 | base=xs:string; minLength=4; maxLength=4 |
| MaxMin6AlphaNumericText | 40 | base=xs:string; minLength=0; maxLength=6; pattern=[a-zA-Z0-9]{0,6}<br>base=xs:string; minLength=6; maxLength=6; pattern=YS[0-9]{1,6}<br>base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9\\-]{6}<br>base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{1,6}<br>base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6,6}<br>base=xs:string; minLength=6; maxLength=6; pattern=[a-zA-Z0-9]{6} |
| MaxMin6NumericText | 106 | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{1,6}<br>base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6,6}<br>base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6} |
| MaxMin8NumericText | 8 | base=xs:string; minLength=8; maxLength=8; pattern=[0-9]{1,8} |
| MaxMin9AlphaNumericText | 65 | base=xs:string; minLength=0; maxLength=9; pattern=[a-zA-Z0-9]{0,9}<br>base=xs:string; minLength=1; maxLength=9; pattern=[a-zA-Z0-9]{1,9}<br>base=xs:string; minLength=9; maxLength=9; pattern=YS[0-9]{1,9}<br>base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9\\-]{9}<br>base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{1,9}<br>base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{9,9}<br>base=xs:string; minLength=9; maxLength=9; pattern=[a-zA-Z0-9]{9} |
| MaxMin9NumericNoText | 13 | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{0,9}<br>base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9} |
| MaxMin9NumericText | 193 | base=xs:string; minLength=0; maxLength=9; pattern=\|[0-9]{1,9}<br>base=xs:string; minLength=1; maxLength=9; pattern=[0-9]{1,9}<br>base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,12}<br>base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{1,9}<br>base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9,9}<br>base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9} |
| MemSysStatus | 4 | base=xs:string; 枚举=FA00 / FA01 |
| MemberType | 2 | base=xs:string; 枚举=MT01 / MT02 / MT03<br>base=xs:string; 枚举=MT01 / MT02 / MT03 / MT04 / MT05 / MT06 |
| ModType | 2 | base=xs:string; 枚举=CC00 / CC01 / CC02 |
| MovAccountTyp | 1 | base=xs:string; 枚举=T10001 / T10002 / T10003 / T10005 / T10006 / T10008 / T80000 / T90000 / RE1011 / RE1021 / RE1022 / RE1023 / RE1024 / RE1031 / RE1032 / RE2011 / RE2021 / RE3011 / RE3021 / RE3022 / RE3023 / RE3024 / RE4011 / RE6011 / RE7011 / RE4021 / RE4022 / RE4032 / RE4041 / RE4051 / RE4061 / RE4071 |
| NtTp | 1 | base=xs:string; 枚举=NT01 / NT02 / NT03 / NT04 / NT05 / NT06 / NT07 / NT08 / NT09 / NT10 / NT11 / NT12 |
| OcQuoteStatus | 1 | base=xs:string; 枚举=OS00 / OS01 / OS02 / OS03 / OS04 |
| OperTp | 6 | base=xs:string; 枚举=OT01 / OT02 / OT03<br>base=xs:string; 枚举=OT01 / OT02 / OT03 / OT04 |
| OprTp | 1 | base=xs:string; 枚举=OT01 / OT02 |
| OptType | 1 | base=xs:string; 枚举=OPT01 / OPT02 / OPT03 |
| OrdrNtfyMaCode | 2 | base=xs:string; 枚举=ONT01 / ONT02 / ONT03 |
| OrdrNtfyTpCode | 1 | base=xs:string; 枚举=DNT01 / DNT02 / DNT03 / DNT04 |
| OrdrSource | 2 | base=xs:string; 枚举=RS01 / RS02 / RS03 / RS04 |
| OrdrStsCode | 1 | base=xs:string; 枚举=OS00 / OS01 / OS02 |
| OrdrType | 2 | base=xs:string; 枚举=ODT01 / ODT02 / ODT03 / ODT04 |
| PayRcvFlag | 2 | base=xs:string; 枚举=PR00 / PR01 |
| PercentRate | 17 | base=xs:string; pattern=([-]{0,1}\\d{1,7})\|([-]{0,1}\\d{1,7}\\.\\d{1,6})<br>base=xs:string; pattern=([-]{0,1}\\d{1,7}\\.\\d{1,6})<br>base=xs:string; pattern=([\\-]{0,1}\\d{1,5})\|([\\-]{0,1}\\d{1,5}\\.\\d{1,6})<br>base=xs:string; pattern=([\\-]{0,1}\\d{1,7}\\.\\d{1,6}) |
| PercentageRate | 55 | base=xs:decimal; maxExclusive=1; minExclusive=0; pattern=(\\d{1,1}\\.\\d{1,6})<br>base=xs:decimal; pattern=(\\d{1})\|(\\d{1}\\.\\d{0,6})\|(\\.\\d{1,6})<br>base=xs:string<br>base=xs:string; pattern=(0\\.\\d{1,6})\|[0,1]{1}\|1\\.[0]{1,6}<br>base=xs:string; pattern=(\\d{1,1})\|(\\d{1,1}\\.\\d{1,6})<br>base=xs:string; pattern=(\\d{1,1}\\.\\d{1,6}) |
| PowerModel | 1 | base=xs:string; 枚举=PM00 / PM01 |
| PrdStt | 2 | base=xs:string; 枚举=PS01<br>base=xs:string; 枚举=PS01 / PS02 |
| Province | 21 | base=xs:string; minLength=1; maxLength=102<br>base=xs:string; minLength=2; maxLength=2; pattern=[0-9]{1,2}<br>base=xs:string; 枚举=11 / 12 / 31 / 50 / 13 / 14 / 21 / 22 / 23 / 32 / 33 / 34 / 35 / 36 / 37 / 41 / 42 / 43 / 44 / 45 / 46 / 51 / 52 / 53 / 61 / 62 / 63 / 15 / 54 / 64 / 65 / 81 / 82 / 71 |
| ProxyPropositionCode | 3 | base=xs:string; 枚举=PP00 / PP01 |
| ProxySignatureCode | 49 | base=xs:string; 枚举=PS00 / PS01<br>base=xs:string; 枚举=PS01 / PS00 |
| PtcptSgntr | 40 | base=xs:string; minLength=1; maxLength=2000 |
| PymnIdStsCode | 2 | base=xs:string; 枚举=PIS00 / PIS01 / PIS02 |
| PymnMthdCode | 3 | base=xs:string; 枚举=PM01 / PM02 / PM03<br>base=xs:string; 枚举=PM01 / PM02 / PM03 / PM04 |
| PymntOprTpCode | 1 | base=xs:string; 枚举=POT01 / POT02 / POT03 / POT04 / POT05 / POT06 |
| QryTp | 1 | base=xs:string; 枚举=QT01 / QT02 |
| QuoteOp | 21 | base=xs:string; 枚举=0 / 1 |
| RecCmd | 2 | base=xs:string; 枚举=0 / 1<br>base=xs:string; 枚举=0 / 1 / 2 |
| RecCode | 1 | base=xs:string; 枚举=0 / 1 |
| RecourseReasonCode | 3 | base=xs:string; 枚举=RC00 / RC01 |
| RecourseTypeCode | 3 | base=xs:string; 枚举=RT00 / RT01 |
| RefCmd | 1 | base=xs:string; 枚举=0 / 1 |
| RegItem | 2 | base=xs:string; 枚举=LMTREC |
| RelStatus | 1 | base=xs:string; 枚举=DRS01 / DRS02 |
| RelTp | 36 | base=xs:string; 枚举=RT01 |
| RepurchasedMarkCode | 1 | base=xs:string; 枚举=BT01 / BT02 |
| ReqMsgTypeCode | 2 | base=xs:string; 枚举=shcpe.301.001 / shcpe.302.001 |
| RoleCode | 2 | base=xs:string; 枚举=RC00 / RC01 / RC02 / RC03 / RC04 / RC05 |
| SelType | 3 | base=xs:string; 枚举=CSM01 / CSM02 |
| SendRange | 8 | base=xs:string; 枚举=0 / 1 |
| SetDistTp | 6 | base=xs:string; 枚举=DT01 / DT02 |
| SetMode | 11 | base=xs:string; 枚举=ST01 / ST02 |
| SetSpeed | 11 | base=xs:string; 枚举=CS00 / CS01 |
| SettleConfirm | 1 | base=xs:string; 枚举= / 1 / 2 |
| SettleMentType | 1 | base=xs:string; 枚举=1 / 2 / 3 |
| SettleType | 30 | base=xs:string; 枚举=ST01<br>base=xs:string; 枚举=ST01 / ST02<br>base=xs:string; 枚举=ST02 |
| SettlementMarkCode | 7 | base=xs:string; 枚举=CR01 / CR02 |
| SignType | 1 | base=xs:string; 枚举=SGT0 / SGT1 |
| SignUpMarkCode | 17 | base=xs:string; 枚举=SU00 / SU01<br>base=xs:string; 枚举=SU00 / SU01 / SU02<br>base=xs:string; 枚举=SU01 |
| Signature | 196 | base=xs:string; minLength=1; maxLength=10000<br>base=xs:string; minLength=1; maxLength=2000 |
| SspcsMkCode | 1 | base=xs:string; 枚举=SM00 / SM01 |
| Status | 5 | base=xs:string; 枚举=ST01 / ST02 |
| StlRequestType | 1 | base=xs:string; 枚举=RE1011 / RE1021 / RE1022 / RE1031 / RE1032 / RE2011 / RE2021 / T10008 / RE1023 / RE1024 / RE3011 / RE3021 / RE3022 / RE3023 / RE3024 / RE5011 / RE4011 / RE6011 / RE7011 / RE4021 / RE4022 |
| StlResult | 3 | base=xs:string; 枚举=R20 / R21 / R23 |
| StpRlvType | 3 | base=xs:string; 枚举=ST01 / ST02 |
| SubCustChgCd | 1 | base=xs:string; 枚举=SC01 / SC02 / SC03 / SC04 / SC05 / SC06 |
| SubDeal | 8 | base=xs:string; 枚举=0 / 1 |
| SysSts | 2 | base=xs:string; 枚举=SS00 / SS01 |
| TaxpayerTp | 2 | base=xs:string; 枚举=TP01 / TP02 |
| TdDirection | 2 | base=xs:string; 枚举=TDD01 / TDD02 |
| TenorCode | 10 | base=xs:string; 枚举=TM000 / TM001 / TM007 / TM014 / TM030 / TM090 / TM180 / TM270 / TM360<br>base=xs:string; 枚举=TM000 / TM030 / TM090 / TM180 / TM270 / TM360<br>base=xs:string; 枚举=TM001 / TM007 / TM014 / TM030 / TM090 / TM180 / TM270 / TM360 |
| TraInfTp | 5 | base=xs:string; 枚举=TIT01 / TIT02 |
| TraMod | 5 | base=xs:string; 枚举=TM01 / TM02 / TM03<br>base=xs:string; 枚举=TM01 / TM02 / TM03 / TM04 |
| TradeType | 3 | base=xs:string; 枚举=TT01 / TT02 / TT03 / TT04<br>base=xs:string; 枚举=TT02<br>base=xs:string; 枚举=TT02 / TT03 |
| TrdDir | 11 | base=xs:string; 枚举=TDD01 / TDD02 |
| TrdScope | 2 | base=xs:string; 枚举=TS01 / TS02 / TS03 |
| TrdType | 4 | base=xs:string; 枚举=TT01 / TT02 / TT03 / TT04 |
| TrgtCode | 7 | base=xs:string; 枚举=TG01 / TG02 / TG03 / TG04<br>base=xs:string; 枚举=TG01 / TG02 / TG04<br>base=xs:string; 枚举=TG01 / TG04 |
| TypMrkCode | 15 | base=xs:int; 枚举=0 / 1<br>base=xs:string; 枚举=0 / 1 |
| UpldMode | 1 | base=xs:string; 枚举=UM01 / UM02 |
| UserRole | 1 | base=xs:string; 枚举=UR01 / UR02 |
| UserStatus | 2 | base=xs:string; 枚举=US01 / US02 / US03 / US04 |
| UserType | 1 | base=xs:string; 枚举=UT01 / UT02 / UT03 / UT04 |
| Value1Tp | 1 | base=xs:string; 枚举=GR001 / OT004 / OT005 / OT006 / OT007 / OT008 |
| WthdTp | 3 | base=xs:string; 枚举=WT01 / WT02<br>base=xs:string; 枚举=WT01 / WT02 / WT03 |
| YON | 52 | base=xs:int; 枚举=0 / 1<br>base=xs:string; minLength=1; maxLength=1; pattern=[0-9]{1,1}<br>base=xs:string; 枚举=0 / 1<br>base=xs:string; 枚举=1 / 0 |
| rqTp | 1 | base=xs:string; 枚举=RT01 |

## Document 一级成员

| 报文编号 | Document 一级成员 |
| --- | --- |
| ABN.001.001 | MainBody, PtcptSgntr |
| ABN.002.001 | MainBody, CdesSgntr |
| ABN.003.001 | MainBody, CdesSgntr |
| CAS.001.002 | MainBody, CdesSgntr |
| CAS.002.002 | MainBody, CdesSgntr |
| CAS.003.002 | MainBody, PtcptSgntr |
| CAS.004.002 | MainBody, CdesSgntr |
| CAS.005.002 | MainBody, PtcptSgntr |
| CAS.006.002 | MainBody, CdesSgntr |
| CAS.007.002 | MainBody, PtcptSgntr |
| CAS.008.002 | MainBody, CdesSgntr |
| CAS.009.002 | MainBody, PtcptSgntr |
| CAS.010.002 | MainBody, CdesSgntr |
| CAS.011.002 | MainBody, PtcptSgntr |
| CAS.012.002 | MainBody, CdesSgntr |
| CAS.014.001 | MainBody, CdesSgntr |
| CAS.015.001 | MainBody, CdesSgntr |
| CAS.016.001 | MainBody, CdesSgntr |
| CBS.001.001 | MainBody, PtcptSgntr |
| CBS.002.001 | MainBody, CdesSgntr |
| CBS.003.001 | MainBody, CdesSgntr |
| CBS.004.001 | MainBody, CdesSgntr |
| CBS.005.001 | MainBody, PtcptSgntr |
| CBS.006.001 | MainBody, PtcptSgntr |
| CBS.007.001 | MainBody, PtcptSgntr |
| CBS.008.001 | MainBody, CdesSgntr |
| CBS.009.001 | MainBody, CdesSgntr |
| CBS.010.001 | 未识别 |
| CBS.011.001 | 未识别 |
| CBS.012.001 | MainBody, CdesSgntr |
| CBS.013.001 | MainBody, CdesSgntr |
| CBS.014.001 | MainBody, CdesSgntr |
| CBS.015.001 | MainBody, CdesSgntr |
| CBS.016.001 | MainBody, PtcptSgntr |
| CBS.017.001 | MainBody, CdesSgntr |
| CBS.018.001 | MainBody, PtcptSgntr |
| CBS.019.001 | MainBody, CdesSgntr |
| CBS.020.001 | MainBody, CdesSgntr |
| CBS.021.001 | MainBody, CdesSgntr |
| CBS.022.001 | MainBody, CdesSgntr |
| CBS.023.001 | MainBody, CdesSgntr |
| CBS.024.001 | MainBody, PtcptSgntr |
| CBS.025.001 | MainBody, PtcptSgntr |
| CBS.026.001 | MainBody, CdesSgntr |
| CBS.027.001 | MainBody, PtcptSgntr |
| CBS.028.001 | MainBody, CdesSgntr |
| CBS.029.001 | MainBody, PtcptSgntr |
| CBS.030.001 | MainBody, CdesSgntr |
| CCM.001.002 | MainBody, CdesSgntr |
| CCM.002.002 | MainBody, CdesSgntr |
| CCM.003.002 | MainBody, CdesSgntr |
| CCM.004.002 | MainBody, CdesSgntr |
| CCM.005.002 | MainBody, PtcptSgntr |
| CCM.006.002 | MainBody |
| CCM.007.002 | MainBody |
| CCM.008.002 | MainBody |
| CCM.009.002 | MainBody, PtcptSgntr |
| CCM.010.002 | MainBody, PtcptSgntr |
| CCM.011.002 | MainBody |
| CCM.012.002 | MainBody |
| CCM.013.002 | MainBody, PtcptSgntr |
| CCM.014.002 | MainBody |
| CES.001.002 | 未识别 |
| CES.002.002 | 未识别 |
| CES.003.002 | 未识别 |
| CES.004.002 | 未识别 |
| CES.005.002 | 未识别 |
| CES.006.002 | 未识别 |
| CES.007.002 | 未识别 |
| CES.008.002 | 未识别 |
| CES.009.002 | 未识别 |
| CES.010.002 | 未识别 |
| CES.011.002 | 未识别 |
| CES.012.002 | 未识别 |
| CES.013.002 | 未识别 |
| CES.014.002 | 未识别 |
| CES.015.002 | 未识别 |
| CES.016.002 | 未识别 |
| CES.017.002 | 未识别 |
| CES.018.002 | 未识别 |
| CES.019.002 | 未识别 |
| CES.020.002 | MainBody, PtcptSgntr |
| CES.021.002 | MainBody, CdesSgntr |
| CES.022.002 | MainBody, PtcptSgntr |
| CES.023.002 | MainBody, CdesSgntr |
| CES.024.002 | MainBody, CdesSgntr |
| CES.025.002 | MainBody, PtcptSgntr |
| CES.026.002 | MainBody, CdesSgntr |
| CES.027.002 | MainBody, CdesSgntr |
| CES.028.002 | 未识别 |
| CES.029.002 | 未识别 |
| CES.030.002 | 未识别 |
| CES.031.002 | 未识别 |
| CES.032.002 | 未识别 |
| CES.033.002 | 未识别 |
| CES.034.002 | 未识别 |
| CES.035.002 | 未识别 |
| CES.036.002 | 未识别 |
| CES.037.002 | 未识别 |
| CES.038.002 | 未识别 |
| CHS.001.002 | MainBody, CdesSgntr |
| CHS.002.002 | MainBody, CdesSgntr |
| CHS.003.002 | MainBody, PtcptSgntr |
| CHS.004.002 | MainBody, CdesSgntr |
| CIM.001.002 | MainBody |
| CIM.002.002 | MainBody, PtcptSgntr |
| CIM.003.002 | MainBody, CdesSgntr |
| CIM.004.002 | MainBody, PtcptSgntr |
| CIM.006.002 | MainBody, PtcptSgntr |
| CIM.008.002 | MainBody |
| CIM.009.002 | MainBody |
| CIM.012.002 | MainBody, PtcptSgntr |
| CIM.014.002 | MainBody |
| CIM.015.002 | MainBody |
| CIM.017.002 | MainBody, PtcptSgntr |
| CIM.018.001 | MainBody, CdesSgntr |
| CIM.019.001 | MainBody, CdesSgntr |
| CIM.023.001 | MainBody, PtcptSgntr |
| CIM.024.001 | MainBody, PtcptSgntr |
| CIM.025.001 | MainBody, CdesSgntr |
| CIM.027.001 | MainBody, PtcptSgntr |
| CIM.031.001 | MainBody, PtcptSgntr |
| CIM.032.001 | MainBody, PtcptSgntr |
| CIM.033.001 | MainBody, CdesSgntr |
| CIM.034.001 | MainBody, PtcptSgntr |
| CIM.035.001 | MainBody, CdesSgntr |
| CPP.001.002 | MainBody, PtcptSgntr |
| CPP.002.002 | MainBody, PtcptSgntr |
| CPP.006.002 | MainBody, PtcptSgntr |
| CPP.007.002 | MainBody, CdesSgntr |
| CPP.010.002 | 未识别 |
| CPP.011.002 | 未识别 |
| CPP.012.002 | 未识别 |
| CPP.014.002 | 未识别 |
| CPP.015.002 | 未识别 |
| CPP.016.002 | 未识别 |
| CPP.017.002 | 未识别 |
| CPP.018.002 | 未识别 |
| CPP.019.002 | 未识别 |
| CPP.020.002 | 未识别 |
| CPP.021.002 | 未识别 |
| CPP.022.002 | MainBody, CdesSgntr |
| CPP.023.001 | MainBody |
| CPP.024.001 | MainBody, PtcptSgntr |
| CPP.025.001 | MainBody, PtcptSgntr |
| CPP.026.001 | MainBody, PtcptSgntr |
| CPP.027.001 | MainBody, PtcptSgntr |
| CPP.028.001 | MainBody, PtcptSgntr |
| CPP.029.001 | MainBody, CdesSgntr |
| CPP.030.001 | 未识别 |
| CPP.031.001 | 未识别 |
| CPP.032.001 | 未识别 |
| CPP.033.001 | 未识别 |
| CPP.034.001 | MainBody |
| CPR.010.002 | MainBody, PtcptSgntr |
| CPR.011.002 | MainBody, PtcptSgntr |
| CPR.015.002 | MainBody, PtcptSgntr |
| CPR.016.002 | MainBody, PtcptSgntr |
| CPR.018.001 | MainBody, PtcptSgntr |
| CPR.019.001 | MainBody, CdesSgntr |
| CPR.020.001 | MainBody, PtcptSgntr |
| CPR.020.002 | MainBody, PtcptSgntr |
| CPR.021.001 | MainBody, CdesSgntr |
| CPR.021.002 | MainBody, CdesSgntr |
| DFB.001.001 | MainBody, CdesSgntr |
| DFB.002.001 | MainBody, PtcptSgntr |
| MCP.001.001 | MainBody, PtcptSgntr |
| MCP.002.001 | MainBody, PtcptSgntr |
| MCP.003.001 | MainBody, CdesSgntr |
| MCP.004.001 | MainBody, PtcptSgntr |
| MCP.005.001 | MainBody, CdesSgntr |
| MEM.001.002 | MainBody, CdesSgntr |
| MEM.002.002 | MainBody, CdesSgntr |
| MEM.003.002 | MainBody, CdesSgntr |
| MEM.004.002 | MainBody, CdesSgntr |
| MEM.005.002 | MainBody, CdesSgntr |
| MEM.006.001 | MainBody, PtcptSgntr |
| MEM.007.001 | MainBody, PtcptSgntr |
| MEM.008.001 | MainBody, PtcptSgntr |
| MEM.009.001 | MainBody, CdesSgntr |
| MEM.011.001 | MainBody, PtcptSgntr |
| MEM.012.001 | MainBody, CdesSgntr |
| MEM.013.001 | MainBody, PtcptSgntr |
| NCP.001.002 | MainBody, PtcptSgntr |
| NCP.002.002 | MainBody, PtcptSgntr |
| NCP.003.002 | MainBody, PtcptSgntr |
| NCP.004.002 | MainBody, PtcptSgntr |
| NCP.005.002 | MainBody, PtcptSgntr |
| NCP.006.002 | MainBody, PtcptSgntr |
| NCP.007.002 | MainBody, PtcptSgntr |
| NCP.008.002 | MainBody, PtcptSgntr |
| NCP.009.002 | MainBody, CdesSgntr |
| NCP.010.002 | MainBody, PtcptSgntr |
| NCP.011.002 | MainBody, PtcptSgntr |
| NCP.012.002 | MainBody, CdesSgntr |
| NCP.013.002 | MainBody, PtcptSgntr |
| NCP.014.002 | MainBody, CdesSgntr |
| NCP.015.002 | MainBody, PtcptSgntr |
| NCP.016.002 | MainBody, PtcptSgntr |
| NCP.017.002 | MainBody, CdesSgntr |
| NCS.001.001 | MainBody, PtcptSgntr |
| NCS.002.001 | MainBody, CdesSgntr |
| NES.001.001 | MainBody, PtcptSgntr |
| NES.002.001 | MainBody, PtcptSgntr |
| NES.003.001 | MainBody, PtcptSgntr |
| NES.004.001 | MainBody, PtcptSgntr |
| NES.005.001 | MainBody, PtcptSgntr |
| NES.006.001 | MainBody, PtcptSgntr |
| NES.007.001 | MainBody, PtcptSgntr |
| NES.008.001 | MainBody, PtcptSgntr |
| NES.009.001 | MainBody, PtcptSgntr |
| NES.010.001 | MainBody, PtcptSgntr |
| NES.011.001 | MainBody, PtcptSgntr |
| NES.012.001 | MainBody, PtcptSgntr |
| NES.013.001 | MainBody, PtcptSgntr |
| NES.014.001 | MainBody, PtcptSgntr |
| NES.015.001 | MainBody, PtcptSgntr |
| NES.016.001 | MainBody, PtcptSgntr |
| PAM.001.001 | MainBody, PtcptSgntr |
| PAM.002.001 | MainBody, PtcptSgntr |
| PAM.003.001 | MainBody, PtcptSgntr |
| PAM.004.001 | MainBody, CdesSgntr |
| PAY.001.001 | MainBody, PtcptSgntr |
| PAY.002.001 | MainBody, PtcptSgntr |
| PAY.003.001 | MainBody, CdesSgntr |
| PAY.004.001 | MainBody, CdesSgntr |
| PAY.005.001 | MainBody, PtcptSgntr |
| PAY.006.001 | MainBody, CdesSgntr |
| PAY.007.001 | MainBody, PtcptSgntr |
| PAY.008.001 | MainBody, CdesSgntr |
| PAY.009.001 | MainBody, PtcptSgntr |
| PAY.010.001 | MainBody, PtcptSgntr |
| PAY.011.001 | MainBody, PtcptSgntr |
| PAY.012.001 | MainBody, CdesSgntr |
| PAY.013.001 | MainBody, PtcptSgntr |
| PAY.014.001 | MainBody, PtcptSgntr |
| PAY.015.001 | MainBody, CdesSgntr |
| PAY.016.001 | MainBody, PtcptSgntr |
| PAY.017.001 | MainBody, PtcptSgntr |
| PAY.018.001 | MainBody, CdesSgntr |
| PKM.001.001 | MainBody, PtcptSgntr |
| PKM.002.001 | MainBody, CdesSgntr |
| PKM.003.001 | MainBody, PtcptSgntr |
| PKM.004.001 | MainBody, CdesSgntr |
| SDN.001.002 | MainBody, CdesSgntr |
| SDN.002.002 | MainBody, PtcptSgntr |
| SDN.003.002 | MainBody, PtcptSgntr |
| SDN.004.002 | MainBody, CdesSgntr |
| SDN.005.002 | MainBody, CdesSgntr |
| SDN.006.002 | MainBody, PtcptSgntr |
| shcpe.355.001 | CommercialDraft355 |
| shcpe.371.001 | CommercialDraft371 |
