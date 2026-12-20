package com.finance.cpes.companion

import com.finance.cpes.companion.ui.CpesUiKit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 验证 CpesUiKit 环境哈希配色与 Web 端 environmentBadge.js 同源，以及状态胶囊语义映射正确性。
 */
class CpesUiKitTest {

    @Test
    fun `standard environment hues match web environmentBadge`() {
        assertEquals(210, CpesUiKit.resolveEnvironmentHue("DEV"))
        assertEquals(210, CpesUiKit.resolveEnvironmentHue(" dev "))
        assertEquals(150, CpesUiKit.resolveEnvironmentHue("ST"))
        assertEquals(38, CpesUiKit.resolveEnvironmentHue("UAT"))
        assertEquals(355, CpesUiKit.resolveEnvironmentHue("REPRD"))
        assertEquals(355, CpesUiKit.resolveEnvironmentHue("PROD"))
        assertEquals(168, CpesUiKit.resolveEnvironmentHue("SIT"))
        assertEquals(210, CpesUiKit.resolveEnvironmentHue(""))
    }

    @Test
    fun `custom environment hue is deterministic within 0 to 359`() {
        val h1 = CpesUiKit.resolveEnvironmentHue("中开财司DEV")
        val h2 = CpesUiKit.resolveEnvironmentHue("中开财司dev")
        assertEquals(h1, h2)
        assertTrue(h1 in 0..359)
    }

    @Test
    fun `status pill tones map bill and message states consistently`() {
        assertEquals(CpesUiKit.PillTone.SUCCESS, CpesUiKit.toneForCirculationFlag("可流通"))
        assertEquals(CpesUiKit.PillTone.DANGER, CpesUiKit.toneForCirculationFlag("追索中"))
        assertEquals(CpesUiKit.PillTone.WARNING, CpesUiKit.toneForCirculationFlag("已质押"))
        assertEquals(CpesUiKit.PillTone.SUCCESS, CpesUiKit.toneForMessageStatus("SUCCEEDED"))
        assertEquals(CpesUiKit.PillTone.DANGER, CpesUiKit.toneForMessageStatus("REJECTED"))
        assertEquals(CpesUiKit.PillTone.PRIMARY, CpesUiKit.toneForDirection("U"))
        assertEquals(CpesUiKit.PillTone.INFO, CpesUiKit.toneForDirection("D"))
    }
}
