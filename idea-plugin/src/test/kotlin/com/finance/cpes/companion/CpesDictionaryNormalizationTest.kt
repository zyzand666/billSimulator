package com.finance.cpes.companion

import com.finance.cpes.companion.dictionary.CpesDictionaryService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 报文号宽容归一化与驼峰/下划线标识符解析单元测试（直测生产正则表达式）。
 */
class CpesDictionaryNormalizationTest {
    private fun normalize(raw: String): String? {
        val m = CpesDictionaryService.LOOSE_MESSAGE_EXACT.matchEntire(raw.trim()) ?: return null
        val family = m.groupValues[1].uppercase()
        val num = m.groupValues[2]
        val ver = m.groupValues[3]
        if (ver.isNotEmpty()) return "$family.$num.$ver"
        val defaultVer = when (family) {
            "NES", "PKM", "PAM" -> "001"
            "CES", "CAS", "CCM" -> "002"
            else -> "001"
        }
        return "$family.$num.$defaultVer"
    }

    @Test
    fun normalizesLooseMessageCodes() {
        assertEquals("NES.006.001", normalize("nes006"))
        assertEquals("NES.006.001", normalize("NES_006"))
        assertEquals("NES.006.001", normalize("nes-006-001"))
        assertEquals("CES.004.002", normalize("ces004"))
        assertEquals("CES.004.002", normalize("ces004002"))
        assertEquals("CCM.013.002", normalize("ccm013"))
        assertNull(normalize("not_a_code"))
    }

    @Test
    fun extractsMessageCodeFromCamelAndSnakeIdentifiers() {
        val frag = CpesDictionaryService.IDENTIFIER_MESSAGE_FRAGMENT
        assertEquals("NES", frag.find("Nes006Handler")?.groupValues?.get(1)?.uppercase())
        assertEquals("006", frag.find("Nes006Handler")?.groupValues?.get(2))
        assertEquals("CIM", frag.find("handleCim004Downlink")?.groupValues?.get(1)?.uppercase())
        assertEquals("004", frag.find("handleCim004Downlink")?.groupValues?.get(2))
        assertEquals("CES", frag.find("CES_004_QUOTE")?.groupValues?.get(1)?.uppercase())
        assertEquals("004", frag.find("CES_004_QUOTE")?.groupValues?.get(2))
        assertEquals("NES", frag.find("send_nes_006_req")?.groupValues?.get(1)?.uppercase())
        assertEquals("006", frag.find("send_nes_006_req")?.groupValues?.get(2))
        assertNull(frag.find("business006Value"))
    }
}
