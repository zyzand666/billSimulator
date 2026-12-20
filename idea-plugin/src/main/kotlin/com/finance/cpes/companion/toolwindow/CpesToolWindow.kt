package com.finance.cpes.companion.toolwindow

import com.finance.cpes.companion.client.SimulatorHttpClient
import com.finance.cpes.companion.config.CpesCompanionSettings
import com.finance.cpes.companion.config.CpesEnvironmentManagerDialog
import com.finance.cpes.companion.dictionary.CpesDictionaryService
import com.finance.cpes.companion.dictionary.CpesOnboardingCacheService
import com.finance.cpes.companion.editor.CpesDtoXsdChecker
import com.finance.cpes.companion.protocol.CpesTransportHeaderTool
import com.finance.cpes.companion.ui.CpesCodeViewer
import com.finance.cpes.companion.ui.CpesPillTableCellRenderer
import com.finance.cpes.companion.ui.CpesTextTableCellRenderer
import com.finance.cpes.companion.ui.CpesUiKit
import com.finance.cpes.companion.ui.FlatIconButton
import com.finance.cpes.companion.ui.RoundedCardPanel
import com.finance.cpes.companion.ui.StatusPill
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.intellij.diff.DiffContentFactory
import com.intellij.diff.DiffManager
import com.intellij.diff.requests.SimpleDiffRequest
import com.intellij.icons.AllIcons
import com.intellij.ide.BrowserUtil
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.psi.PsiClass
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.components.JBTextField
import com.intellij.ui.content.ContentFactory
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.datatransfer.StringSelection
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.DefaultComboBoxModel
import javax.swing.JComponent
import javax.swing.JPanel
import javax.swing.SwingConstants
import javax.swing.table.DefaultTableModel

/**
 * 右侧精简 CPES ToolWindow（严格遵循 31_IDEA联调插件详细设计 §5 UI 规范）：
 * - 顶部环境语义色带 + 本机路由接管状态徽标 + 业务日徽标；
 * - 4 个高密度联调页签：实时透视 / 联调控制台（智能分流+速批+重放） / 渠道体检 / 模拟器网页；
 * - 全原生抗锯齿圆角卡片 + 原生语法高亮代码查看器 + 原生 Side-by-Side Diff。
 */
class CpesToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val service = CpesToolWindowService.getInstance(project)
        val contentFactory = ApplicationManager.getApplication().getService(ContentFactory::class.java)
        val content = contentFactory.createContent(service.getRootComponent(), "", false)
        toolWindow.contentManager.addContent(content)
    }
}

@Service(Service.Level.PROJECT)
class CpesToolWindowService(private val project: Project) : Disposable {
    private val tabbedPane = JBTabbedPane().apply {
        tabComponentInsets = JBUI.emptyInsets()
    }
    private val envComboModel = DefaultComboBoxModel<CpesCompanionSettings.SimulatorProfile>()
    private val envComboBox = ComboBox(envComboModel)
    private val envStatusPill = StatusPill("未连接", CpesUiKit.PillTone.NEUTRAL)
    private val bizDatePill = StatusPill("--", CpesUiKit.PillTone.NEUTRAL)
    private val workstationPill = StatusPill("未接管", CpesUiKit.PillTone.NEUTRAL)

    @Volatile
    private var updatingEnvCombo = false

    // Tab 0：实时透视
    private val quickQueryField = JBTextField()
    private val inspectorBodyLayout = CardLayout()
    private val inspectorBodyCards = JPanel(inspectorBodyLayout).apply {
        background = CpesUiKit.CANVAS
    }
    private lateinit var billMasterDetailPanel: CpesBillMasterDetailPanel
    private val genericCardsScroll = JBScrollPane().apply {
        border = JBUI.Borders.empty()
        viewport.background = CpesUiKit.CANVAS
        verticalScrollBar.unitIncrement = JBUI.scale(16)
    }
    private val rawCodeViewer = CpesCodeViewer(project, "报文内容")
    private lateinit var genericSplitter: OnePixelSplitter

    @Volatile
    private var currentWebHash: String = ""

    @Volatile
    private var currentCopyText: String = ""

    // Tab 1：联调控制台（本机工作站分流 + 待办速批 + 下行重放）
    private lateinit var workbenchPanel: CpesDebugWorkbenchPanel

    // Tab 2：渠道体检（F-13）
    private val healthChannelField = JBTextField(8).apply {
        font = CpesUiKit.monoFont(-0.5f, bold = true)
    }
    private val healthScroll = JBScrollPane().apply {
        border = JBUI.Borders.empty()
        viewport.background = CpesUiKit.CANVAS
        verticalScrollBar.unitIncrement = JBUI.scale(16)
    }

    // Tab 3：内置模拟器网页（JCEF Chromium）
    private val webBrowserPanel = CpesWebBrowserPanel(project)

    private val rootPanel: JPanel

    init {
        Disposer.register(this, webBrowserPanel)
        Disposer.register(this, rawCodeViewer)

        val settings = CpesCompanionSettings.getInstance(project)
        healthChannelField.text = settings.effectiveChannelCode().ifBlank { "100596" }

        workbenchPanel = CpesDebugWorkbenchPanel(
            project = project,
            onOpenMessageByMsgId = { msgId -> inspectMessageByMsgId(msgId) },
            onWorkstationStateChanged = { active, label -> updateWorkstationPill(active, label) }
        )

        tabbedPane.addTab("实时透视", AllIcons.Actions.Find, buildInspectorTab())
        tabbedPane.addTab("联调控制台", AllIcons.Actions.Execute, workbenchPanel)
        tabbedPane.addTab("渠道体检", AllIcons.General.InspectionsOK, buildHealthTab())
        tabbedPane.addTab("模拟器网页", AllIcons.General.Web, webBrowserPanel)

        tabbedPane.addChangeListener {
            when (tabbedPane.selectedComponent) {
                workbenchPanel -> workbenchPanel.refreshAllAsync()
                webBrowserPanel -> webBrowserPanel.ensureLoaded()
            }
        }

        rootPanel = JPanel(BorderLayout()).apply {
            background = CpesUiKit.CANVAS
            add(buildEnvironmentHeaderBar(), BorderLayout.NORTH)
            add(tabbedPane, BorderLayout.CENTER)
        }
        refreshEnvironmentSelector()
        refreshEnvironmentStatusBadge()

        settings.addChangeListener {
            ApplicationManager.getApplication().invokeLater {
                if (!project.isDisposed) {
                    refreshEnvironmentSelector()
                    refreshEnvironmentStatusBadge()
                    healthChannelField.text = settings.effectiveChannelCode().ifBlank { "100596" }
                    webBrowserPanel.onEnvironmentSwitched()
                    CpesOnboardingCacheService.getInstance(project).invalidateAndRefresh()
                    if (tabbedPane.selectedComponent === workbenchPanel) {
                        workbenchPanel.refreshAllAsync()
                    }
                }
            }
        }
        renderWelcomeInspector()
        renderHealthIntro()
    }

    override fun dispose() {}

    fun toggleWorkstationQuick() {
        workbenchPanel.toggleMyWorkstationQuick()
    }

    fun isMyWorkstationActive(): Boolean = workbenchPanel.myWorkstationEnabled

    fun myWorkstationDisplayLabel(): String = workbenchPanel.myWorkstationName

    private fun updateWorkstationPill(active: Boolean, label: String) {
        ApplicationManager.getApplication().invokeLater {
            if (project.isDisposed) return@invokeLater
            if (active) {
                workstationPill.updateStyle(
                    "本机接管: ${label.ifBlank { "在线" }}",
                    CpesUiKit.PillTone.SUCCESS.bg,
                    CpesUiKit.PillTone.SUCCESS.fg,
                    CpesUiKit.PillTone.SUCCESS.border,
                    CpesUiKit.PillTone.SUCCESS.fg
                )
                workstationPill.toolTipText = "本机工作站已接管回调（${workbenchPanel.myWorkstationCallbackUrl}）"
            } else {
                workstationPill.updateStyle(
                    "本机未接管",
                    CpesUiKit.PillTone.NEUTRAL.bg,
                    CpesUiKit.PillTone.NEUTRAL.fg,
                    CpesUiKit.PillTone.NEUTRAL.border
                )
                workstationPill.toolTipText = "当前未启用本机工作站分流，可在「联调控制台」一键接管"
            }
        }
    }

    fun refreshEnvironmentStatusBadge() {
        ApplicationManager.getApplication().invokeLater {
            if (project.isDisposed) return@invokeLater
            val settings = CpesCompanionSettings.getInstance(project)
            val envLabel = settings.environmentName.ifBlank { settings.state.activeProfileName }.ifBlank { "DEV" }
            if (settings.connected) {
                val (bg, fg, border) = CpesUiKit.environmentColors(envLabel)
                val dotColor = if (settings.currentSystemStatus == "SS01") {
                    CpesUiKit.PillTone.WARNING.fg
                } else {
                    CpesUiKit.PillTone.SUCCESS.fg
                }
                envStatusPill.updateStyle(envLabel, bg, fg, border, dotColor)
                envStatusPill.toolTipText = "已连接：$envLabel (${settings.effectiveSimulatorUrl()}) · 渠道 ${settings.effectiveChannelCode()}"
            } else {
                envStatusPill.updateStyle(
                    "未连接",
                    CpesUiKit.PillTone.NEUTRAL.bg,
                    CpesUiKit.PillTone.NEUTRAL.fg,
                    CpesUiKit.PillTone.NEUTRAL.border,
                    CpesUiKit.TEXT_MUTED
                )
                envStatusPill.toolTipText = "暂未连接至 ${settings.effectiveSimulatorUrl()}"
            }

            val dateText = settings.currentBusinessDate.ifBlank { "--" }
            if (settings.currentSystemStatus == "SS01") {
                bizDatePill.updateStyle(
                    "$dateText · 日终",
                    CpesUiKit.PillTone.WARNING.bg,
                    CpesUiKit.PillTone.WARNING.fg,
                    CpesUiKit.PillTone.WARNING.border
                )
            } else {
                bizDatePill.updateStyle(
                    dateText,
                    CpesUiKit.PillTone.NEUTRAL.bg,
                    CpesUiKit.PillTone.NEUTRAL.fg,
                    CpesUiKit.PillTone.NEUTRAL.border
                )
            }
        }
    }

    fun openInEmbeddedWeb(hashPath: String) {
        activateToolWindow(TAB_WEB)
        ApplicationManager.getApplication().invokeLater {
            if (!project.isDisposed) {
                webBrowserPanel.loadCurrentEnvironment(hashPath)
            }
        }
    }

    private fun buildEnvironmentHeaderBar(): JPanel {
        val bar = JPanel(BorderLayout(JBUI.scale(6), JBUI.scale(4))).apply {
            background = CpesUiKit.SURFACE
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.DIVIDER),
                JBUI.Borders.empty(6, 8, 6, 6)
            )
        }
        val leftBadges = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0)).apply {
            isOpaque = false
            add(envStatusPill)
            add(bizDatePill)
            add(workstationPill)
        }
        envComboBox.font = CpesUiKit.uiFont(-0.5f)
        envComboBox.addActionListener {
            if (updatingEnvCombo) return@addActionListener
            val selected = envComboBox.selectedItem as? CpesCompanionSettings.SimulatorProfile ?: return@addActionListener
            val settings = CpesCompanionSettings.getInstance(project)
            if (!selected.url.equals(settings.effectiveSimulatorUrl(), ignoreCase = true)
                || selected.defaultChannelCode != settings.effectiveChannelCode()
            ) {
                settings.switchToProfile(selected)
            }
        }
        val manageBtn = FlatIconButton(
            icon = AllIcons.General.Settings,
            tooltip = "新增/编辑/切换 DEV、ST、UAT 等多套仿真器地址与默认渠道"
        ) {
            CpesEnvironmentManagerDialog(project).show()
        }
        bar.add(leftBadges, BorderLayout.WEST)
        bar.add(envComboBox, BorderLayout.CENTER)
        bar.add(manageBtn, BorderLayout.EAST)
        return bar
    }

    private fun refreshEnvironmentSelector() {
        updatingEnvCombo = true
        try {
            val settings = CpesCompanionSettings.getInstance(project)
            val profiles = settings.getProfiles()
            envComboModel.removeAllElements()
            var selectedIdx = 0
            profiles.forEachIndexed { idx, p ->
                envComboModel.addElement(p)
                if (p.url.equals(settings.effectiveSimulatorUrl(), ignoreCase = true)) {
                    selectedIdx = idx
                }
            }
            if (profiles.isNotEmpty()) {
                envComboBox.selectedIndex = selectedIdx
            }
        } finally {
            updatingEnvCombo = false
        }
    }

    fun getRootComponent(): JPanel = rootPanel

    private fun buildInspectorTab(): JPanel {
        val topBar = JPanel(BorderLayout(JBUI.scale(6), JBUI.scale(4))).apply {
            background = CpesUiKit.SURFACE
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.DIVIDER),
                JBUI.Borders.empty(6, 8, 5, 8)
            )
        }
        quickQueryField.emptyText.text = "输入 30 位票号 / 33 位 MsgId / 报文号(如 nes006)"
        quickQueryField.font = CpesUiKit.monoFont(-0.5f)
        val doQuickSearch = {
            val q = quickQueryField.text.trim()
            when {
                q.matches(Regex("^\\d{33}$")) -> inspectMessageByMsgId(q)
                q.matches(Regex("^\\d{30}$")) -> inspectBillByPackageNo(q, null)
                q.isNotBlank() -> inspectMessageSample(q)
            }
        }
        quickQueryField.addActionListener { doQuickSearch() }

        val searchBtn = FlatIconButton(
            text = "透视",
            icon = AllIcons.Actions.Search,
            tooltip = "按票号 / MsgId / 报文号实时透视",
            primary = true
        ) { doQuickSearch() }

        val actionRow = JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(2), 0)).apply {
            isOpaque = false
            add(FlatIconButton("复制", AllIcons.Actions.Copy, "复制当前 XML / 关键标识") {
                if (currentCopyText.isNotBlank()) {
                    CopyPasteManager.getInstance().setContents(StringSelection(currentCopyText))
                }
            })
            add(FlatIconButton("内置网页", AllIcons.General.Web, "在 IDEA 内置网页中定位查看") {
                openInEmbeddedWeb(currentWebHash)
            })
            add(FlatIconButton("外部打开", AllIcons.Ide.External_link_arrow, "在系统默认浏览器打开") {
                val base = CpesCompanionSettings.getInstance(project).effectiveSimulatorUrl()
                val url = if (currentWebHash.isBlank()) base else "$base/$currentWebHash"
                BrowserUtil.browse(url)
            })
        }

        val searchRow = JPanel(BorderLayout(JBUI.scale(6), 0)).apply {
            isOpaque = false
            add(quickQueryField, BorderLayout.CENTER)
            add(searchBtn, BorderLayout.EAST)
        }
        topBar.add(searchRow, BorderLayout.NORTH)
        topBar.add(actionRow, BorderLayout.SOUTH)

        genericSplitter = OnePixelSplitter(true, 0.56f).apply {
            firstComponent = genericCardsScroll
            secondComponent = rawCodeViewer
        }

        billMasterDetailPanel = CpesBillMasterDetailPanel(
            project = project,
            onSelectionChanged = { pkg, startNo, endNo, copyText ->
                currentCopyText = copyText
                currentWebHash = if (startNo.isNotBlank() && endNo.isNotBlank()) {
                    "#bills?focusPackageNo=$pkg&focusSubrangeStart=$startNo&focusSubrangeEnd=$endNo"
                } else {
                    "#bills?focusPackageNo=$pkg"
                }
            },
            onOpenMessageByMsgId = { msgId -> inspectMessageByMsgId(msgId) },
            onClaimPackageToMe = { pkg, onDone -> workbenchPanel.claimPackageToMe(pkg, onDone) }
        )
        Disposer.register(this, billMasterDetailPanel)

        inspectorBodyCards.add(genericSplitter, CARD_GENERIC)
        inspectorBodyCards.add(billMasterDetailPanel, CARD_BILL)
        inspectorBodyLayout.show(inspectorBodyCards, CARD_GENERIC)

        return JPanel(BorderLayout()).apply {
            background = CpesUiKit.CANVAS
            add(topBar, BorderLayout.NORTH)
            add(inspectorBodyCards, BorderLayout.CENTER)
        }
    }

    private fun buildHealthTab(): JPanel {
        val bar = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(5), JBUI.scale(5))).apply {
            background = CpesUiKit.SURFACE
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.DIVIDER),
                JBUI.Borders.empty(2, 6)
            )
            add(JBLabel("渠道号:").apply {
                font = CpesUiKit.uiFont(-0.5f)
                foreground = CpesUiKit.TEXT_MUTED
            })
            add(healthChannelField)
            add(FlatIconButton("一键体检", AllIcons.Actions.Checked, "核查三级准入门禁与回调连通性", primary = true) {
                runChannelHealthCheck()
            })
            add(FlatIconButton("快捷登录 (CCM.005)", AllIcons.Actions.Execute, "发起 CCM.005 渠道登录") {
                runQuickChannelLogin()
            })
            add(FlatIconButton("主体页", AllIcons.Ide.External_link_arrow, "打开 Web 端业务主体与门禁页") {
                val base = CpesCompanionSettings.getInstance(project).effectiveSimulatorUrl()
                BrowserUtil.browse("$base/#subjects")
            })
        }

        return JPanel(BorderLayout()).apply {
            background = CpesUiKit.CANVAS
            add(bar, BorderLayout.NORTH)
            add(healthScroll, BorderLayout.CENTER)
        }
    }

    fun activateToolWindow(tabIndex: Int) {
        ApplicationManager.getApplication().invokeLater {
            if (project.isDisposed) return@invokeLater
            val tw = ToolWindowManager.getInstance(project).getToolWindow("CPES")
            tw?.show {
                if (tabIndex in 0 until tabbedPane.tabCount) {
                    tabbedPane.selectedIndex = tabIndex
                }
            }
        }
    }

    fun showWorkbenchTab() {
        activateToolWindow(TAB_WORKBENCH)
        workbenchPanel.refreshAllAsync()
    }

    fun showHealthTab() {
        activateToolWindow(TAB_HEALTH)
        runChannelHealthCheck()
    }

    // ==================== 1. 票据主从透视 ====================

    fun inspectBillByPackageNo(packageNo: String, subrangeHint: String?) {
        activateToolWindow(TAB_INSPECTOR)
        quickQueryField.text = packageNo
        currentWebHash = "#bills?focusPackageNo=$packageNo"
        showGenericLoading("正在查询仿真器票据主档：$packageNo ...")

        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val client = SimulatorHttpClient.getInstance(project)
                val page = client.findBillsByPackageNo(packageNo)
                val itemsArr = page.getAsJsonArray("items") ?: page.getAsJsonArray("content")
                if (itemsArr == null || itemsArr.size() == 0) {
                    ApplicationManager.getApplication().invokeLater {
                        showGenericCards(
                            listOf(
                                buildNoticeCard(
                                    "未找到票据",
                                    "仿真器中暂未查询到票据包号 $packageNo。",
                                    CpesUiKit.PillTone.WARNING
                                )
                            ),
                            codeText = null
                        )
                    }
                    return@executeOnPooledThread
                }
                val list = ArrayList<JsonObject>()
                itemsArr.forEach { elem -> if (elem.isJsonObject) list.add(elem.asJsonObject) }
                currentCopyText = packageNo
                ApplicationManager.getApplication().invokeLater {
                    inspectorBodyLayout.show(inspectorBodyCards, CARD_BILL)
                    billMasterDetailPanel.showBillPackage(packageNo, list, subrangeHint)
                }
            } catch (ex: Exception) {
                showInspectorError("查询票据 $packageNo 失败", ex)
            }
        }
    }

    // ==================== 2. 报文实时透视 + 实景因果泳道诊断 + 一键重放 + 原生 Diff ====================

    fun inspectMessageByMsgId(msgId: String) {
        activateToolWindow(TAB_INSPECTOR)
        quickQueryField.text = msgId
        currentWebHash = "#messages?focusMessageId=$msgId"
        showGenericLoading("正在查询仿真器报文与实景因果泳道：$msgId ...")

        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val client = SimulatorHttpClient.getInstance(project)
                val page = client.findMessagesByMsgId(msgId)
                val items = page.getAsJsonArray("items") ?: page.getAsJsonArray("content")

                // 若主报文表未命中，自动兜底查询协议失败表（191B 头 / XSD / 门禁阻断）
                if (items == null || items.size() == 0) {
                    val failPage = client.findProtocolFailuresByMsgId(msgId)
                    val failItems = failPage?.getAsJsonArray("items")
                    if (failItems != null && failItems.size() > 0) {
                        val f = failItems[0].asJsonObject
                        val failureId = f.get("id")?.asLong
                        val failTrace = failureId?.let { client.fetchProtocolFailureTrace(it) }
                        ApplicationManager.getApplication().invokeLater {
                            renderProtocolFailureInspector(msgId, f, failTrace)
                        }
                        return@executeOnPooledThread
                    }
                    ApplicationManager.getApplication().invokeLater {
                        showGenericCards(
                            listOf(buildNoticeCard("未找到报文", "仿真器报文表及协议失败表中均未查询到 MsgId：$msgId", CpesUiKit.PillTone.WARNING)),
                            codeText = null
                        )
                    }
                    return@executeOnPooledThread
                }

                val id = items[0].asJsonObject.get("id").asLong
                val detail = client.fetchMessageDetail(id)
                val trace = client.fetchMessageTrace(id)
                val msg = detail.getAsJsonObject("message") ?: items[0].asJsonObject
                val payload = detail.getAsJsonObject("payload")
                val xml = payload?.str("rawXml").orEmpty().ifBlank { payload?.str("normalizedXml").orEmpty() }
                val rawHeader = payload?.str("rawHeader").orEmpty()

                val msgCode = msg.str("messageCode")
                val dir = msg.str("direction")
                val logicalDir = msg.str("logicalDirection")
                val procStatus = msg.str("processingStatus")
                val resultCode = msg.str("processingResultCode")
                val statusTone = CpesUiKit.toneForMessageStatus(procStatus)

                val heroCard = RoundedCardPanel(accentStripeColor = statusTone.fg).apply {
                    val body = JPanel().apply {
                        layout = BoxLayout(this, BoxLayout.Y_AXIS)
                        isOpaque = false
                    }
                    val titleRow = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                        isOpaque = false
                        alignmentX = Component.LEFT_ALIGNMENT
                        add(JBLabel(msgCode.ifBlank { "未知报文" }).apply {
                            font = CpesUiKit.monoFont(3f, bold = true)
                            foreground = CpesUiKit.ACCENT
                        })
                        val dirLabel = when (dir.uppercase()) {
                            "U" -> "上行 U"
                            "D" -> "下行 D"
                            else -> dir
                        }
                        if (dirLabel.isNotBlank()) add(StatusPill(dirLabel, CpesUiKit.toneForDirection(dir)))
                        if (procStatus.isNotBlank()) add(StatusPill(procStatus, statusTone))
                        if (resultCode.isNotBlank()) add(StatusPill(resultCode, CpesUiKit.PillTone.NEUTRAL))
                    }
                    val toolbarRow = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0)).apply {
                        isOpaque = false
                        alignmentX = Component.LEFT_ALIGNMENT
                        if (xml.isNotBlank() && msgCode.isNotBlank()) {
                            add(FlatIconButton("与官方样例 Diff", AllIcons.Actions.Diff, "对比本报文与官方 XSD 标准样例（自动忽略 MsgId/时间/签名）") {
                                openDiffWithOfficialSampleAsync(msgCode, dir, "实景报文 ($msgId)", xml)
                            })
                        }
                        if (rawHeader.isNotBlank()) {
                            add(FlatIconButton("拆解 191B 报头", AllIcons.Actions.Preview, "结构化拆解 191B 定长报头 12 段字段") {
                                val combined = (rawHeader + xml).toByteArray(java.nio.charset.StandardCharsets.UTF_8)
                                inspect191Header(combined)
                            })
                        }
                    }
                    body.add(titleRow)
                    if (logicalDir.isNotBlank()) {
                        body.add(Box.createVerticalStrut(JBUI.scale(4)))
                        body.add(JBLabel("逻辑方向：$logicalDir").apply {
                            font = CpesUiKit.uiFont(-1f)
                            foreground = CpesUiKit.TEXT_MUTED
                            alignmentX = Component.LEFT_ALIGNMENT
                        })
                    }
                    if (toolbarRow.componentCount > 0) {
                        body.add(Box.createVerticalStrut(JBUI.scale(6)))
                        body.add(toolbarRow)
                    }
                    add(body, BorderLayout.CENTER)
                }

                val kv = CpesUiKit.keyValueGrid()
                kv.addFullRow("MsgId", CpesUiKit.copyableMono(msgId))
                kv.addPairRow("发送渠道", msg.str("senderChannelCode"), "接收渠道", msg.str("receiverChannelCode"), boldValues = true)
                val pkgNo = msg.str("businessPackageNo")
                if (pkgNo.isNotBlank()) {
                    val subrange = msg.str("businessSubrange")
                    val pkgRow = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                        isOpaque = false
                        add(CpesUiKit.copyableMono(pkgNo))
                        if (subrange.isNotBlank()) add(StatusPill(subrange, CpesUiKit.PillTone.NEUTRAL))
                        add(FlatIconButton("查票", AllIcons.Actions.Find) { inspectBillByPackageNo(pkgNo, subrange) })
                    }
                    kv.addFullRow("关联票号", pkgRow)
                }
                if (rawHeader.isNotBlank()) {
                    kv.addFullRow("191B 报头", CpesUiKit.copyableMono(rawHeader, rawHeader.take(54) + if (rawHeader.length > 54) "…" else ""))
                }
                val metaCard = RoundedCardPanel().apply {
                    add(CpesUiKit.sectionHeader("报文传输元数据"), BorderLayout.NORTH)
                    add(kv, BorderLayout.CENTER)
                }

                val cards = mutableListOf<JComponent>(heroCard)
                trace?.let { t -> buildCausalTraceCard(t, msgId)?.let { cards.add(it) } }
                cards.add(metaCard)

                currentCopyText = xml.ifBlank { msgId }
                val codeText = xml.ifBlank { prettyJson(detail.toString()) }
                val lang = if (xml.isNotBlank()) CpesCodeViewer.Language.XML else CpesCodeViewer.Language.JSON
                ApplicationManager.getApplication().invokeLater {
                    showGenericCards(cards, codeText, lang, "报文 $msgCode 正文")
                }
            } catch (ex: Exception) {
                showInspectorError("查询报文 $msgId 失败", ex)
            }
        }
    }

    private fun renderProtocolFailureInspector(msgId: String, f: JsonObject, trace: JsonObject?) {
        currentWebHash = "#exceptions"
        val stage = f.str("failureStage")
        val errCode = f.str("errorCode")
        val errMsg = f.str("errorMessage")
        val heroCard = RoundedCardPanel(accentStripeColor = CpesUiKit.PillTone.DANGER.fg).apply {
            val body = JPanel().apply {
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                isOpaque = false
            }
            val top = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                isOpaque = false
                alignmentX = Component.LEFT_ALIGNMENT
                add(StatusPill("协议阻断", CpesUiKit.PillTone.DANGER))
                add(StatusPill("$stage / $errCode", CpesUiKit.PillTone.WARNING))
                if (f.str("messageCode").isNotBlank()) add(StatusPill(f.str("messageCode"), CpesUiKit.PillTone.PRIMARY))
            }
            body.add(top)
            body.add(Box.createVerticalStrut(JBUI.scale(6)))
            body.add(JBLabel("<html><body style='width:320px'>${esc(errMsg)}</body></html>").apply {
                font = CpesUiKit.uiFont(-0.5f, bold = true)
                foreground = CpesUiKit.TEXT_PRIMARY
                alignmentX = Component.LEFT_ALIGNMENT
            })
            val kv = CpesUiKit.keyValueGrid()
            kv.addFullRow("MsgId", CpesUiKit.copyableMono(msgId))
            kv.addPairRow("发送渠道", f.str("senderChannelCode"), "解决状态", f.str("resolutionStatus"))
            kv.alignmentX = Component.LEFT_ALIGNMENT
            body.add(Box.createVerticalStrut(JBUI.scale(6)))
            body.add(kv)
            add(body, BorderLayout.CENTER)
        }
        val cards = mutableListOf<JComponent>(heroCard)
        trace?.let { t -> buildCausalTraceCard(t, msgId)?.let { cards.add(it) } }
        val rawBody = f.str("rawBody").ifBlank { f.str("rawHeader") }
        showGenericCards(cards, rawBody.ifBlank { null }, CpesCodeViewer.Language.XML, "协议失败原始载荷")
    }

    /**
     * 实景因果泳道诊断卡（Batch 1 核心：一眼看清为什么没收到回调 + 下行步骤原地重放）。
     */
    private fun buildCausalTraceCard(trace: JsonObject, currentMsgId: String): RoundedCardPanel? {
        val steps = trace.getAsJsonArray("steps") ?: return null
        if (steps.size() == 0) return null

        val listPanel = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
        }
        var errorSteps = 0
        var warnSteps = 0

        for (i in 0 until steps.size()) {
            val s = steps[i].asJsonObject
            val stepStatus = s.str("stepStatus")
            if (stepStatus == "ERROR") errorSteps++
            if (stepStatus == "WARN") warnSteps++

            val stepTone = when (stepStatus) {
                "ERROR" -> CpesUiKit.PillTone.DANGER
                "WARN" -> CpesUiKit.PillTone.WARNING
                else -> CpesUiKit.PillTone.SUCCESS
            }
            val code = s.str("messageCode")
            val name = s.str("messageName")
            val fromCh = s.str("fromChannel")
            val toCh = s.str("toChannel")
            val stepMsgId = s.str("messageId")
            val isFocus = stepMsgId == currentMsgId
            val outbox = s.get("outbox")?.takeIf { it.isJsonObject }?.asJsonObject
            val failure = s.get("failure")?.takeIf { it.isJsonObject }?.asJsonObject

            val row = JPanel(BorderLayout(JBUI.scale(6), JBUI.scale(2))).apply {
                isOpaque = false
                alignmentX = Component.LEFT_ALIGNMENT
                border = if (i < steps.size() - 1) {
                    BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.TABLE_GRID),
                        JBUI.Borders.empty(6, 0)
                    )
                } else {
                    JBUI.Borders.empty(6, 0, 2, 0)
                }
            }

            val topLine = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(5), 0)).apply {
                isOpaque = false
                add(StatusPill("#${i + 1}", if (isFocus) CpesUiKit.PillTone.PRIMARY else CpesUiKit.PillTone.NEUTRAL))
                add(JBLabel("$code · $name").apply {
                    font = CpesUiKit.uiFont(-0.5f, bold = isFocus)
                    foreground = if (isFocus) CpesUiKit.ACCENT else CpesUiKit.TEXT_PRIMARY
                })
                add(StatusPill("$fromCh → $toCh", CpesUiKit.toneForDirection(s.str("direction"))))
                add(StatusPill(
                    when (stepStatus) {
                        "ERROR" -> "阻断/失败"
                        "WARN" -> "待投递/重试"
                        else -> "正常"
                    },
                    stepTone
                ))
            }

            val detailLines = JPanel().apply {
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                isOpaque = false
            }
            if (outbox != null) {
                val obStatus = outbox.str("sendStatus")
                val routeType = outbox.str("routeMatchType")
                val endpoint = outbox.str("endpointUrl")
                val err = outbox.str("lastErrorMessage")
                val obText = buildString {
                    append("下行 Outbox #${outbox.str("outboxId")} [$obStatus]")
                    if (routeType.isNotBlank()) append(" · 路由 $routeType")
                    if (endpoint.isNotBlank()) append(" → $endpoint")
                    if (err.isNotBlank()) append(" | 错误: ${err.take(90)}")
                }
                detailLines.add(JBLabel(obText).apply {
                    font = CpesUiKit.monoFont(-1.5f)
                    foreground = if (obStatus == "FAILED") CpesUiKit.PillTone.DANGER.fg else CpesUiKit.TEXT_MUTED
                    alignmentX = Component.LEFT_ALIGNMENT
                })
            }
            if (failure != null) {
                detailLines.add(JBLabel("协议阻断 [${failure.str("failureStage")}/${failure.str("errorCode")}] ${failure.str("errorMessage")}").apply {
                    font = CpesUiKit.uiFont(-1f)
                    foreground = CpesUiKit.PillTone.DANGER.fg
                    alignmentX = Component.LEFT_ALIGNMENT
                })
            }

            val rightBtns = JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(2), 0)).apply {
                isOpaque = false
                if (!isFocus && stepMsgId.matches(Regex("^\\d{33}$"))) {
                    add(FlatIconButton("查看", AllIcons.Actions.Preview, "切换到该步骤报文") {
                        inspectMessageByMsgId(stepMsgId)
                    })
                }
                val obId = outbox?.get("outboxId")?.takeIf { !it.isJsonNull }?.asLong
                if (obId != null) {
                    add(FlatIconButton("重放到本机", AllIcons.Actions.Rerun, "将该下行改派重发到本机断点", primary = stepStatus == "ERROR") {
                        workbenchPanel.replayDownlinkToMe(obId) { msg ->
                            Messages.showInfoMessage(project, msg, "CPES Companion")
                        }
                    })
                }
            }

            val center = JPanel(BorderLayout(0, JBUI.scale(2))).apply {
                isOpaque = false
                add(topLine, BorderLayout.NORTH)
                if (detailLines.componentCount > 0) {
                    add(detailLines, BorderLayout.CENTER)
                }
            }
            row.add(center, BorderLayout.CENTER)
            if (rightBtns.componentCount > 0) {
                row.add(rightBtns, BorderLayout.EAST)
            }
            listPanel.add(row)
        }

        val summaryBadge = when {
            errorSteps > 0 -> StatusPill("发现 $errorSteps 处异常卡点", CpesUiKit.PillTone.DANGER)
            warnSteps > 0 -> StatusPill("$warnSteps 处待投递/重试", CpesUiKit.PillTone.WARNING)
            else -> StatusPill("全链路 ${steps.size()} 步正常", CpesUiKit.PillTone.SUCCESS)
        }
        val stripe = when {
            errorSteps > 0 -> CpesUiKit.PillTone.DANGER.fg
            warnSteps > 0 -> CpesUiKit.PillTone.WARNING.fg
            else -> CpesUiKit.PillTone.SUCCESS.fg
        }
        return RoundedCardPanel(accentStripeColor = stripe).apply {
            add(CpesUiKit.sectionHeader("实景因果泳道诊断", summaryBadge), BorderLayout.NORTH)
            add(listPanel, BorderLayout.CENTER)
        }
    }

    // ==================== 3. 官方 XSD 样例 ====================

    fun inspectMessageSample(rawCode: String) {
        activateToolWindow(TAB_INSPECTOR)
        quickQueryField.text = rawCode
        currentWebHash = "#business-flows"
        showGenericLoading("正在拉取 $rawCode 官方 XSD 标准样例与字段速查...")

        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val sample = SimulatorHttpClient.getInstance(project).fetchMessageSample(rawCode)
                val code = sample.str("messageCode")
                val name = sample.str("messageName")
                val dir = sample.str("direction")
                val xsdValid = sample.get("xsdValid")?.asBoolean ?: false
                val prettyXml = sample.str("prettyXml")
                val summary = sample.str("summary")
                val fields = sample.getAsJsonArray("fields")

                val heroCard = RoundedCardPanel(
                    accentStripeColor = if (xsdValid) CpesUiKit.ACCENT else CpesUiKit.PillTone.WARNING.fg
                ).apply {
                    val body = JPanel().apply {
                        layout = BoxLayout(this, BoxLayout.Y_AXIS)
                        isOpaque = false
                    }
                    val titleRow = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                        isOpaque = false
                        alignmentX = Component.LEFT_ALIGNMENT
                        add(JBLabel("$code · $name").apply {
                            font = CpesUiKit.uiFont(1.5f, bold = true)
                            foreground = CpesUiKit.TEXT_PRIMARY
                        })
                        add(StatusPill(if (dir == "U") "上行 U" else "下行 D", CpesUiKit.toneForDirection(dir)))
                        add(StatusPill(
                            if (xsdValid) "XSD 自检通过" else "XSD 存在告警",
                            if (xsdValid) CpesUiKit.PillTone.SUCCESS else CpesUiKit.PillTone.WARNING
                        ))
                    }
                    body.add(titleRow)
                    if (summary.isNotBlank()) {
                        body.add(Box.createVerticalStrut(JBUI.scale(4)))
                        body.add(JBLabel(summary).apply {
                            font = CpesUiKit.uiFont(-0.5f)
                            foreground = CpesUiKit.TEXT_MUTED
                            alignmentX = Component.LEFT_ALIGNMENT
                        })
                    }
                    add(body, BorderLayout.CENTER)
                }

                val cards = mutableListOf<JComponent>(heroCard)
                if (fields != null && fields.size() > 0) {
                    cards.add(buildFieldsTableCard(fields))
                }

                currentCopyText = sample.str("compactXml").ifBlank { prettyXml }
                ApplicationManager.getApplication().invokeLater {
                    showGenericCards(cards, prettyXml, CpesCodeViewer.Language.XML, "$code 官方 XSD 样例")
                }
            } catch (ex: Exception) {
                showInspectorError("获取 $rawCode 样例失败", ex)
            }
        }
    }

    private fun buildFieldsTableCard(fields: JsonArray): JComponent {
        val model = object : DefaultTableModel(arrayOf("节点标签", "中文释义", "必填", "枚举 / 类型"), 0) {
            override fun isCellEditable(row: Int, column: Int): Boolean = false
        }
        val limit = minOf(fields.size(), 40)
        for (i in 0 until limit) {
            val f = fields[i].asJsonObject
            val req = if (f.get("required")?.asBoolean == true) "必填" else "可选"
            val enums = f.getAsJsonArray("enums")?.joinToString(", ") { it.asString } ?: f.str("type")
            model.addRow(arrayOf(f.str("tag"), f.str("chineseName"), req, enums))
        }
        val table = JBTable(model).apply {
            CpesUiKit.styleTable(this)
            columnModel.getColumn(0).cellRenderer = CpesTextTableCellRenderer(mono = true, bold = true)
            columnModel.getColumn(1).cellRenderer = CpesTextTableCellRenderer()
            columnModel.getColumn(2).cellRenderer = CpesPillTableCellRenderer(toneResolver = { v ->
                if (v == "必填") CpesUiKit.PillTone.DANGER else CpesUiKit.PillTone.NEUTRAL
            })
            columnModel.getColumn(3).cellRenderer = CpesTextTableCellRenderer(mono = true, muted = true)
            columnModel.getColumn(0).preferredWidth = JBUI.scale(110)
            columnModel.getColumn(1).preferredWidth = JBUI.scale(115)
            columnModel.getColumn(2).preferredWidth = JBUI.scale(58)
            columnModel.getColumn(3).preferredWidth = JBUI.scale(130)
        }
        val tableHeight = (minOf(limit, 8) * table.rowHeight + JBUI.scale(32)).coerceAtLeast(JBUI.scale(110))
        val scroll = JBScrollPane(table).apply {
            border = BorderFactory.createLineBorder(CpesUiKit.DIVIDER)
            preferredSize = Dimension(JBUI.scale(360), tableHeight)
            viewport.background = CpesUiKit.SURFACE
        }
        return RoundedCardPanel().apply {
            add(CpesUiKit.sectionHeader("核心字段速查", StatusPill("前 $limit / ${fields.size()} 项", CpesUiKit.PillTone.NEUTRAL)), BorderLayout.NORTH)
            add(scroll, BorderLayout.CENTER)
        }
    }

    // ==================== 4. 无状态 XSD 预检（支持点击行列跳转 + 原生 Diff + 一键封头真发） ====================

    fun runXmlPrecheck(
        payload: String,
        rawBase64: String?,
        hintMessageCode: String?,
        sourceFile: VirtualFile? = null
    ) {
        activateToolWindow(TAB_INSPECTOR)
        currentWebHash = "#exceptions"
        showGenericLoading("正在执行无状态 XSD 预检与 191B 报头体检（零落库）...")

        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val res = SimulatorHttpClient.getInstance(project)
                    .validateXml(payload = payload, rawBase64 = rawBase64, messageCode = hintMessageCode)
                val valid = res.get("valid")?.asBoolean ?: false
                val prologValid = res.get("prologValid")?.asBoolean ?: false
                val issues = res.getAsJsonArray("issues")
                val issueCount = res.str("issueCount").ifBlank { (issues?.size() ?: 0).toString() }
                val detectedCode = res.str("messageCode").ifBlank { hintMessageCode.orEmpty() }
                val detectedDir = res.str("direction")

                val heroCard = RoundedCardPanel(
                    accentStripeColor = if (valid) CpesUiKit.PillTone.SUCCESS.fg else CpesUiKit.PillTone.DANGER.fg
                ).apply {
                    val body = JPanel().apply {
                        layout = BoxLayout(this, BoxLayout.Y_AXIS)
                        isOpaque = false
                    }
                    val headerRow = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                        isOpaque = false
                        alignmentX = Component.LEFT_ALIGNMENT
                        add(JBLabel("实时 XSD & 191B 体检").apply {
                            font = CpesUiKit.uiFont(1f, bold = true)
                            foreground = CpesUiKit.TEXT_PRIMARY
                        })
                        add(StatusPill(
                            if (valid) "预检全部通过" else "发现 $issueCount 项问题",
                            if (valid) CpesUiKit.PillTone.SUCCESS else CpesUiKit.PillTone.DANGER
                        ))
                        if (detectedCode.isNotBlank()) add(StatusPill(detectedCode, CpesUiKit.PillTone.PRIMARY))
                    }
                    val actionRow = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0)).apply {
                        isOpaque = false
                        alignmentX = Component.LEFT_ALIGNMENT
                        if (detectedCode.isNotBlank()) {
                            add(FlatIconButton("与官方样例 Diff", AllIcons.Actions.Diff, "在 IDEA 原生并排对比视图中定位标签差异") {
                                openDiffWithOfficialSampleAsync(detectedCode, detectedDir, "当前待检 XML", payload)
                            })
                        }
                        add(FlatIconButton("封 191B 头并真发入站", AllIcons.Actions.Execute, "自动更新营业日 MsgId、重算长度与 SHA-256 并发送到 /exchange/inbound", primary = valid) {
                            sendXmlWith191Header(payload, detectedCode)
                        })
                    }
                    val kv = CpesUiKit.keyValueGrid()
                    kv.addPairRow("校验方向", detectedDir, "首部声明 / 无BOM", if (prologValid) "合规" else "不合规", boldValues = true)
                    kv.addPairRow("UTF-8 字节长", "${res.str("utf8ByteLength")} B (紧凑 ${res.str("compactUtf8ByteLength")} B)", "Schema", res.str("schemaPath"))
                    kv.addFullRow("SHA-256", CpesUiKit.copyableMono(res.str("sha256")))
                    kv.alignmentX = Component.LEFT_ALIGNMENT

                    body.add(headerRow)
                    body.add(Box.createVerticalStrut(JBUI.scale(5)))
                    body.add(actionRow)
                    body.add(Box.createVerticalStrut(JBUI.scale(5)))
                    body.add(kv)
                    add(body, BorderLayout.CENTER)
                }

                val cards = mutableListOf<JComponent>(heroCard)
                if (issues != null && issues.size() > 0) {
                    val issueList = JPanel().apply {
                        layout = BoxLayout(this, BoxLayout.Y_AXIS)
                        isOpaque = false
                    }
                    issues.forEachIndexed { idx, elem ->
                        val o = elem.asJsonObject
                        val stage = o.str("stage")
                        val code = o.str("code")
                        val line = o.get("line")?.asInt ?: -1
                        val col = o.get("column")?.asInt ?: -1
                        val msg = o.str("message")

                        val row = JPanel(BorderLayout(JBUI.scale(6), JBUI.scale(2))).apply {
                            isOpaque = false
                            alignmentX = Component.LEFT_ALIGNMENT
                            border = if (idx < issues.size() - 1) {
                                BorderFactory.createCompoundBorder(
                                    BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.TABLE_GRID),
                                    JBUI.Borders.empty(6, 0)
                                )
                            } else {
                                JBUI.Borders.empty(6, 0, 2, 0)
                            }
                        }
                        val badges = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0)).apply {
                            isOpaque = false
                            add(StatusPill("$stage / $code", CpesUiKit.PillTone.DANGER))
                            if (line > 0) {
                                if (sourceFile != null && sourceFile.isValid) {
                                    add(FlatIconButton("跳转 行 $line : 列 $col", AllIcons.Actions.Forward, "跳转到编辑器对应行列", primary = true) {
                                        OpenFileDescriptor(project, sourceFile, (line - 1).coerceAtLeast(0), (col - 1).coerceAtLeast(0))
                                            .navigate(true)
                                    })
                                } else {
                                    add(StatusPill("行 $line : 列 $col", CpesUiKit.PillTone.WARNING))
                                }
                            }
                        }
                        val msgLabel = JBLabel("<html><body style='width:300px'>${esc(msg)}</body></html>").apply {
                            font = CpesUiKit.uiFont(-0.5f)
                            foreground = CpesUiKit.TEXT_PRIMARY
                        }
                        row.add(badges, BorderLayout.NORTH)
                        row.add(msgLabel, BorderLayout.CENTER)
                        issueList.add(row)
                    }
                    cards.add(RoundedCardPanel(accentStripeColor = CpesUiKit.PillTone.DANGER.fg).apply {
                        add(CpesUiKit.sectionHeader("校验问题明细", StatusPill("${issues.size()} 项", CpesUiKit.PillTone.DANGER)), BorderLayout.NORTH)
                        add(issueList, BorderLayout.CENTER)
                    })
                }

                currentCopyText = res.str("sha256")
                ApplicationManager.getApplication().invokeLater {
                    showGenericCards(cards, payload, CpesCodeViewer.Language.XML, "待体检报文原文")
                }
            } catch (ex: Exception) {
                showInspectorError("无状态 XML 预检失败", ex)
            }
        }
    }

    // ==================== 5. 原生 Side-by-Side Diff ====================

    fun openDiffWithOfficialSampleAsync(
        messageCode: String,
        direction: String?,
        actualTitle: String,
        actualXml: String
    ) {
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val sample = SimulatorHttpClient.getInstance(project).fetchMessageSample(messageCode, direction)
                val sampleXml = sample.str("prettyXml").ifBlank { sample.str("compactXml") }
                val leftText = CpesTransportHeaderTool.normalizeXmlForDiff(actualXml, ignoreNoise = true)
                val rightText = CpesTransportHeaderTool.normalizeXmlForDiff(sampleXml, ignoreNoise = true)
                ApplicationManager.getApplication().invokeLater {
                    if (project.isDisposed) return@invokeLater
                    val xmlFileType = FileTypeManager.getInstance().getFileTypeByExtension("xml")
                    val contentFactory = DiffContentFactory.getInstance()
                    val left = contentFactory.create(project, leftText, xmlFileType)
                    val right = contentFactory.create(project, rightText, xmlFileType)
                    val req = SimpleDiffRequest(
                        "CPES 报文对比 · $messageCode（已自动忽略 MsgId / CreDtTm / 签名）",
                        left,
                        right,
                        actualTitle,
                        "官方 XSD 标准样例 ($messageCode)"
                    )
                    DiffManager.getInstance().showDiff(project, req)
                }
            } catch (ex: Exception) {
                ApplicationManager.getApplication().invokeLater {
                    Messages.showErrorDialog(project, "打开官方样例 Diff 失败：${ex.message}", "CPES Companion")
                }
            }
        }
    }

    // ==================== 6. 191B 传输报文结构化拆解（Batch 2 Debug & Editor） ====================

    fun inspect191Header(rawBytes: ByteArray) {
        activateToolWindow(TAB_INSPECTOR)
        val settings = CpesCompanionSettings.getInstance(project)
        val parsed = CpesTransportHeaderTool.parse191Payload(rawBytes, settings.currentBusinessDate)
        currentCopyText = parsed.actualSha256

        val tone = when {
            !parsed.hasHeader -> CpesUiKit.PillTone.WARNING
            parsed.allValid -> CpesUiKit.PillTone.SUCCESS
            else -> CpesUiKit.PillTone.DANGER
        }
        val heroCard = RoundedCardPanel(accentStripeColor = tone.fg).apply {
            val body = JPanel().apply {
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                isOpaque = false
            }
            val top = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                isOpaque = false
                alignmentX = Component.LEFT_ALIGNMENT
                add(JBLabel("191 字节传输报文拆解").apply {
                    font = CpesUiKit.uiFont(1f, bold = true)
                    foreground = CpesUiKit.TEXT_PRIMARY
                })
                add(StatusPill(
                    when {
                        !parsed.hasHeader -> "未含 191B 报头"
                        parsed.allValid -> "12 段全部合规"
                        else -> "存在校验异常段"
                    },
                    tone
                ))
                if (parsed.messageCode.isNotBlank()) add(StatusPill(parsed.messageCode, CpesUiKit.PillTone.PRIMARY))
            }
            val kv = CpesUiKit.keyValueGrid()
            kv.addPairRow(
                "实际正文长度",
                "${parsed.actualBodyLength} B",
                "报头声明长度",
                parsed.declaredBodyLength?.let { "$it B" } ?: "-",
                boldValues = true
            )
            kv.addFullRow("实算 SHA-256", CpesUiKit.copyableMono(parsed.actualSha256))
            kv.alignmentX = Component.LEFT_ALIGNMENT

            val actions = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0)).apply {
                isOpaque = false
                alignmentX = Component.LEFT_ALIGNMENT
                if (parsed.messageId.matches(Regex("^\\d{33}$"))) {
                    add(FlatIconButton("反查仿真器链路", AllIcons.Actions.Find) {
                        inspectMessageByMsgId(parsed.messageId)
                    })
                }
                if (parsed.rawXml.isNotBlank()) {
                    add(FlatIconButton("执行无状态 XSD 预检", AllIcons.Actions.Checked, primary = true) {
                        val b64 = java.util.Base64.getEncoder().encodeToString(rawBytes)
                        runXmlPrecheck(String(rawBytes, java.nio.charset.StandardCharsets.UTF_8), b64, parsed.messageCode.ifBlank { null })
                    })
                }
            }
            body.add(top)
            body.add(Box.createVerticalStrut(JBUI.scale(5)))
            body.add(kv)
            body.add(Box.createVerticalStrut(JBUI.scale(5)))
            body.add(actions)
            add(body, BorderLayout.CENTER)
        }

        val model = object : DefaultTableModel(arrayOf("偏移", "字段", "解析值", "状态", "校验说明"), 0) {
            override fun isCellEditable(row: Int, column: Int): Boolean = false
        }
        parsed.segments.forEach { seg ->
            model.addRow(arrayOf(seg.offset, seg.field, seg.rawValue, if (seg.ok) "合规" else "异常", seg.note))
        }
        val table = JBTable(model).apply {
            CpesUiKit.styleTable(this)
            columnModel.getColumn(0).cellRenderer = CpesTextTableCellRenderer(mono = true, muted = true)
            columnModel.getColumn(1).cellRenderer = CpesTextTableCellRenderer(mono = true, bold = true)
            columnModel.getColumn(2).cellRenderer = CpesTextTableCellRenderer(mono = true)
            columnModel.getColumn(3).cellRenderer = CpesPillTableCellRenderer(toneResolver = { v ->
                if (v == "合规") CpesUiKit.PillTone.SUCCESS else CpesUiKit.PillTone.DANGER
            })
            columnModel.getColumn(4).cellRenderer = CpesTextTableCellRenderer(muted = true)
            columnModel.getColumn(0).preferredWidth = JBUI.scale(58)
            columnModel.getColumn(1).preferredWidth = JBUI.scale(96)
            columnModel.getColumn(2).preferredWidth = JBUI.scale(150)
            columnModel.getColumn(3).preferredWidth = JBUI.scale(56)
            columnModel.getColumn(4).preferredWidth = JBUI.scale(180)
        }
        val scroll = JBScrollPane(table).apply {
            border = BorderFactory.createLineBorder(CpesUiKit.DIVIDER)
            preferredSize = Dimension(JBUI.scale(380), minOf(parsed.segments.size, 12) * table.rowHeight + JBUI.scale(32))
            viewport.background = CpesUiKit.SURFACE
        }
        val segCard = RoundedCardPanel().apply {
            add(CpesUiKit.sectionHeader("191B 定长报头 12 段明细"), BorderLayout.NORTH)
            add(scroll, BorderLayout.CENTER)
        }

        showGenericCards(listOf(heroCard, segCard), parsed.prettyXml.ifBlank { null }, CpesCodeViewer.Language.XML, "拆解后的 XML 正文")
    }

    // ==================== 7. JAXB DTO 与官方 XSD 静态体检（Batch 3） ====================

    fun inspectDtoXsdCheck(psiClass: PsiClass, messageCode: String) {
        activateToolWindow(TAB_INSPECTOR)
        val className = psiClass.name ?: "UnnamedDto"
        val sourceFile = psiClass.containingFile?.virtualFile
        val dtoFields = CpesDtoXsdChecker.extractDtoFields(psiClass)
        showGenericLoading("正在对照 $messageCode 官方 XSD 静态体检 DTO：$className ...")

        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val sample = SimulatorHttpClient.getInstance(project).fetchMessageSample(messageCode)
                val xsdFields = sample.getAsJsonArray("fields") ?: JsonArray()
                val report = CpesDtoXsdChecker.compare(className, sample.str("messageCode").ifBlank { messageCode }, dtoFields, xsdFields)
                val errors = report.findings.count { it.severity == "ERROR" }
                val warns = report.findings.count { it.severity == "WARN" }
                val tone = when {
                    errors > 0 -> CpesUiKit.PillTone.DANGER
                    warns > 0 -> CpesUiKit.PillTone.WARNING
                    else -> CpesUiKit.PillTone.SUCCESS
                }

                ApplicationManager.getApplication().invokeLater {
                    val heroCard = RoundedCardPanel(accentStripeColor = tone.fg).apply {
                        val row = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                            isOpaque = false
                            add(JBLabel("DTO 静态体检 · ${report.className}").apply {
                                font = CpesUiKit.uiFont(1f, bold = true)
                                foreground = CpesUiKit.TEXT_PRIMARY
                            })
                            add(StatusPill(report.messageCode, CpesUiKit.PillTone.PRIMARY))
                            add(StatusPill("缺失必填 $errors · 顺序告警 $warns", tone))
                        }
                        add(row, BorderLayout.CENTER)
                    }

                    val listPanel = JPanel().apply {
                        layout = BoxLayout(this, BoxLayout.Y_AXIS)
                        isOpaque = false
                    }
                    report.findings.forEachIndexed { idx, f ->
                        val fTone = when (f.severity) {
                            "ERROR" -> CpesUiKit.PillTone.DANGER
                            "WARN" -> CpesUiKit.PillTone.WARNING
                            else -> CpesUiKit.PillTone.SUCCESS
                        }
                        val row = JPanel(BorderLayout(JBUI.scale(6), JBUI.scale(2))).apply {
                            isOpaque = false
                            alignmentX = Component.LEFT_ALIGNMENT
                            border = if (idx < report.findings.lastIndex) {
                                BorderFactory.createCompoundBorder(
                                    BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.TABLE_GRID),
                                    JBUI.Borders.empty(6, 0)
                                )
                            } else {
                                JBUI.Borders.empty(6, 0, 2, 0)
                            }
                        }
                        val left = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(5), 0)).apply {
                            isOpaque = false
                            add(StatusPill(
                                when (f.severity) {
                                    "ERROR" -> "缺失必填"
                                    "WARN" -> "顺序倒置"
                                    else -> "匹配"
                                },
                                fTone
                            ))
                            add(JBLabel("<${f.xmlTag}>").apply {
                                font = CpesUiKit.monoFont(-0.5f, bold = true)
                                foreground = CpesUiKit.TEXT_PRIMARY
                            })
                            if (f.chineseName.isNotBlank()) {
                                add(JBLabel(f.chineseName).apply {
                                    font = CpesUiKit.uiFont(-1f)
                                    foreground = CpesUiKit.TEXT_MUTED
                                })
                            }
                        }
                        val detail = JBLabel("<html><body style='width:300px'>${esc(f.detail)}</body></html>").apply {
                            font = CpesUiKit.uiFont(-1f)
                            foreground = CpesUiKit.TEXT_MUTED
                        }
                        val center = JPanel(BorderLayout(0, JBUI.scale(2))).apply {
                            isOpaque = false
                            add(left, BorderLayout.NORTH)
                            add(detail, BorderLayout.CENTER)
                        }
                        row.add(center, BorderLayout.CENTER)
                        if (sourceFile != null && sourceFile.isValid && f.dtoFieldOffset >= 0) {
                            row.add(FlatIconButton("定位字段", AllIcons.Actions.Forward) {
                                OpenFileDescriptor(project, sourceFile, f.dtoFieldOffset).navigate(true)
                            }, BorderLayout.EAST)
                        }
                        listPanel.add(row)
                    }
                    val detailCard = RoundedCardPanel().apply {
                        add(CpesUiKit.sectionHeader("XSD 字段与 <xs:sequence> 顺序比对"), BorderLayout.NORTH)
                        add(listPanel, BorderLayout.CENTER)
                    }
                    showGenericCards(listOf(heroCard, detailCard), sample.str("prettyXml"), CpesCodeViewer.Language.XML, "${report.messageCode} 参考 XSD 结构")
                }
            } catch (ex: Exception) {
                showInspectorError("DTO 静态体检失败", ex)
            }
        }
    }

    // ==================== 8. 联调主体/账户速查卡片（Batch 3 Onboarding） ====================

    fun inspectSubjectEntry(entry: CpesOnboardingCacheService.SubjectEntry) {
        activateToolWindow(TAB_INSPECTOR)
        currentWebHash = "#subjects"
        val settings = CpesCompanionSettings.getInstance(project)
        val bizDate = settings.currentBusinessDate.ifBlank { "2026-12-06" }
        val sampleMsgId = CpesTransportHeaderTool.generateCompliantMsgId(
            channelCode = entry.channelCode,
            compactDate = bizDate,
            participantCode = entry.participantCode.ifBlank { "000000000" }
        )
        val snippet = entry.buildXmlSnippet()
        currentCopyText = snippet

        val heroCard = RoundedCardPanel(
            accentStripeColor = if (entry.businessReady) CpesUiKit.PillTone.SUCCESS.fg else CpesUiKit.PillTone.WARNING.fg
        ).apply {
            val top = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                isOpaque = false
                add(StatusPill(if (entry.kind == "BRANCH") "直接参与者机构" else "已报备企业主体", CpesUiKit.PillTone.PRIMARY))
                add(JBLabel(entry.name).apply {
                    font = CpesUiKit.uiFont(1f, bold = true)
                    foreground = CpesUiKit.TEXT_PRIMARY
                })
                add(StatusPill(
                    if (entry.businessReady) "渠道门禁就绪" else "门禁存在阻塞",
                    if (entry.businessReady) CpesUiKit.PillTone.SUCCESS else CpesUiKit.PillTone.WARNING
                ))
            }
            add(top, BorderLayout.CENTER)
        }

        val kv = CpesUiKit.keyValueGrid()
        kv.addFullRow("所属渠道", CpesUiKit.copyableMono(entry.channelCode, "${entry.channelCode} (${entry.channelName})"))
        if (entry.participantCode.isNotBlank()) {
            kv.addFullRow("直接参与者代码", CpesUiKit.copyableMono(entry.participantCode))
        }
        if (entry.socCode.isNotBlank()) {
            kv.addFullRow("统一社会信用代码", CpesUiKit.copyableMono(entry.socCode))
        }
        if (entry.ticketAccounts.isNotEmpty()) {
            kv.addFullRow("电票账号", CpesUiKit.copyableMono(entry.ticketAccounts.first(), entry.ticketAccounts.joinToString(" / ")))
        }
        if (entry.settlementAccounts.isNotEmpty()) {
            kv.addFullRow("资金结算账号", CpesUiKit.copyableMono(entry.settlementAccounts.first(), entry.settlementAccounts.joinToString(" / ")))
        }
        kv.addFullRow("合规 33 位 MsgId", CpesUiKit.copyableMono(sampleMsgId))

        val detailCard = RoundedCardPanel().apply {
            add(CpesUiKit.sectionHeader("联调要素（点击任意项一键复制）", StatusPill("营业日 $bizDate", CpesUiKit.PillTone.NEUTRAL)), BorderLayout.NORTH)
            add(kv, BorderLayout.CENTER)
        }
        showGenericCards(listOf(heroCard, detailCard), snippet, CpesCodeViewer.Language.XML, "可直接粘贴的参与方 XML 片段")
    }

    // ==================== 9. 编辑器 XML 一键封 191B 头真发入站（Batch 3） ====================

    fun sendXmlWith191Header(rawXml: String, hintMessageCode: String?) {
        val settings = CpesCompanionSettings.getInstance(project)
        val detectedCode = CpesTransportHeaderTool.detectMessageCodeFromXml(rawXml).ifBlank { hintMessageCode.orEmpty() }
        val dialog = CpesSendInboundDialog(
            project = project,
            defaultChannel = settings.effectiveChannelCode().ifBlank { "100596" },
            defaultMessageCode = detectedCode,
            businessDate = settings.currentBusinessDate.ifBlank { "2026-12-06" }
        )
        if (!dialog.showAndGet()) return

        val senderCh = dialog.channelCode()
        val msgCode = CpesDictionaryService.getInstance(project).normalizeMessageCode(dialog.messageCode()) ?: dialog.messageCode()
        val refreshMsgId = dialog.refreshMsgId()
        val participant = dialog.participantCode()
        val bizDate = settings.currentBusinessDate

        activateToolWindow(TAB_INSPECTOR)
        showGenericLoading("正在封装 191B 报头并发送到 ${settings.effectiveSimulatorUrl()}/exchange/inbound ...")

        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val packet = CpesTransportHeaderTool.build191InboundPacket(
                    rawXmlInput = rawXml,
                    senderChannelCode = senderCh,
                    messageCode = msgCode,
                    businessDate = bizDate,
                    refreshMsgId = refreshMsgId,
                    participantCode = participant
                )
                val resp = SimulatorHttpClient.getInstance(project).sendRawInbound(packet.rawBytes)
                val status = resp.str("status").ifBlank { resp.str("processingStatus").ifBlank { "OK" } }
                val resCode = resp.str("resultCode").ifBlank { resp.str("processingResultCode") }
                val message = resp.str("message").ifBlank { resp.str("summary") }
                val isOk = !status.contains("FAIL", true) && !status.contains("REJECT", true)

                ApplicationManager.getApplication().invokeLater {
                    val card = RoundedCardPanel(
                        accentStripeColor = if (isOk) CpesUiKit.PillTone.SUCCESS.fg else CpesUiKit.PillTone.DANGER.fg
                    ).apply {
                        val body = JPanel().apply {
                            layout = BoxLayout(this, BoxLayout.Y_AXIS)
                            isOpaque = false
                        }
                        val top = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                            isOpaque = false
                            alignmentX = Component.LEFT_ALIGNMENT
                            add(JBLabel("191B 上行发送完成").apply {
                                font = CpesUiKit.uiFont(1f, bold = true)
                                foreground = CpesUiKit.TEXT_PRIMARY
                            })
                            add(StatusPill(packet.messageCode, CpesUiKit.PillTone.PRIMARY))
                            add(StatusPill(status, if (isOk) CpesUiKit.PillTone.SUCCESS else CpesUiKit.PillTone.DANGER))
                            if (resCode.isNotBlank()) add(StatusPill(resCode, CpesUiKit.PillTone.NEUTRAL))
                        }
                        val kv = CpesUiKit.keyValueGrid()
                        kv.addFullRow("生成 MsgId", CpesUiKit.copyableMono(packet.messageId))
                        kv.addPairRow("发送渠道", packet.senderChannel, "UTF-8 正文长", "${packet.bodyLength} B", boldValues = true)
                        kv.addFullRow("SHA-256", CpesUiKit.copyableMono(packet.sha256))
                        if (message.isNotBlank()) kv.addFullRow("同步说明", message)
                        kv.alignmentX = Component.LEFT_ALIGNMENT

                        val btnRow = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                            isOpaque = false
                            alignmentX = Component.LEFT_ALIGNMENT
                            add(FlatIconButton("立即查看实景因果泳道", AllIcons.Actions.Find, primary = true) {
                                inspectMessageByMsgId(packet.messageId)
                            })
                        }
                        body.add(top)
                        body.add(Box.createVerticalStrut(JBUI.scale(6)))
                        body.add(kv)
                        body.add(Box.createVerticalStrut(JBUI.scale(6)))
                        body.add(btnRow)
                        add(body, BorderLayout.CENTER)
                    }
                    currentCopyText = packet.messageId
                    currentWebHash = "#messages?focusMessageId=${packet.messageId}"
                    showGenericCards(listOf(card), prettyJson(resp.toString()), CpesCodeViewer.Language.JSON, "入站同步响应 JSON")
                }
            } catch (ex: Exception) {
                showInspectorError("发送 191B 上行报文失败", ex)
            }
        }
    }

    // ==================== 10. 模拟下行结果 / 码值 / 错误码 ====================

    fun showTriggeredDownlinkResult(
        messageCode: String,
        messageId: String,
        channelCode: String,
        outboxId: String,
        endpointUrl: String,
        prettyXml: String
    ) {
        activateToolWindow(TAB_INSPECTOR)
        currentWebHash = "#downlinks"
        currentCopyText = messageId

        val heroCard = RoundedCardPanel(accentStripeColor = CpesUiKit.PillTone.SUCCESS.fg).apply {
            val top = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                isOpaque = false
                add(JBLabel("合规模拟下行已入队").apply {
                    font = CpesUiKit.uiFont(1f, bold = true)
                    foreground = CpesUiKit.TEXT_PRIMARY
                })
                add(StatusPill(messageCode, CpesUiKit.PillTone.PRIMARY))
                add(StatusPill("已签名 SM2", CpesUiKit.PillTone.SUCCESS))
            }
            val kv = CpesUiKit.keyValueGrid()
            kv.addFullRow("MsgId", CpesUiKit.copyableMono(messageId))
            kv.addPairRow("目标渠道", channelCode, "Outbox ID", outboxId, boldValues = true)
            kv.addFullRow("投递地址", CpesUiKit.copyableMono(endpointUrl))

            val body = JPanel().apply {
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                isOpaque = false
                top.alignmentX = Component.LEFT_ALIGNMENT
                kv.alignmentX = Component.LEFT_ALIGNMENT
                add(top)
                add(Box.createVerticalStrut(JBUI.scale(6)))
                add(kv)
            }
            add(body, BorderLayout.CENTER)
        }
        showGenericCards(listOf(heroCard), prettyXml, CpesCodeViewer.Language.XML, "$messageCode 模拟下行 XML")
    }

    fun inspectCodeEntry(entry: CpesDictionaryService.CodeEntry) {
        activateToolWindow(TAB_INSPECTOR)
        currentCopyText = entry.code
        val siblings = CpesDictionaryService.getInstance(project).findCodesInSameGroup(entry.group)

        val heroCard = RoundedCardPanel(accentStripeColor = CpesUiKit.ACCENT).apply {
            val row = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                isOpaque = false
                add(StatusPill(entry.code, CpesUiKit.PillTone.PRIMARY))
                add(JBLabel(entry.meaning).apply {
                    font = CpesUiKit.uiFont(1f, bold = true)
                    foreground = CpesUiKit.TEXT_PRIMARY
                })
                add(StatusPill(entry.group, CpesUiKit.PillTone.NEUTRAL))
            }
            add(row, BorderLayout.CENTER)
        }

        val model = object : DefaultTableModel(arrayOf("码值", "官方释义"), 0) {
            override fun isCellEditable(row: Int, column: Int): Boolean = false
        }
        siblings.forEach { s -> model.addRow(arrayOf(s.code, s.meaning)) }
        val table = JBTable(model).apply {
            CpesUiKit.styleTable(this)
            columnModel.getColumn(0).cellRenderer = CpesTextTableCellRenderer(mono = true, bold = true)
            columnModel.getColumn(1).cellRenderer = CpesTextTableCellRenderer()
            columnModel.getColumn(0).preferredWidth = JBUI.scale(100)
            columnModel.getColumn(1).preferredWidth = JBUI.scale(240)
        }
        val scroll = JBScrollPane(table).apply {
            border = BorderFactory.createLineBorder(CpesUiKit.DIVIDER)
            preferredSize = Dimension(JBUI.scale(340), (minOf(siblings.size, 12) * table.rowHeight + JBUI.scale(32)).coerceAtLeast(JBUI.scale(90)))
            viewport.background = CpesUiKit.SURFACE
        }
        val tableCard = RoundedCardPanel().apply {
            add(CpesUiKit.sectionHeader("同组全量枚举对照", StatusPill("${siblings.size} 项", CpesUiKit.PillTone.NEUTRAL)), BorderLayout.NORTH)
            add(scroll, BorderLayout.CENTER)
        }
        showGenericCards(listOf(heroCard, tableCard), codeText = null)
    }

    fun inspectErrorGuide(guide: CpesDictionaryService.ErrorGuide) {
        activateToolWindow(TAB_INSPECTOR)
        currentWebHash = "#exceptions"
        currentCopyText = guide.code

        val card = RoundedCardPanel(accentStripeColor = CpesUiKit.PillTone.DANGER.fg).apply {
            val body = JPanel().apply {
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                isOpaque = false
            }
            val header = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                isOpaque = false
                alignmentX = Component.LEFT_ALIGNMENT
                add(StatusPill("错误码诊断", CpesUiKit.PillTone.DANGER))
                add(CpesUiKit.copyableMono(guide.code))
            }
            val kv = CpesUiKit.keyValueGrid()
            kv.addFullRow("中文根因", JBLabel("<html><body style='width:280px'>${esc(guide.cause)}</body></html>").apply {
                font = CpesUiKit.uiFont(-0.5f, bold = true)
                foreground = CpesUiKit.TEXT_PRIMARY
            })
            kv.addFullRow("修复建议", JBLabel("<html><body style='width:280px'>${esc(guide.fix)}</body></html>").apply {
                font = CpesUiKit.uiFont(-0.5f)
                foreground = CpesUiKit.TEXT_MUTED
            })
            kv.alignmentX = Component.LEFT_ALIGNMENT
            body.add(header)
            body.add(Box.createVerticalStrut(JBUI.scale(6)))
            body.add(kv)
            add(body, BorderLayout.CENTER)
        }
        showGenericCards(listOf(card), codeText = null)
    }

    // ==================== 渠道体检 ====================

    private fun renderHealthIntro() {
        val items = listOf(
            "CCM.013 数字证书" to "核查证书绑定状态、有效期及证书门禁开关",
            "CCM.005 登录会话" to "核查渠道登录态（LOGGED_IN / FORCED_OUT）与登录门禁",
            "PKM.003 公钥登记" to "核查渠道加密公钥登记状态与 PKM 门禁开关",
            "CCM.014 运行状态" to "核查渠道当前处于 FA01 正常还是 FA00 故障拦截态",
            "下行回调连通性" to "实时解析生效回调路由并执行 HTTP Probe 探测"
        )
        val listPanel = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
        }
        items.forEachIndexed { idx, (k, desc) ->
            val row = JPanel(BorderLayout(JBUI.scale(8), 0)).apply {
                isOpaque = false
                alignmentX = Component.LEFT_ALIGNMENT
                border = if (idx < items.lastIndex) {
                    BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.TABLE_GRID),
                        JBUI.Borders.empty(6, 0)
                    )
                } else {
                    JBUI.Borders.empty(6, 0, 2, 0)
                }
                add(StatusPill(k, CpesUiKit.PillTone.PRIMARY), BorderLayout.WEST)
                add(JBLabel(desc).apply {
                    font = CpesUiKit.uiFont(-0.5f)
                    foreground = CpesUiKit.TEXT_MUTED
                }, BorderLayout.CENTER)
            }
            listPanel.add(row)
        }
        val card = RoundedCardPanel(accentStripeColor = CpesUiKit.ACCENT).apply {
            add(CpesUiKit.sectionHeader("一键渠道接入体检（F-13）"), BorderLayout.NORTH)
            add(listPanel, BorderLayout.CENTER)
        }
        healthScroll.setViewportView(CpesUiKit.verticalCardStack(card))
    }

    private fun runChannelHealthCheck() {
        val channel = healthChannelField.text.trim()
        if (!channel.matches(Regex("^\\d{6}$"))) {
            healthScroll.setViewportView(
                CpesUiKit.verticalCardStack(buildNoticeCard("渠道号格式无效", "请输入 6 位数字渠道代码。", CpesUiKit.PillTone.DANGER))
            )
            return
        }
        healthScroll.setViewportView(
            CpesUiKit.verticalCardStack(buildNoticeCard("体检中", "正在对渠道 $channel 执行三级准入门禁与回调连通性探测...", CpesUiKit.PillTone.INFO))
        )
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val client = SimulatorHttpClient.getInstance(project)
                val readiness = client.fetchChannelReadiness()
                val probe = runCatching { client.probeChannelEndpoint(channel) }.getOrNull()
                val gates = readiness.getAsJsonObject("gates")
                val channelsElem = readiness.get("channels")
                var chObj: JsonObject? = null
                if (channelsElem != null && channelsElem.isJsonObject) {
                    chObj = channelsElem.asJsonObject.getAsJsonObject(channel)
                } else if (channelsElem != null && channelsElem.isJsonArray) {
                    channelsElem.asJsonArray.forEach { elem ->
                        if (elem.isJsonObject && elem.asJsonObject.str("channelCode") == channel) {
                            chObj = elem.asJsonObject
                        }
                    }
                }

                ApplicationManager.getApplication().invokeLater {
                    if (chObj == null) {
                        healthScroll.setViewportView(
                            CpesUiKit.verticalCardStack(
                                buildNoticeCard("渠道未建档", "仿真器主数据中未找到渠道 $channel，请先确认渠道已建档。", CpesUiKit.PillTone.WARNING)
                            )
                        )
                        return@invokeLater
                    }
                    val c = chObj!!
                    val certOk = c.get("certBound")?.asBoolean == true || c.get("certificateBound")?.asBoolean == true
                    val loginOk = c.str("sessionStatus") == "LOGGED_IN"
                    val pkmOk = c.get("pkmRegistered")?.asBoolean == true
                    val fault = c.get("operatingFault")?.asBoolean == true || c.str("operatingStatus") == "FA00"
                    val probeOk = probe?.get("reachable")?.asBoolean == true || probe?.get("success")?.asBoolean == true
                    val probeDetail = probe?.str("endpointUrl").orEmpty().ifBlank { probe?.str("message").orEmpty() }
                    val allReady = certOk && loginOk && pkmOk && !fault && probeOk

                    val summaryCard = RoundedCardPanel(
                        accentStripeColor = if (allReady) CpesUiKit.PillTone.SUCCESS.fg else CpesUiKit.PillTone.DANGER.fg
                    ).apply {
                        val row = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                            isOpaque = false
                            add(JBLabel(c.str("channelName").ifBlank { "渠道 $channel" }).apply {
                                font = CpesUiKit.uiFont(1f, bold = true)
                                foreground = CpesUiKit.TEXT_PRIMARY
                            })
                            add(StatusPill(channel, CpesUiKit.PillTone.PRIMARY))
                            add(StatusPill(
                                if (allReady) "全部就绪 · 可正常联调" else "存在未就绪项",
                                if (allReady) CpesUiKit.PillTone.SUCCESS else CpesUiKit.PillTone.DANGER
                            ))
                        }
                        add(row, BorderLayout.CENTER)
                    }

                    val checkRows = listOf(
                        HealthCheckItem("CCM.013 数字证书", certOk, "门禁=${gates?.str("requireCertificateBinding")}"),
                        HealthCheckItem("CCM.005 登录会话", loginOk, "状态=${c.str("sessionStatus")} · 门禁=${gates?.str("requireLogin")}"),
                        HealthCheckItem("PKM.003 公钥登记", pkmOk, "门禁=${gates?.str("requirePkmRegistration")}"),
                        HealthCheckItem("CCM.014 运行状态", !fault, "状态=${c.str("operatingStatus").ifBlank { "FA01" }}"),
                        HealthCheckItem("下行回调连通性", probeOk, probeDetail.ifBlank { "未配置回调地址" })
                    )

                    val listPanel = JPanel().apply {
                        layout = BoxLayout(this, BoxLayout.Y_AXIS)
                        isOpaque = false
                    }
                    checkRows.forEachIndexed { idx, item ->
                        val row = JPanel(BorderLayout(JBUI.scale(8), 0)).apply {
                            isOpaque = false
                            alignmentX = Component.LEFT_ALIGNMENT
                            border = if (idx < checkRows.lastIndex) {
                                BorderFactory.createCompoundBorder(
                                    BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.TABLE_GRID),
                                    JBUI.Borders.empty(7, 0)
                                )
                            } else {
                                JBUI.Borders.empty(7, 0, 2, 0)
                            }
                        }
                        val left = JPanel().apply {
                            layout = BoxLayout(this, BoxLayout.Y_AXIS)
                            isOpaque = false
                            add(JBLabel(
                                item.label,
                                if (item.ok) AllIcons.General.InspectionsOK else AllIcons.General.Error,
                                SwingConstants.LEFT
                            ).apply {
                                font = CpesUiKit.uiFont(-0.5f, bold = true)
                                foreground = CpesUiKit.TEXT_PRIMARY
                                alignmentX = Component.LEFT_ALIGNMENT
                            })
                            add(JBLabel(item.detail).apply {
                                font = CpesUiKit.monoFont(-1.5f)
                                foreground = CpesUiKit.TEXT_MUTED
                                border = JBUI.Borders.emptyLeft(20)
                                alignmentX = Component.LEFT_ALIGNMENT
                            })
                        }
                        val rightWrap = JPanel(FlowLayout(FlowLayout.RIGHT, 0, 0)).apply {
                            isOpaque = false
                            add(StatusPill(
                                if (item.ok) "正常" else "未就绪",
                                if (item.ok) CpesUiKit.PillTone.SUCCESS else CpesUiKit.PillTone.DANGER
                            ))
                        }
                        row.add(left, BorderLayout.CENTER)
                        row.add(rightWrap, BorderLayout.EAST)
                        listPanel.add(row)
                    }

                    val detailCard = RoundedCardPanel().apply {
                        add(CpesUiKit.sectionHeader("准入门禁与连通性清单"), BorderLayout.NORTH)
                        add(listPanel, BorderLayout.CENTER)
                    }
                    healthScroll.setViewportView(CpesUiKit.verticalCardStack(summaryCard, detailCard))
                }
            } catch (ex: Exception) {
                ApplicationManager.getApplication().invokeLater {
                    healthScroll.setViewportView(
                        CpesUiKit.verticalCardStack(buildNoticeCard("体检失败", ex.message.orEmpty(), CpesUiKit.PillTone.DANGER))
                    )
                }
            }
        }
    }

    private data class HealthCheckItem(val label: String, val ok: Boolean, val detail: String)

    private fun runQuickChannelLogin() {
        val channel = healthChannelField.text.trim()
        if (!channel.matches(Regex("^\\d{6}$"))) return
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                SimulatorHttpClient.getInstance(project).loginChannel(channel)
                ApplicationManager.getApplication().invokeLater { runChannelHealthCheck() }
            } catch (ex: Exception) {
                ApplicationManager.getApplication().invokeLater {
                    healthScroll.setViewportView(
                        CpesUiKit.verticalCardStack(buildNoticeCard("快捷登录失败", ex.message.orEmpty(), CpesUiKit.PillTone.DANGER))
                    )
                }
            }
        }
    }

    // ==================== 通用辅助 ====================

    private fun renderWelcomeInspector() {
        val entries = listOf(
            "联调控制台" to "一键接管本机工作站回调、认领票据包、原地待办速批与失败下行重放",
            "Console 日志" to "点击蓝色 30 位票号、33 位 MsgId 或错误码直达因果泳道与主档",
            "Debug 断点" to "右键 String/对象自动识别 30 位票号或 33 位 MsgId，支持 191B 报文拆解",
            "双击 Shift" to "切到 CPES 页签搜票号 / MsgId / 已报备企业与账户 / 规范与错误码",
            "代码行号 ⚡" to "查官方 XSD 样例、推真实 SM2 模拟下行、静态体检 DTO 字段顺序",
            "编辑器右键" to "无状态 XSD 预检（点击跳源码行列 / 原生 Diff）与一键封 191B 头真发"
        )
        val listPanel = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
        }
        entries.forEachIndexed { idx, (badge, desc) ->
            val row = JPanel(BorderLayout(JBUI.scale(8), 0)).apply {
                isOpaque = false
                alignmentX = Component.LEFT_ALIGNMENT
                border = if (idx < entries.lastIndex) {
                    BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.TABLE_GRID),
                        JBUI.Borders.empty(6, 0)
                    )
                } else {
                    JBUI.Borders.empty(6, 0, 2, 0)
                }
                add(StatusPill(badge, CpesUiKit.PillTone.PRIMARY).apply {
                    preferredSize = Dimension(JBUI.scale(86), preferredSize.height)
                }, BorderLayout.WEST)
                add(JBLabel(desc).apply {
                    font = CpesUiKit.uiFont(-0.5f)
                    foreground = CpesUiKit.TEXT_PRIMARY
                }, BorderLayout.CENTER)
            }
            listPanel.add(row)
        }
        val welcomeCard = RoundedCardPanel(accentStripeColor = CpesUiKit.ACCENT).apply {
            add(CpesUiKit.sectionHeader("CPES 实时透视入口指南"), BorderLayout.NORTH)
            add(listPanel, BorderLayout.CENTER)
        }
        showGenericCards(listOf(welcomeCard), codeText = null)
    }

    private fun showGenericLoading(message: String) {
        showGenericCards(
            listOf(buildNoticeCard("正在加载", message, CpesUiKit.PillTone.INFO)),
            codeText = null
        )
    }

    private fun showGenericCards(
        cards: List<JComponent>,
        codeText: String?,
        language: CpesCodeViewer.Language = CpesCodeViewer.Language.XML,
        codeTitle: String = "原始报文"
    ) {
        inspectorBodyLayout.show(inspectorBodyCards, CARD_GENERIC)
        genericCardsScroll.setViewportView(CpesUiKit.verticalCardStack(*cards.toTypedArray()))
        genericCardsScroll.verticalScrollBar.value = 0

        if (codeText.isNullOrBlank()) {
            rawCodeViewer.clear()
            genericSplitter.secondComponent = null
        } else {
            rawCodeViewer.setCode(codeText, language, codeTitle)
            if (genericSplitter.secondComponent !== rawCodeViewer) {
                genericSplitter.secondComponent = rawCodeViewer
            }
        }
    }

    private fun buildNoticeCard(title: String, message: String, tone: CpesUiKit.PillTone): RoundedCardPanel {
        return RoundedCardPanel(accentStripeColor = tone.fg).apply {
            val body = JPanel().apply {
                layout = BoxLayout(this, BoxLayout.Y_AXIS)
                isOpaque = false
            }
            val header = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
                isOpaque = false
                alignmentX = Component.LEFT_ALIGNMENT
                add(StatusPill(title, tone))
            }
            body.add(header)
            body.add(Box.createVerticalStrut(JBUI.scale(6)))
            body.add(JBLabel("<html><body style='width:320px'>${esc(message)}</body></html>").apply {
                font = CpesUiKit.uiFont(-0.5f)
                foreground = CpesUiKit.TEXT_PRIMARY
                alignmentX = Component.LEFT_ALIGNMENT
            })
            add(body, BorderLayout.CENTER)
        }
    }

    private fun showInspectorError(title: String, ex: Exception) {
        ApplicationManager.getApplication().invokeLater {
            showGenericCards(
                listOf(buildNoticeCard(title, ex.message ?: ex.javaClass.simpleName, CpesUiKit.PillTone.DANGER)),
                codeText = null
            )
        }
    }

    private fun esc(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun prettyJson(raw: String): String = runCatching {
        com.google.gson.GsonBuilder().setPrettyPrinting().create()
            .toJson(com.google.gson.JsonParser.parseString(raw))
    }.getOrDefault(raw)

    private fun JsonObject.str(key: String): String =
        get(key)?.takeIf { !it.isJsonNull }?.asString.orEmpty()

    companion object {
        private const val CARD_GENERIC = "GENERIC"
        private const val CARD_BILL = "BILL"
        private const val TAB_INSPECTOR = 0
        private const val TAB_WORKBENCH = 1
        private const val TAB_HEALTH = 2
        private const val TAB_WEB = 3

        fun getInstance(project: Project): CpesToolWindowService =
            project.getService(CpesToolWindowService::class.java)
    }
}

/**
 * 191B 一键封头发送入站确认弹窗。
 */
private class CpesSendInboundDialog(
    project: Project,
    defaultChannel: String,
    defaultMessageCode: String,
    private val businessDate: String
) : DialogWrapper(project) {
    private val channelField = JBTextField(defaultChannel, 12).apply { font = CpesUiKit.monoFont(-0.5f) }
    private val msgCodeField = JBTextField(defaultMessageCode, 16).apply { font = CpesUiKit.monoFont(-0.5f) }
    private val participantField = JBTextField("000000000", 14).apply { font = CpesUiKit.monoFont(-0.5f) }
    private val refreshMsgIdCheck = JBCheckBox("自动刷新 33 位 MsgId 与 CreDtTm 至当前营业日（$businessDate）", true)

    init {
        title = "CPES 191B 自动封头发送入站"
        setOKButtonText("发送至 /exchange/inbound")
        init()
    }

    override fun createCenterPanel(): JComponent {
        val kv = CpesUiKit.keyValueGrid()
        kv.addFullRow("发送方 6 位渠道", channelField)
        kv.addFullRow("CPES 报文号", msgCodeField)
        kv.addFullRow("9 位参与机构号", participantField)
        kv.addFullRow("自动防重", refreshMsgIdCheck)
        val card = RoundedCardPanel(accentStripeColor = CpesUiKit.ACCENT).apply {
            add(CpesUiKit.sectionHeader("将自动清洗 BOM/缩进并重算 UTF-8 长度与 SHA-256"), BorderLayout.NORTH)
            add(kv, BorderLayout.CENTER)
        }
        return JPanel(BorderLayout()).apply {
            preferredSize = Dimension(JBUI.scale(440), JBUI.scale(190))
            add(card, BorderLayout.CENTER)
        }
    }

    fun channelCode(): String = channelField.text.trim()
    fun messageCode(): String = msgCodeField.text.trim()
    fun participantCode(): String = participantField.text.trim()
    fun refreshMsgId(): Boolean = refreshMsgIdCheck.isSelected
}
