package com.finance.cpes.companion.toolwindow

import com.finance.cpes.companion.client.SimulatorHttpClient
import com.finance.cpes.companion.config.CpesCompanionSettings
import com.finance.cpes.companion.ui.CpesPillTableCellRenderer
import com.finance.cpes.companion.ui.CpesTextTableCellRenderer
import com.finance.cpes.companion.ui.CpesUiKit
import com.finance.cpes.companion.ui.FlatIconButton
import com.finance.cpes.companion.ui.RoundedCardPanel
import com.finance.cpes.companion.ui.StatusPill
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.intellij.icons.AllIcons
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTextField
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JPanel
import javax.swing.ListSelectionModel
import javax.swing.SwingConstants
import javax.swing.table.DefaultTableModel

/**
 * 联调控制台（Batch 1 核心工作台，严格遵循 CPES IDEA 插件 UI 规范）：
 * 1. 本机工作站智能分流：一键登记/接管/暂停本机回调 + 血缘染色 + 票据包认领管理；
 * 2. 待人工审批速批台：原地同意/拒绝人工审批任务 + 全局自动应答总开关快切；
 * 3. 近期下行与失败重放：一键将历史下行改派重发到本机断点。
 */
class CpesDebugWorkbenchPanel(
    private val project: Project,
    private val onOpenMessageByMsgId: (String) -> Unit,
    private val onWorkstationStateChanged: (active: Boolean, label: String) -> Unit
) : JPanel(BorderLayout()) {

    private val scrollPane = JBScrollPane().apply {
        border = JBUI.Borders.empty()
        viewport.background = CpesUiKit.CANVAS
        verticalScrollBar.unitIncrement = JBUI.scale(16)
    }

    @Volatile
    private var showFailedOnly = false

    @Volatile
    var myWorkstationId: Long? = null
        private set

    @Volatile
    var myWorkstationEnabled: Boolean = false
        private set

    @Volatile
    var myWorkstationName: String = ""
        private set

    @Volatile
    var myWorkstationCallbackUrl: String = ""
        private set

    @Volatile
    var detectedClientIp: String = ""
        private set

    init {
        background = CpesUiKit.CANVAS

        val topBar = JPanel(BorderLayout()).apply {
            background = CpesUiKit.SURFACE
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.DIVIDER),
                JBUI.Borders.empty(5, 8)
            )
        }
        val leftTitle = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
            isOpaque = false
            add(JBLabel("联调控制台", AllIcons.Actions.Execute, SwingConstants.LEFT).apply {
                font = CpesUiKit.uiFont(0f, bold = true)
                foreground = CpesUiKit.TEXT_PRIMARY
            })
            add(StatusPill("智能分流 · 速批 · 重放", CpesUiKit.PillTone.INFO))
        }
        val rightBtns = JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0)).apply {
            isOpaque = false
            add(FlatIconButton("刷新全部", AllIcons.Actions.Refresh, "刷新本机工作站、人工待办与近期下行", primary = true) {
                refreshAllAsync()
            })
        }
        topBar.add(leftTitle, BorderLayout.WEST)
        topBar.add(rightBtns, BorderLayout.EAST)

        add(topBar, BorderLayout.NORTH)
        add(scrollPane, BorderLayout.CENTER)
        renderLoading()
    }

    fun refreshAllAsync() {
        ApplicationManager.getApplication().executeOnPooledThread {
            val client = SimulatorHttpClient.getInstance(project)
            try {
                val smart = client.fetchSmartRoutingSnapshot()
                val approvals = runCatching { client.fetchPendingApprovals() }.getOrDefault(JsonArray())
                val globalPolicy = runCatching { client.fetchGlobalResponsePolicy() }.getOrNull()
                val downlinks = runCatching {
                    client.fetchDownlinkPage(
                        sendStatus = if (showFailedOnly) "FAILED" else "",
                        size = 15
                    )
                }.getOrNull()
                syncMyWorkstationCache(smart)
                ApplicationManager.getApplication().invokeLater {
                    if (!project.isDisposed) {
                        renderDashboard(smart, approvals, globalPolicy, downlinks)
                    }
                }
            } catch (ex: Exception) {
                ApplicationManager.getApplication().invokeLater {
                    if (!project.isDisposed) {
                        renderError(ex.message ?: ex.javaClass.simpleName)
                    }
                }
            }
        }
    }

    /**
     * 供状态栏或票据卡片快速调用：一键切换本机工作站接管状态。
     */
    fun toggleMyWorkstationQuick() {
        ApplicationManager.getApplication().executeOnPooledThread {
            val client = SimulatorHttpClient.getInstance(project)
            try {
                val smart = client.fetchSmartRoutingSnapshot()
                syncMyWorkstationCache(smart)
                val ws = findMyWorkstation(smart)
                if (ws == null) {
                    ApplicationManager.getApplication().invokeLater {
                        CpesToolWindowService.getInstance(project).activateToolWindow(1)
                        refreshAllAsync()
                        Messages.showInfoMessage(
                            project,
                            "当前本机 IP（${detectedClientIp.ifBlank { "未知" }}）尚未在仿真器登记工作站名片，请在「联调控制台」中填写本机回调地址并点击「登记并接管」。",
                            "CPES Companion"
                        )
                    }
                    return@executeOnPooledThread
                }
                val id = ws.get("id").asLong
                val nextEnabled = !isFlagOn(ws, "enabled")
                client.saveWorkstation(
                    id = id,
                    devName = ws.str("devName"),
                    workstationIp = ws.str("workstationIp"),
                    channelCode = ws.str("channelCode").ifBlank { "*" },
                    callbackUrl = ws.str("callbackUrl"),
                    lineageEnabled = isFlagOn(ws, "lineageEnabled"),
                    enabled = nextEnabled,
                    remark = ws.str("remark")
                )
                refreshAllAsync()
            } catch (ex: Exception) {
                ApplicationManager.getApplication().invokeLater {
                    Messages.showErrorDialog(project, "切换本机工作站状态失败：${ex.message}", "CPES Companion")
                }
            }
        }
    }

    /**
     * 供票据透视卡片或 Console 右键调用：将 30 位票据包一键认领到本机工作站。
     */
    fun claimPackageToMe(packageNo: String, onCompleted: (() -> Unit)? = null) {
        val cleanPkg = packageNo.trim()
        if (!cleanPkg.matches(Regex("^\\d{30}$"))) {
            Messages.showWarningDialog(project, "票据包号必须为 30 位数字：$cleanPkg", "CPES Companion")
            return
        }
        ApplicationManager.getApplication().executeOnPooledThread {
            val client = SimulatorHttpClient.getInstance(project)
            try {
                val smart = client.fetchSmartRoutingSnapshot()
                syncMyWorkstationCache(smart)
                val wsId = myWorkstationId
                if (wsId == null) {
                    ApplicationManager.getApplication().invokeLater {
                        CpesToolWindowService.getInstance(project).activateToolWindow(1)
                        refreshAllAsync()
                        Messages.showWarningDialog(
                            project,
                            "请先在「联调控制台」登记本机工作站名片（回调地址），即可一键认领票据包 $cleanPkg 到本机。",
                            "CPES Companion"
                        )
                    }
                    return@executeOnPooledThread
                }
                val ch = CpesCompanionSettings.getInstance(project).effectiveChannelCode().ifBlank { "*" }
                client.claimBillPackage(
                    packageNo = cleanPkg,
                    channelCode = ch,
                    workstationId = wsId,
                    remark = "IDEA 插件一键认领 (${myWorkstationName})"
                )
                refreshAllAsync()
                ApplicationManager.getApplication().invokeLater {
                    onCompleted?.invoke()
                }
            } catch (ex: Exception) {
                ApplicationManager.getApplication().invokeLater {
                    Messages.showErrorDialog(project, "认领票据包 $cleanPkg 失败：${ex.message}", "CPES Companion")
                }
            }
        }
    }

    /**
     * 将任意下行任务重发到本机（若本机已登记工作站则走改派重发 reassign，否则走原地址重发 resend）。
     */
    fun replayDownlinkToMe(outboxId: Long, onDone: ((String) -> Unit)? = null) {
        ApplicationManager.getApplication().executeOnPooledThread {
            val client = SimulatorHttpClient.getInstance(project)
            try {
                if (myWorkstationId == null) {
                    runCatching { syncMyWorkstationCache(client.fetchSmartRoutingSnapshot()) }
                }
                val wsId = myWorkstationId
                val msg: String
                if (wsId != null && myWorkstationCallbackUrl.isNotBlank()) {
                    client.reassignDownlinkTask(
                        taskId = outboxId,
                        workstationId = wsId,
                        reason = "IDEA 插件重放到本机工作站 ($myWorkstationName)"
                    )
                    msg = "已改派重发下行 #$outboxId 到本机：$myWorkstationCallbackUrl"
                } else {
                    client.resendDownlinkTask(outboxId, "IDEA 插件人工重发")
                    msg = "已重新入队下行任务 #$outboxId（按原通道地址发送）"
                }
                refreshAllAsync()
                ApplicationManager.getApplication().invokeLater {
                    onDone?.invoke(msg)
                }
            } catch (ex: Exception) {
                ApplicationManager.getApplication().invokeLater {
                    Messages.showErrorDialog(project, "重放下行任务 #$outboxId 失败：${ex.message}", "CPES Companion")
                }
            }
        }
    }

    private fun syncMyWorkstationCache(smart: JsonObject) {
        detectedClientIp = smart.str("currentClientIp")
        val myWs = findMyWorkstation(smart)
        if (myWs != null) {
            myWorkstationId = myWs.get("id")?.asLong
            myWorkstationEnabled = isFlagOn(myWs, "enabled")
            myWorkstationName = myWs.str("devName")
            myWorkstationCallbackUrl = myWs.str("callbackUrl")
            onWorkstationStateChanged(myWorkstationEnabled, myWorkstationName.ifBlank { detectedClientIp })
        } else {
            myWorkstationId = null
            myWorkstationEnabled = false
            myWorkstationName = ""
            myWorkstationCallbackUrl = ""
            onWorkstationStateChanged(false, "")
        }
    }

    private fun findMyWorkstation(smart: JsonObject): JsonObject? {
        val ip = smart.str("currentClientIp")
        val arr = smart.getAsJsonArray("workstations") ?: return null
        var fallback: JsonObject? = null
        arr.forEach { elem ->
            if (!elem.isJsonObject) return@forEach
            val ws = elem.asJsonObject
            if (ip.isNotBlank() && ws.str("workstationIp").equals(ip, ignoreCase = true)) {
                if (isFlagOn(ws, "enabled")) return ws
                if (fallback == null) fallback = ws
            }
        }
        return fallback
    }

    private fun renderDashboard(
        smart: JsonObject,
        approvals: JsonArray,
        globalPolicy: JsonObject?,
        downlinks: JsonObject?
    ) {
        val routingCard = buildSmartRoutingCard(smart)
        val claimsCard = buildBillClaimsCard(smart)
        val approvalsCard = buildApprovalsCard(approvals, globalPolicy)
        val downlinksCard = buildDownlinksCard(downlinks)
        scrollPane.setViewportView(CpesUiKit.verticalCardStack(routingCard, claimsCard, approvalsCard, downlinksCard))
    }

    // ==================== 卡片 1：本机工作站智能分流 ====================

    private fun buildSmartRoutingCard(smart: JsonObject): RoundedCardPanel {
        val smartEnabled = smart.get("smartRoutingEnabled")?.asBoolean != false
        val ip = smart.str("currentClientIp").ifBlank { "未识别" }
        val myWs = findMyWorkstation(smart)
        val isActive = myWs != null && isFlagOn(myWs, "enabled")
        val stripe = when {
            !smartEnabled -> CpesUiKit.PillTone.WARNING.fg
            isActive -> CpesUiKit.PillTone.SUCCESS.fg
            else -> CpesUiKit.ACCENT
        }

        val defaultDevName = myWs?.str("devName").orEmpty().ifBlank { System.getProperty("user.name").orEmpty().ifBlank { "本机开发" } }
        val defaultChannel = myWs?.str("channelCode").orEmpty().ifBlank {
            CpesCompanionSettings.getInstance(project).effectiveChannelCode().ifBlank { "*" }
        }
        val defaultUrl = myWs?.str("callbackUrl").orEmpty().ifBlank {
            val host = if (ip != "未识别") ip else "127.0.0.1"
            "http://$host:8081/cpes/downlink"
        }

        val devNameField = JBTextField(defaultDevName, 10).apply { font = CpesUiKit.uiFont(-0.5f) }
        val channelField = JBTextField(defaultChannel, 7).apply { font = CpesUiKit.monoFont(-0.5f) }
        val callbackField = JBTextField(defaultUrl).apply { font = CpesUiKit.monoFont(-0.5f) }
        val lineageBox = JBCheckBox("启用血缘染色（本机发起的业务自动回推本机）", myWs == null || isFlagOn(myWs, "lineageEnabled")).apply {
            isOpaque = false
            font = CpesUiKit.uiFont(-0.5f)
            foreground = CpesUiKit.TEXT_PRIMARY
        }

        val saveAction: (Boolean) -> Unit = { targetEnabled ->
            val url = callbackField.text.trim()
            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
                Messages.showWarningDialog(project, "回调地址必须以 http:// 或 https:// 开头", "CPES Companion")
            } else {
                ApplicationManager.getApplication().executeOnPooledThread {
                    try {
                        SimulatorHttpClient.getInstance(project).saveWorkstation(
                            id = myWs?.get("id")?.asLong,
                            devName = devNameField.text.trim().ifBlank { "本机开发" },
                            workstationIp = if (ip == "未识别") "" else ip,
                            channelCode = channelField.text.trim().ifBlank { "*" },
                            callbackUrl = url,
                            lineageEnabled = lineageBox.isSelected,
                            enabled = targetEnabled,
                            remark = "由 CPES Companion IDEA 插件托管"
                        )
                        refreshAllAsync()
                    } catch (ex: Exception) {
                        ApplicationManager.getApplication().invokeLater {
                            Messages.showErrorDialog(project, "保存工作站名片失败：${ex.message}", "CPES Companion")
                        }
                    }
                }
            }
        }

        val statusPill = when {
            !smartEnabled -> StatusPill("仿真器总开关已关闭", CpesUiKit.PillTone.WARNING)
            isActive -> StatusPill("已接管本机回调", CpesUiKit.PillTone.SUCCESS)
            myWs != null -> StatusPill("已暂停接管", CpesUiKit.PillTone.NEUTRAL)
            else -> StatusPill("本机尚未登记", CpesUiKit.PillTone.INFO)
        }

        val body = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
        }
        val ipRow = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
            add(JBLabel("本机 IP：").apply {
                font = CpesUiKit.uiFont(-0.5f)
                foreground = CpesUiKit.TEXT_MUTED
            })
            add(CpesUiKit.copyableMono(ip))
            add(statusPill)
        }
        val row1 = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), JBUI.scale(2))).apply {
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
            add(JBLabel("名片:").apply { font = CpesUiKit.uiFont(-0.5f); foreground = CpesUiKit.TEXT_MUTED })
            add(devNameField)
            add(JBLabel("渠道:").apply { font = CpesUiKit.uiFont(-0.5f); foreground = CpesUiKit.TEXT_MUTED })
            add(channelField)
        }
        val row2 = JPanel(BorderLayout(JBUI.scale(6), 0)).apply {
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
            add(JBLabel("本机回调:").apply { font = CpesUiKit.uiFont(-0.5f); foreground = CpesUiKit.TEXT_MUTED }, BorderLayout.WEST)
            add(callbackField, BorderLayout.CENTER)
        }
        lineageBox.alignmentX = Component.LEFT_ALIGNMENT

        val btnRow = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
            if (isActive) {
                add(FlatIconButton("保存配置", AllIcons.Actions.MenuSaveall, primary = true) { saveAction(true) })
                add(FlatIconButton("暂停接管（下班释放）", AllIcons.Actions.Pause) { saveAction(false) })
            } else {
                add(FlatIconButton(
                    if (myWs == null) "一键登记并接管本机" else "立即恢复接管本机",
                    AllIcons.Actions.Execute,
                    primary = true
                ) { saveAction(true) })
            }
        }

        body.add(ipRow)
        body.add(Box.createVerticalStrut(JBUI.scale(4)))
        body.add(row1)
        body.add(Box.createVerticalStrut(JBUI.scale(4)))
        body.add(row2)
        body.add(Box.createVerticalStrut(JBUI.scale(4)))
        body.add(lineageBox)
        body.add(Box.createVerticalStrut(JBUI.scale(6)))
        body.add(btnRow)

        return RoundedCardPanel(accentStripeColor = stripe).apply {
            add(CpesUiKit.sectionHeader("本机工作站智能分流（V64/V65）", StatusPill("4 级决策链", CpesUiKit.PillTone.PRIMARY)), BorderLayout.NORTH)
            add(body, BorderLayout.CENTER)
        }
    }

    // ==================== 卡片 2：票据包一键认领 ====================

    private fun buildBillClaimsCard(smart: JsonObject): RoundedCardPanel {
        val claims = smart.getAsJsonArray("billClaims") ?: JsonArray()
        val pkgInput = JBTextField().apply {
            emptyText.text = "输入 30 位票据包号认领到本机"
            font = CpesUiKit.monoFont(-0.5f)
        }
        val claimBtn = FlatIconButton("认领", AllIcons.General.Add, primary = true) {
            claimPackageToMe(pkgInput.text.trim())
        }
        pkgInput.addActionListener { claimPackageToMe(pkgInput.text.trim()) }

        val inputRow = JPanel(BorderLayout(JBUI.scale(6), 0)).apply {
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
            add(pkgInput, BorderLayout.CENTER)
            add(claimBtn, BorderLayout.EAST)
        }

        val listPanel = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
        }
        if (claims.size() == 0) {
            listPanel.add(JBLabel("暂无生效中的票据包认领规则。").apply {
                font = CpesUiKit.uiFont(-0.5f)
                foreground = CpesUiKit.TEXT_MUTED
                border = JBUI.Borders.emptyTop(6)
            })
        } else {
            val limit = minOf(claims.size(), 8)
            for (i in 0 until limit) {
                val c = claims[i].asJsonObject
                val ruleId = c.get("id")?.asLong ?: continue
                val pkg = c.str("packageNo")
                val owner = c.str("workstationDevName").ifBlank { c.str("overrideEndpointUrl") }
                val isMine = myWorkstationId != null && c.get("workstationId")?.asLong == myWorkstationId

                val row = JPanel(BorderLayout(JBUI.scale(6), 0)).apply {
                    isOpaque = false
                    alignmentX = Component.LEFT_ALIGNMENT
                    border = BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(if (i == 0) 0 else 1, 0, 0, 0, CpesUiKit.TABLE_GRID),
                        JBUI.Borders.empty(5, 0)
                    )
                }
                val left = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(5), 0)).apply {
                    isOpaque = false
                    add(CpesUiKit.copyableMono(pkg))
                    add(StatusPill(owner.ifBlank { "-" }, if (isMine) CpesUiKit.PillTone.SUCCESS else CpesUiKit.PillTone.NEUTRAL))
                }
                val delBtn = FlatIconButton("释放", AllIcons.Actions.Cancel, "取消该票据包认领") {
                    ApplicationManager.getApplication().executeOnPooledThread {
                        runCatching { SimulatorHttpClient.getInstance(project).deleteSmartRoutingRule(ruleId) }
                        refreshAllAsync()
                    }
                }
                row.add(left, BorderLayout.CENTER)
                row.add(delBtn, BorderLayout.EAST)
                listPanel.add(row)
            }
        }

        val body = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            add(inputRow)
            add(Box.createVerticalStrut(JBUI.scale(4)))
            add(listPanel)
        }

        return RoundedCardPanel().apply {
            add(CpesUiKit.sectionHeader("票据包定向认领", StatusPill("${claims.size()} 条", CpesUiKit.PillTone.NEUTRAL)), BorderLayout.NORTH)
            add(body, BorderLayout.CENTER)
        }
    }

    // ==================== 卡片 3：待人工审批速批 + 全局自动应答开关 ====================

    private fun buildApprovalsCard(approvals: JsonArray, globalPolicy: JsonObject?): RoundedCardPanel {
        val autoRespond = globalPolicy?.get("autoRespond")?.asBoolean != false
        val toggleBtn = FlatIconButton(
            text = if (autoRespond) "自动应答: 开" else "自动应答: 关(人工)",
            icon = if (autoRespond) AllIcons.General.InspectionsOK else AllIcons.General.Warning,
            tooltip = "点击切换仿真器全局自动应答总开关"
        ) {
            ApplicationManager.getApplication().executeOnPooledThread {
                try {
                    SimulatorHttpClient.getInstance(project).setGlobalResponsePolicy(!autoRespond)
                    refreshAllAsync()
                } catch (ex: Exception) {
                    ApplicationManager.getApplication().invokeLater {
                        Messages.showErrorDialog(project, "切换全局自动应答失败：${ex.message}", "CPES Companion")
                    }
                }
            }
        }

        val body = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
        }

        if (approvals.size() == 0) {
            body.add(JBLabel("当前无待人工审批任务（所有业务已自动应答或处理完毕）。").apply {
                font = CpesUiKit.uiFont(-0.5f)
                foreground = CpesUiKit.TEXT_MUTED
            })
        } else {
            val limit = minOf(approvals.size(), 10)
            for (i in 0 until limit) {
                val item = approvals[i].asJsonObject
                val taskId = item.longCI("task_id") ?: continue
                val bizType = item.strCI("business_type")
                val msgCode = item.strCI("message_code")
                val pkg = item.strCI("package_no")
                val amount = item.strCI("face_amount")

                val row = JPanel(BorderLayout(JBUI.scale(6), 0)).apply {
                    isOpaque = false
                    alignmentX = Component.LEFT_ALIGNMENT
                    border = if (i < limit - 1) {
                        BorderFactory.createCompoundBorder(
                            BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.TABLE_GRID),
                            JBUI.Borders.empty(6, 0)
                        )
                    } else {
                        JBUI.Borders.empty(6, 0, 2, 0)
                    }
                }
                val info = JPanel().apply {
                    layout = BoxLayout(this, BoxLayout.Y_AXIS)
                    isOpaque = false
                    val topLine = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(5), 0)).apply {
                        isOpaque = false
                        alignmentX = Component.LEFT_ALIGNMENT
                        add(StatusPill("#$taskId", CpesUiKit.PillTone.WARNING))
                        add(StatusPill(msgCode.ifBlank { bizType }, CpesUiKit.PillTone.PRIMARY))
                        if (amount.isNotBlank()) {
                            add(JBLabel("¥ $amount").apply {
                                font = CpesUiKit.monoFont(-0.5f, bold = true)
                                foreground = CpesUiKit.ACCENT
                            })
                        }
                    }
                    add(topLine)
                    if (pkg.isNotBlank()) {
                        add(JBLabel("$bizType · $pkg").apply {
                            font = CpesUiKit.monoFont(-1.5f)
                            foreground = CpesUiKit.TEXT_MUTED
                            alignmentX = Component.LEFT_ALIGNMENT
                        })
                    }
                }
                val actions = JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(3), 0)).apply {
                    isOpaque = false
                    add(FlatIconButton("同意", AllIcons.Actions.Checked, "人工同意签收并触发下行", primary = true) {
                        decideApprovalAsync(taskId, true)
                    })
                    add(FlatIconButton("拒绝", AllIcons.Actions.Cancel, "人工拒绝签收并触发拒绝下行") {
                        decideApprovalAsync(taskId, false)
                    })
                }
                row.add(info, BorderLayout.CENTER)
                row.add(actions, BorderLayout.EAST)
                body.add(row)
            }
        }

        val headerRight = JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0)).apply {
            isOpaque = false
            if (approvals.size() > 0) {
                add(StatusPill("${approvals.size()} 条待办", CpesUiKit.PillTone.WARNING))
            }
            add(toggleBtn)
        }
        return RoundedCardPanel(
            accentStripeColor = if (approvals.size() > 0) CpesUiKit.PillTone.WARNING.fg else null
        ).apply {
            add(CpesUiKit.sectionHeader("待人工审批速批", headerRight), BorderLayout.NORTH)
            add(body, BorderLayout.CENTER)
        }
    }

    private fun decideApprovalAsync(taskId: Long, accepted: Boolean) {
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                SimulatorHttpClient.getInstance(project).decideApproval(
                    taskId = taskId,
                    accepted = accepted,
                    note = if (accepted) "IDEA 插件原地同意" else "IDEA 插件原地拒绝"
                )
                refreshAllAsync()
            } catch (ex: Exception) {
                ApplicationManager.getApplication().invokeLater {
                    Messages.showErrorDialog(project, "审批任务 #$taskId 失败：${ex.message}", "CPES Companion")
                }
            }
        }
    }

    // ==================== 卡片 4：近期下行与一键重放到本机 ====================

    private fun buildDownlinksCard(downlinksPage: JsonObject?): RoundedCardPanel {
        val items = downlinksPage?.getAsJsonArray("items") ?: JsonArray()
        val filterBtn = FlatIconButton(
            text = if (showFailedOnly) "仅看失败 ✓" else "筛选: 全部",
            icon = AllIcons.General.Filter
        ) {
            showFailedOnly = !showFailedOnly
            refreshAllAsync()
        }

        val model = object : DefaultTableModel(arrayOf("ID", "报文号", "状态", "路由命中 / 目标", "票号"), 0) {
            override fun isCellEditable(row: Int, column: Int): Boolean = false
        }
        val taskIds = ArrayList<Long>()
        val msgIds = ArrayList<String>()
        items.forEach { elem ->
            if (!elem.isJsonObject) return@forEach
            val d = elem.asJsonObject
            val id = d.get("id")?.asLong ?: return@forEach
            val code = d.str("messageCode")
            val status = d.str("sendStatus")
            val route = listOf(d.str("routeMatchType"), d.str("endpointUrl")).filter { it.isNotBlank() }.joinToString(" · ")
            val pkg = d.str("businessPackageNo")
            model.addRow(arrayOf("#$id", code, status, route.ifBlank { "-" }, pkg.ifBlank { "-" }))
            taskIds.add(id)
            msgIds.add(d.str("messageId"))
        }

        val table = JBTable(model).apply {
            selectionModel.selectionMode = ListSelectionModel.SINGLE_SELECTION
            CpesUiKit.styleTable(this)
            columnModel.getColumn(0).cellRenderer = CpesTextTableCellRenderer(mono = true, muted = true)
            columnModel.getColumn(1).cellRenderer = CpesTextTableCellRenderer(mono = true, bold = true)
            columnModel.getColumn(2).cellRenderer = CpesPillTableCellRenderer(CpesUiKit::toneForMessageStatus)
            columnModel.getColumn(3).cellRenderer = CpesTextTableCellRenderer(mono = true, muted = true)
            columnModel.getColumn(4).cellRenderer = CpesTextTableCellRenderer(mono = true)
            columnModel.getColumn(0).preferredWidth = JBUI.scale(52)
            columnModel.getColumn(1).preferredWidth = JBUI.scale(92)
            columnModel.getColumn(2).preferredWidth = JBUI.scale(76)
            columnModel.getColumn(3).preferredWidth = JBUI.scale(190)
            columnModel.getColumn(4).preferredWidth = JBUI.scale(150)
        }
        table.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.clickCount == 2) {
                    val row = table.selectedRow
                    if (row in msgIds.indices && msgIds[row].isNotBlank()) {
                        onOpenMessageByMsgId(msgIds[row])
                    }
                }
            }
        })

        val replayBtn = FlatIconButton("重放选中下行到本机断点", AllIcons.Actions.Rerun, primary = true) {
            val row = table.selectedRow
            if (row !in taskIds.indices) {
                Messages.showInfoMessage(project, "请先在下方列表选中一条下行任务。", "CPES Companion")
            } else {
                replayDownlinkToMe(taskIds[row]) { msg ->
                    Messages.showInfoMessage(project, msg, "CPES Companion")
                }
            }
        }
        val inspectBtn = FlatIconButton("透视因果链路", AllIcons.Actions.Find) {
            val row = table.selectedRow
            if (row in msgIds.indices && msgIds[row].isNotBlank()) {
                onOpenMessageByMsgId(msgIds[row])
            }
        }

        val tableScroll = JBScrollPane(table).apply {
            border = BorderFactory.createLineBorder(CpesUiKit.DIVIDER)
            preferredSize = Dimension(JBUI.scale(380), (minOf(maxOf(items.size(), 3), 7) * table.rowHeight + JBUI.scale(34)))
            viewport.background = CpesUiKit.SURFACE
        }
        val actionBar = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), JBUI.scale(4))).apply {
            isOpaque = false
            add(replayBtn)
            add(inspectBtn)
            add(JBLabel("双击行直接查看因果泳道与 XML").apply {
                font = CpesUiKit.uiFont(-1.5f)
                foreground = CpesUiKit.TEXT_MUTED
            })
        }

        val content = JPanel(BorderLayout(0, JBUI.scale(4))).apply {
            isOpaque = false
            add(actionBar, BorderLayout.NORTH)
            add(tableScroll, BorderLayout.CENTER)
        }
        return RoundedCardPanel().apply {
            add(CpesUiKit.sectionHeader("近期下行与断点重放", filterBtn), BorderLayout.NORTH)
            add(content, BorderLayout.CENTER)
        }
    }

    private fun renderLoading() {
        val card = RoundedCardPanel(accentStripeColor = CpesUiKit.PillTone.INFO.fg).apply {
            add(JBLabel("正在拉取本机工作站、人工待办与近期下行状态...").apply {
                foreground = CpesUiKit.TEXT_MUTED
            }, BorderLayout.CENTER)
        }
        scrollPane.setViewportView(CpesUiKit.verticalCardStack(card))
    }

    private fun renderError(message: String) {
        val card = RoundedCardPanel(accentStripeColor = CpesUiKit.PillTone.DANGER.fg).apply {
            add(JBLabel("加载联调控制台失败：$message").apply {
                foreground = CpesUiKit.PillTone.DANGER.fg
            }, BorderLayout.CENTER)
        }
        scrollPane.setViewportView(CpesUiKit.verticalCardStack(card))
    }

    private fun isFlagOn(obj: JsonObject, key: String): Boolean {
        val elem = obj.get(key) ?: return false
        if (elem.isJsonNull) return false
        return runCatching { elem.asBoolean }.getOrNull()
            ?: (runCatching { elem.asInt }.getOrDefault(0) == 1)
    }

    private fun JsonObject.str(key: String): String =
        get(key)?.takeIf { !it.isJsonNull }?.asString.orEmpty()

    private fun JsonObject.strCI(key: String): String {
        val exact = get(key)
        if (exact != null && !exact.isJsonNull) return exact.asString
        val matched = entrySet().firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
        return if (matched != null && !matched.isJsonNull) matched.asString else ""
    }

    private fun JsonObject.longCI(key: String): Long? =
        strCI(key).toLongOrNull()
}
