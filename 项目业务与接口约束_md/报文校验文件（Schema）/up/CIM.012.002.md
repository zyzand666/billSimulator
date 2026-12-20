# CIM.012.002

| 源文件 | D:/ai-product/billDraftSimulator/项目业务与接口约束/报文校验文件（Schema）/up/CIM.012.002.xsd |
| --- | --- |
| 方向 | 上行 |
| 全局元素数 | 13 |
| 全局简单类型数 | 18 |
| 全局复杂类型数 | 0 |
| 构造成员引用数 | 46 |

## 根结构

- `Document` | min=1 | max=1
  - `MainBody` | min=1 | max=1 | ref=`MainBody`
  - `MainBody` | min=1 | max=1
    - `MsgId` | min=1 | max=1 | ref=`MsgId`
    - `MsgId` | min=1 | max=1
      - `Id` | min=1 | max=1 | type=`Max35NumericText`；约束：base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35}
      - `CreDtTm` | min=1 | max=1 | type=`ISODateTime`；约束：base=xs:dateTime
    - `AplPsnInf` | min=1 | max=1 | ref=`AplPsnInf`
    - `AplPsnInf` | min=1 | max=1
      - `AppBrId` | min=1 | max=1 | type=`MaxMin6NumericText`；约束：base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6}
      - `DrtPtcptInf` | min=0 | max=1 | ref=`DrtPtcptInf`
      - `DrtPtcptInf` | min=1 | max=1
        - `PtcptId` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
      - `NoDrtPtcptInf` | min=0 | max=1 | ref=`NoDrtPtcptInf`
      - `NoDrtPtcptInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max60Text`；约束：base=xs:string; minLength=1; maxLength=60
        - `SocCode` | min=0 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
        - `DistTp` | min=1 | max=1 | type=`DistTp`；约束：base=xs:string; 枚举=DT01 / DT02
        - `CdAcctInf` | min=0 | max=1 | ref=`CdAcctInf`
        - `CdAcctInf` | min=1 | max=1
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericSymbolText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\-]{1,32}
        - `BrAcctInf` | min=0 | max=1 | ref=`BrAcctInf`
        - `BrAcctInf` | min=1 | max=1
          - `AcctName` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
          - `Acct` | min=1 | max=1 | type=`Max32AlphaNumericText`；约束：base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32}
          - `OpenBrId` | min=1 | max=1 | type=`MaxMin9NumericText`；约束：base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9}
    - `SgntrMk` | min=0 | max=1 | ref=`SgntrMk`
    - `SgntrMk` | min=1 | max=1
      - `PrxySgntr` | min=1 | max=1 | type=`ProxySignatureCode`；约束：base=xs:string; 枚举=PS00 / PS01
      - `PtcptSgntr` | min=0 | max=1 | type=`Max4000Text`；约束：base=xs:string; minLength=1; maxLength=4000
    - `UpLoadInf` | min=1 | max=1 | ref=`UpLoadInf`
    - `UpLoadInf` | min=1 | max=1
      - `Dt` | min=1 | max=1 | type=`ISODate`；约束：base=xs:date
    - `AttInf` | min=1 | max=1 | ref=`AttInf`
    - `AttInf` | min=1 | max=1
      - `FileName` | min=1 | max=1 | type=`Max256Text`；约束：base=xs:string; minLength=1; maxLength=256
      - `AttTyp` | min=0 | max=1 | type=`AttTypeCode`；约束：base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT06 / FT07 / FT08 / FT09 / FT10 / FT11 / FT12 / FT13
      - `FileSuffix` | min=1 | max=1 | type=`Max4AlphaNumericText`；约束：base=xs:string; 枚举=jpg / jpG / jPg / Jpg / jPG / JpG / JPg / JPG / jPeG / jPeg / jPEg / jPEG / jpEg / jpEG / jpeG / jpeg / JPEg / JPEG / JPeg / JPeG / JpEg / JpEG / Jpeg / JpeG / png / pNg / pNg / pnG / Png / PnG / PNg / PNG / gif / giF / gIf / gIF / Gif / GiF / GIF / GIf / bmp / bmP / bMp / bMP / Bmp / BmP / BMp / BMP / xls / xlS / xLs / xLS / Xls / XlS / XLs / XLS / xLsx / xLsX / xLSx / xLSX / xlsx / xlsX / xlSx / xlSX / XLsx / XLsX / XLSx / XLSX / Xlsx / XlsX / XlSx / XlSX / et / eT / Et / ET / doc / doC / dOc / dOC / Doc / DoC / DOc / DOC / docx / doCx / doCX / docX / dOcx / dOcX / dOCx / dOCX / Docx / DocX / DoCx / DoCX / DOcx / DOCX / DOCx / DOCX / wps / wpS / wPs / wPS / Wps / WpS / WPs / WPS / ppt / ppT / pPt / pPT / Ppt / PpT / PPt / PPT / pps / ppS / pPs / pPS / PPs / PPS / Pps / PpS / dps / dpS / dPs / dPS / Dps / DpS / DPS / DPs / pdf / pdF / pDf / pDF / PDf / PDF / Pdf / PdF / zip / ziP / zIp / zIP / Zip / ZiP / ZIp / ZIP / rar / raR / rAr / rAR / Rar / RaR / RAr / RAR / pptx / pptX / ppTx / ppTX / pPtx / pPtX / pPTx / pPTX / Pptx / PptX / PpTx / PpTX / PPtx / PPtX / PPTx / PPTX
      - `AttFile` | min=1 | max=1 | type=`AttFile`；约束：base=xs:string; minLength=1; maxLength=16809216
    - `ExtInfs` | min=0 | max=1 | ref=`ExtInfs`
    - `ExtInfs` | min=1 | max=1
      - `ExtInf` | min=0 | max=unbounded | ref=`ExtInf`
      - `ExtInf` | min=1 | max=1
        - `Name` | min=1 | max=1 | type=`Max150Text`；约束：base=xs:string; minLength=1; maxLength=150
        - `Value` | min=1 | max=1
  - `PtcptSgntr` | min=1 | max=1 | type=`Signature`；约束：base=xs:string; minLength=1; maxLength=2000

## 全局类型与约束

| 类型名 | 类型 | 约束或说明 |
| --- | --- | --- |
| AttFile | simpleType | base=xs:string; minLength=1; maxLength=16809216 |
| AttTypeCode | simpleType | base=xs:string; 枚举=FT01 / FT02 / FT03 / FT04 / FT05 / FT06 / FT07 / FT08 / FT09 / FT10 / FT11 / FT12 / FT13 |
| DistTp | simpleType | base=xs:string; 枚举=DT01 / DT02 |
| ISODate | simpleType | base=xs:date |
| ISODateTime | simpleType | base=xs:dateTime |
| Max150Text | simpleType | base=xs:string; minLength=1; maxLength=150 |
| Max256Text | simpleType | base=xs:string; minLength=1; maxLength=256 |
| Max32AlphaNumericSymbolText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9\\-]{1,32} |
| Max32AlphaNumericText | simpleType | base=xs:string; minLength=1; maxLength=32; pattern=[a-zA-Z0-9]{1,32} |
| Max35NumericText | simpleType | base=xs:string; minLength=1; maxLength=35; pattern=[0-9]{1,35} |
| Max4000Text | simpleType | base=xs:string; minLength=1; maxLength=4000 |
| Max4AlphaNumericText | simpleType | base=xs:string; 枚举=jpg / jpG / jPg / Jpg / jPG / JpG / JPg / JPG / jPeG / jPeg / jPEg / jPEG / jpEg / jpEG / jpeG / jpeg / JPEg / JPEG / JPeg / JPeG / JpEg / JpEG / Jpeg / JpeG / png / pNg / pNg / pnG / Png / PnG / PNg / PNG / gif / giF / gIf / gIF / Gif / GiF / GIF / GIf / bmp / bmP / bMp / bMP / Bmp / BmP / BMp / BMP / xls / xlS / xLs / xLS / Xls / XlS / XLs / XLS / xLsx / xLsX / xLSx / xLSX / xlsx / xlsX / xlSx / xlSX / XLsx / XLsX / XLSx / XLSX / Xlsx / XlsX / XlSx / XlSX / et / eT / Et / ET / doc / doC / dOc / dOC / Doc / DoC / DOc / DOC / docx / doCx / doCX / docX / dOcx / dOcX / dOCx / dOCX / Docx / DocX / DoCx / DoCX / DOcx / DOCX / DOCx / DOCX / wps / wpS / wPs / wPS / Wps / WpS / WPs / WPS / ppt / ppT / pPt / pPT / Ppt / PpT / PPt / PPT / pps / ppS / pPs / pPS / PPs / PPS / Pps / PpS / dps / dpS / dPs / dPS / Dps / DpS / DPS / DPs / pdf / pdF / pDf / pDF / PDf / PDF / Pdf / PdF / zip / ziP / zIp / zIP / Zip / ZiP / ZIp / ZIP / rar / raR / rAr / rAR / Rar / RaR / RAr / RAR / pptx / pptX / ppTx / ppTX / pPtx / pPtX / pPTx / pPTX / Pptx / PptX / PpTx / PpTX / PPtx / PPtX / PPTx / PPTX |
| Max500Text | simpleType | base=xs:string; minLength=1; maxLength=500 |
| Max60Text | simpleType | base=xs:string; minLength=1; maxLength=60 |
| MaxMin6NumericText | simpleType | base=xs:string; minLength=6; maxLength=6; pattern=[0-9]{6} |
| MaxMin9NumericText | simpleType | base=xs:string; minLength=9; maxLength=9; pattern=[0-9]{9} |
| ProxySignatureCode | simpleType | base=xs:string; 枚举=PS00 / PS01 |
| Signature | simpleType | base=xs:string; minLength=1; maxLength=2000 |
