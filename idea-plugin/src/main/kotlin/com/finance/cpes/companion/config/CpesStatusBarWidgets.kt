package com.finance.cpes.companion.config

import com.finance.cpes.companion.client.SimulatorHttpClient
import com.finance.cpes.companion.dictionary.CpesDictionaryService
import com.finance.cpes.companion.notify.CpesSseEventService
import com.finance.cpes.companion.toolwindow.CpesToolWindowService
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.ide.BrowserUtil
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.ui.popup.ListPopup
import com.intellij.openapi.ui.popup.PopupStep
import com.intellij.openapi.ui.popup.util.BaseListPopupStep
import com.intellij.openapi.wm.StatusBar
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.openapi.wm.StatusBarWidgetFactory
import com.intellij.openapi.wm.WindowManager
import com.intellij.ui.awt.RelativePoint
import com.intellij.util.Consumer
import java.awt.Component
import java.awt.event.MouseEvent

/**
 * 底部状态栏常驻 Widget 1：显示仿真器当前业务日与连接状态（F-12）。
 */
class CpesBusinessDateWidgetFactory : StatusBarWidgetFactory {
    override fun getId(): String = CpesBusinessDateWidget.ID
    override fun getDisplayName(): String = "CPES Simulator Business Date"
    override fun isAvailable(project: Project): Boolean = true
    override fun createWidget(project: Project): StatusBarWidget = CpesBusinessDateWidget(project)
    override fun disposeWidget(widget: StatusBarWidget) = widget.dispose()
    override fun canBeEnabledOn(statusBar: StatusBar): Boolean = true
}

class CpesBusinessDateWidget(private val project: Project) :
    StatusBarWidget, StatusBarWidget.TextPresentation {

    override fun ID(): String = ID

    override fun getPresentation(): StatusBarWidget.WidgetPresentation = this

    override fun install(statusBar: StatusBar) {}

    override fun dispose() {}

    override fun getText(): String {
        val settings = CpesCompanionSettings.getInstance(project)
        val date = settings.currentBusinessDate
        val statusTag = if (settings.currentSystemStatus == "SS01") " [日终]" else ""
        val muteTag = if (settings.isNotificationsMutedNow()) " [静音]" else ""
        return if (settings.connected && date.isNotBlank()) {
            "CPES $date$statusTag$muteTag"
        } else {
            "CPES 未连接"
        }
    }

    override fun getAlignment(): Float = Component.CENTER_ALIGNMENT

    override fun getTooltipText(): String {
        val settings = CpesCompanionSettings.getInstance(project)
        val env = settings.environmentName.ifBlank { "未识别环境" }
        return "CPES 仿真器：$env (${settings.effectiveSimulatorUrl()}) · 绑定渠道 ${settings.effectiveChannelCode()}（点击展开快捷菜单）"
    }

    override fun getClickConsumer(): Consumer<MouseEvent> = Consumer { event ->
        val settings = CpesCompanionSettings.getInstance(project)
        val profiles = settings.getProfiles()
        val items = mutableListOf<String>()
        profiles.forEach { p ->
            val currentMark = if (p.url.equals(settings.effectiveSimulatorUrl(), ignoreCase = true)) "✓ " else "   "
            items.add("切换环境: $currentMark${p.name} (${p.url})")
        }
        items.add("⚙ 管理仿真器多环境（新增 DEV / ST / UAT）...")
        val tw = CpesToolWindowService.getInstance(project)
        val wsActionText = if (tw.isMyWorkstationActive()) {
            "暂停本机工作站回调接管（当前：${tw.myWorkstationDisplayLabel().ifBlank { "在线" }}）"
        } else {
            "一键接管本机工作站回调（V64 智能分流）"
        }
        items.add(wsActionText)
        items.add("打开联调控制台（分流 / 待办速批 / 失败重放）")
        items.add("在 IDEA 内置网页打开仿真器")
        items.add("打开渠道接入体检")
        items.add("立即刷新业务日、主数据与 CPES 词典")
        items.add("在浏览器打开仿真器 Web ↗")
        items.add(if (settings.isNotificationsMutedNow()) "解除防背刺提醒静默" else "静默防背刺提醒 1 小时")
        items.add("打开 CPES Companion 插件设置...")
        val step = object : BaseListPopupStep<String>("CPES 仿真器快捷操作", items) {
            override fun onChosen(selectedValue: String, finalChoice: Boolean): PopupStep<*>? {
                return doFinalStep {
                    when {
                        selectedValue.startsWith("切换环境:") -> {
                            val idx = items.indexOf(selectedValue)
                            if (idx in profiles.indices) {
                                settings.switchToProfile(profiles[idx])
                            }
                        }
                        selectedValue.startsWith("⚙ 管理仿真器多环境") ->
                            CpesEnvironmentManagerDialog(project).show()
                        selectedValue.startsWith("一键接管本机工作站") || selectedValue.startsWith("暂停本机工作站") ->
                            CpesToolWindowService.getInstance(project).toggleWorkstationQuick()
                        selectedValue.startsWith("打开联调控制台") ->
                            CpesToolWindowService.getInstance(project).showWorkbenchTab()
                        selectedValue.startsWith("在 IDEA 内置网页") ->
                            CpesToolWindowService.getInstance(project).openInEmbeddedWeb("")
                        selectedValue.startsWith("打开渠道接入体检") ->
                            CpesToolWindowService.getInstance(project).showHealthTab()
                        selectedValue.startsWith("立即刷新") -> {
                            CpesDictionaryService.getInstance(project).refreshFromSimulatorAsync()
                            com.finance.cpes.companion.dictionary.CpesOnboardingCacheService.getInstance(project).invalidateAndRefresh()
                            CpesSseEventService.getInstance(project).refreshStatusAsync()
                        }
                        selectedValue.startsWith("在浏览器打开") ->
                            BrowserUtil.browse(settings.effectiveSimulatorUrl())
                        selectedValue.startsWith("静默") -> {
                            settings.muteNotificationsForHours(1)
                            WindowManager.getInstance().getStatusBar(project)?.updateWidget(ID)
                        }
                        selectedValue.startsWith("解除") -> {
                            settings.clearMute()
                            WindowManager.getInstance().getStatusBar(project)?.updateWidget(ID)
                        }
                        selectedValue.startsWith("打开 CPES Companion") ->
                            ShowSettingsUtil.getInstance()
                                .showSettingsDialog(project, CpesCompanionConfigurable::class.java)
                    }
                }
            }
        }
        val popup: ListPopup = JBPopupFactory.getInstance().createListPopup(step)
        popup.show(RelativePoint(event))
    }

    companion object {
        const val ID = "CpesBusinessDateWidget"
    }
}

/**
 * 底部状态栏常驻 Widget 2：行内中文翻译一键显隐开关（D-022）。
 */
class CpesHintsToggleWidgetFactory : StatusBarWidgetFactory {
    override fun getId(): String = CpesHintsToggleWidget.ID
    override fun getDisplayName(): String = "CPES Inline Hints Toggle"
    override fun isAvailable(project: Project): Boolean = true
    override fun createWidget(project: Project): StatusBarWidget = CpesHintsToggleWidget(project)
    override fun disposeWidget(widget: StatusBarWidget) = widget.dispose()
    override fun canBeEnabledOn(statusBar: StatusBar): Boolean = true
}

class CpesHintsToggleWidget(private val project: Project) :
    StatusBarWidget, StatusBarWidget.TextPresentation {

    override fun ID(): String = ID

    override fun getPresentation(): StatusBarWidget.WidgetPresentation = this

    override fun install(statusBar: StatusBar) {}

    override fun dispose() {}

    override fun getText(): String {
        val enabled = CpesCompanionSettings.getInstance(project).isInlayHintsEnabled()
        return if (enabled) "CPES 译 ✓" else "CPES 译 ✕"
    }

    override fun getAlignment(): Float = Component.CENTER_ALIGNMENT

    override fun getTooltipText(): String =
        "点击一键切换 CPES 码值/报文号/XML 标签行内中文翻译显隐（快捷键 Ctrl+Alt+Shift+C）"

    override fun getClickConsumer(): Consumer<MouseEvent> = Consumer {
        val settings = CpesCompanionSettings.getInstance(project)
        settings.setInlayHintsEnabled(!settings.isInlayHintsEnabled())
        DaemonCodeAnalyzer.getInstance(project).restart()
        WindowManager.getInstance().getStatusBar(project)?.updateWidget(ID)
    }

    companion object {
        const val ID = "CpesHintsToggleWidget"
    }
}
