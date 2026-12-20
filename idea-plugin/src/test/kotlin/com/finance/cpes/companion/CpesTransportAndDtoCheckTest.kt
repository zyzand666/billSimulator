package com.finance.cpes.companion

import com.finance.cpes.companion.editor.CpesDtoXsdChecker
import com.finance.cpes.companion.protocol.CpesTransportHeaderTool
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 验证 191B 传输头封头/拆解、MsgId 营业日校验、Diff 噪音屏蔽以及 DTO 静态顺序体检逻辑。
 */
class CpesTransportAndDtoCheckTest {

    @Test
    fun `build and parse 191B inbound packet round-trip passes all 12 segments`() {
        val sampleXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Document>
              <MainBody>
                <MsgId>
                  <Id>100596202001010000000000000000001</Id>
                  <CreDtTm>2020-01-01T09:00:00</CreDtTm>
                </MsgId>
                <ActnTp>
                  <TpMk>TM00</TpMk>
                </ActnTp>
              </MainBody>
              <PtcptSgntr>SIMULATED</PtcptSgntr>
            </Document>
        """.trimIndent()

        val built = CpesTransportHeaderTool.build191InboundPacket(
            rawXmlInput = "\uFEFF  $sampleXml",
            senderChannelCode = "100596",
            messageCode = "CCM.005.002",
            businessDate = "2026-12-06",
            refreshMsgId = true
        )

        assertEquals(191, built.headerString.length)
        assertTrue(built.compactXml.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document>"))
        assertTrue(built.messageId.startsWith("10059620261206000000000"))

        val parsed = CpesTransportHeaderTool.parse191Payload(built.rawBytes, "2026-12-06")
        assertTrue(parsed.hasHeader)
        assertTrue(parsed.allValid)
        assertEquals(12, parsed.segments.size)
        assertEquals("CCM.005.002", parsed.messageCode)
        assertEquals(built.bodyLength, parsed.actualBodyLength)
        assertEquals(built.sha256, parsed.actualSha256)

        // 若当前营业日不一致，MsgId 校验段应标红
        val wrongDateParsed = CpesTransportHeaderTool.parse191Payload(built.rawBytes, "2026-12-07")
        assertFalse(wrongDateParsed.allValid)
        val msgIdSeg = wrongDateParsed.segments.first { it.field == "MsgId" }
        assertFalse(msgIdSeg.ok)
    }

    @Test
    fun `normalizeXmlForDiff masks dynamic MsgId and signature noise`() {
        val xmlA = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody><MsgId><Id>100596202612060000000000000000001</Id><CreDtTm>2026-12-06T10:00:00</CreDtTm></MsgId></MainBody><PtcptSgntr>AAA</PtcptSgntr></Document>"
        val xmlB = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Document><MainBody><MsgId><Id>100596202612060000000000000000999</Id><CreDtTm>2026-12-06T11:22:33</CreDtTm></MsgId></MainBody><PtcptSgntr>BBB</PtcptSgntr></Document>"

        assertEquals(
            CpesTransportHeaderTool.normalizeXmlForDiff(xmlA, ignoreNoise = true),
            CpesTransportHeaderTool.normalizeXmlForDiff(xmlB, ignoreNoise = true)
        )
    }

    @Test
    fun `dto xsd checker flags missing required tag and out-of-order sequence`() {
        val xsdFields = JsonArray().apply {
            add(JsonObject().apply { addProperty("tag", "CdNo"); addProperty("chineseName", "票据包号"); addProperty("required", true) })
            add(JsonObject().apply { addProperty("tag", "CdRange"); addProperty("chineseName", "子票区间"); addProperty("required", true) })
            add(JsonObject().apply { addProperty("tag", "EndrDt"); addProperty("chineseName", "背书日期"); addProperty("required", true) })
        }
        val dtoFields = listOf(
            CpesDtoXsdChecker.DtoFieldInfo("endrDt", "EndrDt", 0, 10),
            CpesDtoXsdChecker.DtoFieldInfo("cdNo", "CdNo", 1, 20)
        )

        val report = CpesDtoXsdChecker.compare("Nes006Dto", "NES.006.001", dtoFields, xsdFields)
        assertTrue(report.findings.any { it.severity == "ERROR" && it.xmlTag == "CdRange" })
        assertTrue(report.findings.any { it.severity == "WARN" && it.xmlTag == "CdNo" })
    }
}
