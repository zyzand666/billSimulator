package com.finance.cpes.companion.config

import com.finance.cpes.companion.dictionary.CpesDictionaryService
import com.finance.cpes.companion.notify.CpesSseEventService
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.StartupActivity

/**
 * 项目打开时自动执行：加载 `.cpes-sim.json`、同步远端 CPES 词典与业务日、建立防背刺 SSE 订阅。
 *
 * 使用 `StartupActivity.Background` 以兼容 IDEA 2022.1 ~ 2026.x 全版本。
 */
@Suppress("DEPRECATION")
class CpesProjectStartupActivity : StartupActivity.Background, DumbAware {
    override fun runActivity(project: Project) {
        if (project.isDisposed) return
        val settings = CpesCompanionSettings.getInstance(project)
        settings.loadProjectConfigFiles(forceOverride = false)
        CpesDictionaryService.getInstance(project).refreshFromSimulatorAsync()
        com.finance.cpes.companion.dictionary.CpesOnboardingCacheService.getInstance(project).refreshAsync()
        CpesSseEventService.getInstance(project).start()
    }
}
