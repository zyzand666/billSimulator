package com.finance.cpes.companion.config

import com.finance.cpes.companion.client.SimulatorHttpClient
import com.finance.cpes.companion.dictionary.CpesDictionaryService
import com.finance.cpes.companion.notify.CpesSseEventService
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.wm.WindowManager
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.util.ui.FormBuilder
import java.awt.FlowLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * Settings -> Tools -> CPES Companion 配置页。
 */
class CpesCompanionConfigurable(private val project: Project) : Configurable {
    private val urlField = JBTextField()
    private val channelField = JBTextField()
    private val inlayHintsCheck = JBCheckBox("默认开启 Java / XML 行内中文翻译（跳过注释，超长自动截断）")
    private val extraFilesCheck = JBCheckBox("也在 SQL / YAML / Properties 中开启行内翻译（默认仅 Ctrl+Q 悬停）")
    private val globalBroadcastCheck = JBCheckBox("开启全局高危变更防背刺气泡（切日/日终/门禁/默认应答/营业窗口）")
    private val channelBroadcastCheck = JBCheckBox("开启本人绑定渠道专属告警（强制退登/故障/回调地址变更）")
    private val ignoreTokensField = JBTextField()

    override fun getDisplayName(): String = "CPES Companion"

    override fun createComponent(): JComponent {
        val actionBar = JPanel(FlowLayout(FlowLayout.LEFT, 8, 0))
        val manageEnvsBtn = JButton("管理多套环境 (DEV/ST/UAT)...")
        val testBtn = JButton("测试仿真器连接")
        val reloadBtn = JButton("重新加载 .cpes-sim.json")
        val clearMuteBtn = JButton("解除静默")

        manageEnvsBtn.addActionListener {
            if (CpesEnvironmentManagerDialog(project).showAndGet()) {
                reset()
            }
        }

        testBtn.addActionListener {
            val url = urlField.text.trim().trimEnd('/')
            ApplicationManager.getApplication().executeOnPooledThread {
                val client = SimulatorHttpClient.getInstance(project)
                val info = client.testConnection(url)
                ApplicationManager.getApplication().invokeLater({
                    if (info.ok) {
                        Messages.showInfoMessage(
                            urlField,
                            "连接成功！\n环境名称：${info.environmentName}\n当前业务日：${info.businessDate} (${info.systemStatus})\n可用渠道：${info.channels.size} 个",
                            "CPES Companion"
                        )
                    } else {
                        Messages.showErrorDialog(
                            urlField,
                            "无法连接仿真器：$url\n原因：${info.error}",
                            "CPES Companion"
                        )
                    }
                }, ModalityState.any())
            }
        }
        reloadBtn.addActionListener {
            val settings = CpesCompanionSettings.getInstance(project)
            val ok = settings.loadProjectConfigFiles(forceOverride = true)
            reset()
            Messages.showInfoMessage(
                project,
                if (ok) "已从项目根目录重新加载 .cpes-sim.json" else "项目根目录未找到 .cpes-sim.json",
                "CPES Companion"
            )
        }
        clearMuteBtn.addActionListener {
            CpesCompanionSettings.getInstance(project).clearMute()
            Messages.showInfoMessage(project, "已解除防背刺广播静默状态。", "CPES Companion")
        }
        actionBar.add(manageEnvsBtn)
        actionBar.add(testBtn)
        actionBar.add(reloadBtn)
        actionBar.add(clearMuteBtn)

        reset()
        return FormBuilder.createFormBuilder()
            .addLabeledComponent(JBLabel("内网仿真器地址:"), urlField, 1, false)
            .addLabeledComponent(JBLabel("当前绑定 6 位渠道号:"), channelField, 1, false)
            .addComponent(actionBar)
            .addSeparator(8)
            .addComponent(inlayHintsCheck)
            .addComponent(extraFilesCheck)
            .addLabeledComponent(JBLabel("忽略翻译词表（逗号分隔）:"), ignoreTokensField, 1, false)
            .addSeparator(8)
            .addComponent(globalBroadcastCheck)
            .addComponent(channelBroadcastCheck)
            .addComponentFillVertically(JPanel(), 0)
            .panel
    }

    override fun isModified(): Boolean {
        val state = CpesCompanionSettings.getInstance(project).state
        return urlField.text.trim().trimEnd('/') != state.simulatorUrl.trim().trimEnd('/')
            || channelField.text.trim() != state.channelCode.trim()
            || inlayHintsCheck.isSelected != state.inlayHintsEnabled
            || extraFilesCheck.isSelected != state.inlayEnableInExtraFiles
            || globalBroadcastCheck.isSelected != state.watchGlobalHighRisk
            || channelBroadcastCheck.isSelected != state.watchChannelEvents
            || ignoreTokensField.text.trim() != state.ignoreTokensCsv.trim()
    }

    override fun apply() {
        val settings = CpesCompanionSettings.getInstance(project)
        val state = settings.state
        val newUrl = urlField.text.trim().trimEnd('/')
        val newChannel = channelField.text.trim()
        state.inlayHintsEnabled = inlayHintsCheck.isSelected
        state.inlayEnableInExtraFiles = extraFilesCheck.isSelected
        state.watchGlobalHighRisk = globalBroadcastCheck.isSelected
        state.watchChannelEvents = channelBroadcastCheck.isSelected
        state.ignoreTokensCsv = ignoreTokensField.text.trim()

        settings.saveProfilesAndActive(
            profiles = settings.getProfiles(),
            activeUrl = newUrl,
            activeChannelCode = newChannel
        )
        DaemonCodeAnalyzer.getInstance(project).restart()
        WindowManager.getInstance().getStatusBar(project)?.updateWidget(CpesHintsToggleWidget.ID)
    }

    override fun reset() {
        val state = CpesCompanionSettings.getInstance(project).state
        urlField.text = state.simulatorUrl
        channelField.text = state.channelCode
        inlayHintsCheck.isSelected = state.inlayHintsEnabled
        extraFilesCheck.isSelected = state.inlayEnableInExtraFiles
        globalBroadcastCheck.isSelected = state.watchGlobalHighRisk
        channelBroadcastCheck.isSelected = state.watchChannelEvents
        ignoreTokensField.text = state.ignoreTokensCsv
    }
}
