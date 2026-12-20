package com.finance.cpes.companion.config

import com.finance.cpes.companion.client.SimulatorHttpClient
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextField
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.FormBuilder
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.event.FocusAdapter
import java.awt.event.FocusEvent
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.BorderFactory
import javax.swing.DefaultComboBoxModel
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.ListSelectionModel
import javax.swing.Timer
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.table.DefaultTableModel

/**
 * 常用模拟器地址与别名管理弹窗（IDEA 全局持久化，跨项目通用）：
 * - 输入合法地址后自动防抖探测连通性，连通后自动拉取并填充该环境全部可用渠道到可编辑下拉框；
 * - 测试连通性弹窗挂载在当前对话框 rootPane，始终置顶显示；
 * - 列表区精简为「设为当前使用」和「删除选中」（双击行可直接回填上方表单编辑）。
 */
class CpesEnvironmentManagerDialog(private val project: Project) : DialogWrapper(project, true) {
    private val aliasField = JBTextField().apply {
        emptyText.text = "例如：内网 DEV / 中开财司 ST / 本机 8080"
    }
    private val urlField = JBTextField().apply {
        emptyText.text = "例如：http://10.10.20.30:8080（输入后自动探测连通与拉取渠道）"
    }
    private val channelComboModel = DefaultComboBoxModel<String>()
    private val channelComboBox = ComboBox(channelComboModel).apply {
        isEditable = true
    }
    private val probeStatusLabel = JBLabel("输入模拟器地址后将自动探测连通性并加载可用渠道。").apply {
        foreground = Color(95, 114, 133)
    }

    private val currentStatusLabel = JBLabel()
    private val tableModel = object : DefaultTableModel(arrayOf("状态", "环境别名", "模拟器地址 (URL)", "默认渠道"), 0) {
        override fun isCellEditable(row: Int, column: Int): Boolean = false
    }
    private val table = JBTable(tableModel).apply {
        selectionModel.selectionMode = ListSelectionModel.SINGLE_SELECTION
        rowHeight = 25
    }

    private var workingProfiles: MutableList<CpesCompanionSettings.SimulatorProfile> = mutableListOf()
    private var activeUrl: String = ""
    private var activeChannel: String = "100596"
    private val probeSeq = AtomicInteger(0)
    private var lastAutoProbedUrl: String = ""

    private val autoProbeTimer = Timer(600) {
        triggerAutoProbeIfUrlReady(showDialogOnResult = false)
    }.apply {
        isRepeats = false
    }

    init {
        title = "CPES 常用模拟器地址与别名管理（跨项目全局保存）"
        val settings = CpesCompanionSettings.getInstance(project)
        workingProfiles = settings.getProfiles().toMutableList()
        activeUrl = settings.effectiveSimulatorUrl()
        activeChannel = settings.effectiveChannelCode().ifBlank { "100596" }
        setChannelInput(activeChannel)
        refreshTable()
        init()
        // 弹窗打开时顺带静默拉一次当前生效环境的可用渠道供下拉选择
        if (isValidHttpUrl(activeUrl)) {
            runProbe(activeUrl, showDialog = false, autoFillAlias = false, silentForInitial = true)
        }
    }

    override fun createCenterPanel(): JComponent {
        val root = JPanel(BorderLayout(10, 10)).apply {
            preferredSize = Dimension(720, 580)
            minimumSize = Dimension(640, 520)
        }

        // 输入地址防抖自动探测连通性 & 拉取可用渠道
        urlField.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent?) = scheduleAutoProbe()
            override fun removeUpdate(e: DocumentEvent?) = scheduleAutoProbe()
            override fun changedUpdate(e: DocumentEvent?) = scheduleAutoProbe()
        })
        urlField.addFocusListener(object : FocusAdapter() {
            override fun focusLost(e: FocusEvent?) {
                autoProbeTimer.stop()
                triggerAutoProbeIfUrlReady(showDialogOnResult = false)
            }
        })

        // 上半区：手动添加 / 修改常用地址与别名表单
        val formBtnBar = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0))
        val saveFavoriteBtn = JButton("＋ 添加/更新到常用列表")
        val saveAndActivateBtn = JButton("保存并立即切换使用")
        val probeBtn = JButton("测试连通性（自动识别别名与渠道）")

        saveFavoriteBtn.addActionListener { addOrUpdateFromForm(activateNow = false) }
        saveAndActivateBtn.addActionListener { addOrUpdateFromForm(activateNow = true) }
        probeBtn.addActionListener {
            val targetUrl = urlField.text.trim().trimEnd('/').ifBlank { activeUrl }
            if (!isValidHttpUrl(targetUrl)) {
                Messages.showWarningDialog(
                    rootPane,
                    "请先输入合法的模拟器地址（需以 http:// 或 https:// 开头）。",
                    "CPES Companion"
                )
                return@addActionListener
            }
            runProbe(targetUrl, showDialog = true, autoFillAlias = true, silentForInitial = false)
        }

        formBtnBar.add(saveFavoriteBtn)
        formBtnBar.add(saveAndActivateBtn)
        formBtnBar.add(probeBtn)

        val addPanel = FormBuilder.createFormBuilder()
            .addLabeledComponent(JBLabel("环境别名:"), aliasField, 1, false)
            .addLabeledComponent(JBLabel("模拟器地址 (URL):"), urlField, 1, false)
            .addLabeledComponent(JBLabel("默认 6 位渠道号:"), channelComboBox, 1, false)
            .addComponent(probeStatusLabel)
            .addComponent(formBtnBar)
            .panel.apply {
                border = BorderFactory.createTitledBorder("手动添加 / 编辑常用模拟器环境")
            }

        // 下半区：已保存常用环境列表（精简为设为当前使用 & 删除选中；双击行回填上方编辑）
        val listActions = JPanel(FlowLayout(FlowLayout.LEFT, 6, 4))
        val activateRowBtn = JButton("✓ 设为当前使用")
        val deleteRowBtn = JButton("删除选中")

        activateRowBtn.addActionListener {
            val row = table.selectedRow
            if (row in workingProfiles.indices) {
                val p = workingProfiles[row]
                activeUrl = p.url
                activeChannel = p.defaultChannelCode
                refreshTable()
            }
        }
        deleteRowBtn.addActionListener {
            val row = table.selectedRow
            if (row !in workingProfiles.indices) return@addActionListener
            if (workingProfiles.size <= 1) {
                Messages.showWarningDialog(rootPane, "至少保留 1 个常用仿真器环境。", "CPES Companion")
                return@addActionListener
            }
            val removed = workingProfiles.removeAt(row)
            if (removed.url.equals(activeUrl, ignoreCase = true)) {
                activeUrl = workingProfiles[0].url
                activeChannel = workingProfiles[0].defaultChannelCode
            }
            refreshTable()
        }

        // 双击列表行自动回填到上方表单方便修改并探测该环境渠道
        table.addMouseListener(object : java.awt.event.MouseAdapter() {
            override fun mouseClicked(e: java.awt.event.MouseEvent) {
                if (e.clickCount == 2) {
                    val row = table.selectedRow
                    if (row in workingProfiles.indices) {
                        val p = workingProfiles[row]
                        aliasField.text = p.name
                        urlField.text = p.url
                        setChannelInput(p.defaultChannelCode)
                        lastAutoProbedUrl = ""
                        triggerAutoProbeIfUrlReady(showDialogOnResult = false)
                    }
                }
            }
        })

        listActions.add(activateRowBtn)
        listActions.add(deleteRowBtn)
        listActions.add(JBLabel("  （提示：双击任意行可回填到上方编辑）").apply { foreground = Color(95, 114, 133) })

        val listPanel = JPanel(BorderLayout(6, 6)).apply {
            border = BorderFactory.createTitledBorder("已保存常用地址（跨所有 IDEA 项目持久共享）")
            add(listActions, BorderLayout.NORTH)
            add(JBScrollPane(table).apply {
                preferredSize = Dimension(680, 230)
                minimumSize = Dimension(600, 180)
            }, BorderLayout.CENTER)
            add(currentStatusLabel, BorderLayout.SOUTH)
        }

        root.add(addPanel, BorderLayout.NORTH)
        root.add(listPanel, BorderLayout.CENTER)
        return root
    }

    private fun scheduleAutoProbe() {
        val text = urlField.text.trim().trimEnd('/')
        if (text.isEmpty()) {
            autoProbeTimer.stop()
            lastAutoProbedUrl = ""
            probeStatusLabel.foreground = Color(95, 114, 133)
            probeStatusLabel.text = "输入模拟器地址后将自动探测连通性并加载可用渠道。"
            return
        }
        if (isValidHttpUrl(text)) {
            autoProbeTimer.restart()
        }
    }

    private fun triggerAutoProbeIfUrlReady(showDialogOnResult: Boolean) {
        val url = urlField.text.trim().trimEnd('/')
        if (!isValidHttpUrl(url)) return
        if (!showDialogOnResult && url.equals(lastAutoProbedUrl, ignoreCase = true)) return
        lastAutoProbedUrl = url
        runProbe(url, showDialog = showDialogOnResult, autoFillAlias = true, silentForInitial = false)
    }

    private fun runProbe(
        targetUrl: String,
        showDialog: Boolean,
        autoFillAlias: Boolean,
        silentForInitial: Boolean
    ) {
        val seq = probeSeq.incrementAndGet()
        if (!silentForInitial) {
            probeStatusLabel.foreground = Color(95, 114, 133)
            probeStatusLabel.text = "⏳ 正在探测 $targetUrl 连通性并拉取可用渠道..."
        }
        ApplicationManager.getApplication().executeOnPooledThread {
            val res = SimulatorHttpClient.getInstance(project).testConnection(targetUrl)
            // 模态弹窗内必须传入 ModalityState.any()，否则 NON_MODAL 回调会被阻塞到弹窗关闭后才执行！
            ApplicationManager.getApplication().invokeLater({
                if (isDisposed || seq != probeSeq.get()) return@invokeLater
                if (res.ok) {
                    if (autoFillAlias && aliasField.text.trim().isEmpty() && res.environmentName.isNotBlank()) {
                        aliasField.text = res.environmentName
                    }
                    populateChannelDropdown(res.channels)
                    if (!silentForInitial) {
                        probeStatusLabel.foreground = Color(21, 128, 61)
                        probeStatusLabel.text =
                            "🟢 已连通 · ${res.environmentName} · 业务日 ${res.businessDate} (${res.systemStatus}) · 已加载 ${res.channels.size} 个可用渠道"
                    }
                    if (showDialog) {
                        Messages.showInfoMessage(
                            rootPane,
                            "连接成功！\n地址：$targetUrl\n仿真器环境名：${res.environmentName}\n当前业务日：${res.businessDate} (${res.systemStatus})\n可用渠道数：${res.channels.size} 个（已填充至渠道下拉框）",
                            "CPES 连通性检测"
                        )
                    }
                } else {
                    if (!silentForInitial) {
                        probeStatusLabel.foreground = Color(185, 28, 28)
                        probeStatusLabel.text = "🔴 暂未连通：$targetUrl（${res.error}），仍可手动输入 6 位渠道号"
                    }
                    if (showDialog) {
                        Messages.showErrorDialog(
                            rootPane,
                            "连接失败：$targetUrl\n原因：${res.error}",
                            "CPES 连通性检测"
                        )
                    }
                }
            }, ModalityState.any())
        }
    }

    private fun populateChannelDropdown(channels: List<SimulatorHttpClient.ChannelItem>) {
        if (channels.isEmpty()) return
        val currentCode = extractSixDigitChannel(readChannelInput())
        channelComboModel.removeAllElements()
        var matchedItem: String? = null
        channels.forEach { ch ->
            val label = ch.displayLabel()
            channelComboModel.addElement(label)
            if (currentCode.isNotEmpty() && ch.channelCode == currentCode) {
                matchedItem = label
            }
        }
        if (matchedItem != null) {
            channelComboBox.selectedItem = matchedItem
        } else if (currentCode.isNotEmpty()) {
            channelComboBox.editor.item = currentCode
        } else {
            channelComboBox.selectedIndex = 0
        }
    }

    private fun addOrUpdateFromForm(activateNow: Boolean) {
        val rawUrl = urlField.text.trim().trimEnd('/')
        if (!isValidHttpUrl(rawUrl)) {
            Messages.showWarningDialog(
                rootPane,
                "请输入合法的模拟器地址（需以 http:// 或 https:// 开头），例如：http://10.10.20.30:8080",
                "地址格式校验"
            )
            return
        }
        val alias = aliasField.text.trim().ifBlank { rawUrl }
        val ch = extractSixDigitChannel(readChannelInput()).ifBlank { "100596" }
        val entry = CpesCompanionSettings.SimulatorProfile(alias, rawUrl, ch)
        val idx = workingProfiles.indexOfFirst { it.url.equals(rawUrl, ignoreCase = true) }
        if (idx >= 0) {
            workingProfiles[idx] = entry
        } else {
            workingProfiles.add(entry)
        }
        if (activateNow) {
            activeUrl = rawUrl
            activeChannel = ch
        }
        CpesGlobalEnvironmentsState.getInstance().saveAll(workingProfiles)
        refreshTable()
        aliasField.text = ""
        urlField.text = ""
        lastAutoProbedUrl = ""
        if (activateNow) {
            doOKAction()
        }
    }

    private fun readChannelInput(): String {
        val editorVal = channelComboBox.editor?.item?.toString()?.trim().orEmpty()
        if (editorVal.isNotEmpty()) return editorVal
        return channelComboBox.selectedItem?.toString()?.trim().orEmpty()
    }

    private fun setChannelInput(channelCode: String) {
        val clean = channelCode.trim()
        for (i in 0 until channelComboModel.size) {
            val item = channelComboModel.getElementAt(i)
            if (extractSixDigitChannel(item) == clean) {
                channelComboBox.selectedIndex = i
                return
            }
        }
        channelComboBox.editor?.item = clean
        channelComboBox.selectedItem = clean
    }

    private fun extractSixDigitChannel(raw: String): String {
        val match = Regex("(\\d{6})").find(raw.trim())
        return match?.groupValues?.get(1) ?: raw.trim()
    }

    private fun isValidHttpUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        val afterScheme = url.substringAfter("://")
        return afterScheme.length >= 3 && !afterScheme.contains(' ')
    }

    private fun refreshTable() {
        tableModel.rowCount = 0
        var activeName = activeUrl
        workingProfiles.forEach { p ->
            val isCurrent = p.url.equals(activeUrl, ignoreCase = true)
            if (isCurrent) activeName = "${p.name} (${p.url})"
            tableModel.addRow(
                arrayOf(
                    if (isCurrent) "● 当前" else "",
                    p.name,
                    p.url,
                    p.defaultChannelCode
                )
            )
        }
        if (table.columnModel.columnCount >= 4) {
            table.columnModel.getColumn(0).preferredWidth = 65
            table.columnModel.getColumn(0).maxWidth = 75
            table.columnModel.getColumn(1).preferredWidth = 150
            table.columnModel.getColumn(2).preferredWidth = 290
            table.columnModel.getColumn(3).preferredWidth = 90
        }
        currentStatusLabel.text = "当前生效：$activeName · 默认渠道：$activeChannel（点击 OK 应用生效）"
    }

    override fun doOKAction() {
        autoProbeTimer.stop()
        val pendingUrl = urlField.text.trim().trimEnd('/')
        if (isValidHttpUrl(pendingUrl)) {
            val alias = aliasField.text.trim().ifBlank { pendingUrl }
            val ch = extractSixDigitChannel(readChannelInput()).ifBlank { "100596" }
            val idx = workingProfiles.indexOfFirst { it.url.equals(pendingUrl, ignoreCase = true) }
            val entry = CpesCompanionSettings.SimulatorProfile(alias, pendingUrl, ch)
            if (idx >= 0) workingProfiles[idx] = entry else workingProfiles.add(entry)
            activeUrl = pendingUrl
            activeChannel = ch
        }
        CpesCompanionSettings.getInstance(project).saveProfilesAndActive(
            profiles = workingProfiles,
            activeUrl = activeUrl,
            activeChannelCode = activeChannel
        )
        super.doOKAction()
    }

    override fun dispose() {
        autoProbeTimer.stop()
        super.dispose()
    }
}
