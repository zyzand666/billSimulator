package com.finance.cpes.companion.toolwindow

import com.finance.cpes.companion.client.SimulatorHttpClient
import com.finance.cpes.companion.ui.CpesCodeViewer
import com.finance.cpes.companion.ui.CpesPillTableCellRenderer
import com.finance.cpes.companion.ui.CpesTextTableCellRenderer
import com.finance.cpes.companion.ui.CpesUiKit
import com.finance.cpes.companion.ui.FlatIconButton
import com.finance.cpes.companion.ui.RoundedCardPanel
import com.finance.cpes.companion.ui.StatusPill
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.components.JBTabbedPane
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Component
import java.awt.FlowLayout
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.JPanel
import javax.swing.ListSelectionModel
import javax.swing.SwingConstants
import javax.swing.table.DefaultTableModel

/**
 * 实时透视 — 票据主从联动面板（Master-Detail，符合 CPES IDEA 插件 UI 规范）：
 * - 上半区：该 30 位票据包号下全部子票的原生美化表格（状态胶囊 + 等宽金额右对齐 + 一键复制包号）；
 * - 下半区：抗锯齿圆角卡片详情（全原生 Swing，彻底取代 HTML 3.2）+ 关联报文链 + 原生 JSON 语法高亮查看器。
 */
class CpesBillMasterDetailPanel(
    private val project: Project,
    private val onSelectionChanged: (packageNo: String, startNo: String, endNo: String, copyText: String) -> Unit,
    private val onOpenMessageByMsgId: (msgId: String) -> Unit,
    private val onClaimPackageToMe: (packageNo: String, onDone: () -> Unit) -> Unit
) : JPanel(BorderLayout()), Disposable {

    private val headerMetaPanel = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), JBUI.scale(4))).apply {
        background = CpesUiKit.TABLE_HEADER_BG
        border = BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.DIVIDER)
    }

    private val subBillsModel = object : DefaultTableModel(
        arrayOf("ID", "子票区间", "金额 (元)", "票据状态", "流通标志", "当前持票人"), 0
    ) {
        override fun isCellEditable(row: Int, column: Int): Boolean = false
    }
    private val subBillsTable = JBTable(subBillsModel).apply {
        selectionModel.selectionMode = ListSelectionModel.SINGLE_SELECTION
        autoCreateRowSorter = false
        CpesUiKit.styleTable(this)
    }

    private val detailTabs = JBTabbedPane().apply {
        tabComponentInsets = JBUI.emptyInsets()
    }
    private val detailCardScroll = JBScrollPane().apply {
        border = JBUI.Borders.empty()
        viewport.background = CpesUiKit.CANVAS
        verticalScrollBar.unitIncrement = JBUI.scale(16)
    }
    private val convModel = object : DefaultTableModel(
        arrayOf("时间", "报文号", "方向", "状态", "MsgId"), 0
    ) {
        override fun isCellEditable(row: Int, column: Int): Boolean = false
    }
    private val convTable = JBTable(convModel).apply {
        selectionModel.selectionMode = ListSelectionModel.SINGLE_SELECTION
        CpesUiKit.styleTable(this)
    }
    private val rawJsonViewer = CpesCodeViewer(project, "票据原始 JSON")

    private var currentPackageNo: String = ""
    private var subBills: List<JsonObject> = emptyList()
    private var conversationMsgIds: List<String> = emptyList()
    private val detailLoadSeq = AtomicInteger(0)

    init {
        Disposer.register(this, rawJsonViewer)
        background = CpesUiKit.CANVAS

        configureSubBillRenderers()
        configureConvRenderers()

        subBillsTable.selectionModel.addListSelectionListener { e ->
            if (!e.valueIsAdjusting) {
                val row = subBillsTable.selectedRow
                if (row in subBills.indices) {
                    loadSelectedSubBill(subBills[row])
                }
            }
        }

        convTable.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.clickCount == 2) {
                    val row = convTable.selectedRow
                    if (row in conversationMsgIds.indices) {
                        val msgId = conversationMsgIds[row]
                        if (msgId.isNotBlank()) {
                            onOpenMessageByMsgId(msgId)
                        }
                    }
                }
            }
        })

        val subBillsScroll = JBScrollPane(subBillsTable).apply {
            border = JBUI.Borders.empty()
            viewport.background = CpesUiKit.SURFACE
        }
        val masterPanel = JPanel(BorderLayout()).apply {
            background = CpesUiKit.SURFACE
            add(headerMetaPanel, BorderLayout.NORTH)
            add(subBillsScroll, BorderLayout.CENTER)
        }

        val convWrapper = JPanel(BorderLayout()).apply {
            background = CpesUiKit.SURFACE
            val tip = JBLabel("双击任意一条关联报文，直接透视其 191B 报头与语法高亮 XML", AllIcons.General.Information, SwingConstants.LEFT).apply {
                font = CpesUiKit.uiFont(-1f)
                foreground = CpesUiKit.TEXT_MUTED
                border = BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.DIVIDER),
                    JBUI.Borders.empty(5, 8)
                )
            }
            val convScroll = JBScrollPane(convTable).apply {
                border = JBUI.Borders.empty()
                viewport.background = CpesUiKit.SURFACE
            }
            add(tip, BorderLayout.NORTH)
            add(convScroll, BorderLayout.CENTER)
        }

        detailTabs.addTab("票据详情", AllIcons.Actions.Preview, detailCardScroll)
        detailTabs.addTab("关联报文链", AllIcons.Nodes.PpLib, convWrapper)
        detailTabs.addTab("原始 JSON", AllIcons.FileTypes.Json, rawJsonViewer)

        val splitter = OnePixelSplitter(true, 0.34f).apply {
            firstComponent = masterPanel
            secondComponent = detailTabs
            dividerPositionStrategy = com.intellij.openapi.ui.Splitter.DividerPositionStrategy.KEEP_FIRST_SIZE
        }
        add(splitter, BorderLayout.CENTER)
    }

    override fun dispose() {}

    fun showBillPackage(packageNo: String, items: List<JsonObject>, subrangeHint: String?) {
        currentPackageNo = packageNo
        subBills = items
        subBillsModel.rowCount = 0

        headerMetaPanel.removeAll()
        headerMetaPanel.add(StatusPill("票据包", CpesUiKit.PillTone.PRIMARY))
        headerMetaPanel.add(CpesUiKit.copyableMono(packageNo))
        headerMetaPanel.add(StatusPill("共 ${items.size} 张子票", CpesUiKit.PillTone.NEUTRAL))
        val claimStatusPill = StatusPill("未认领", CpesUiKit.PillTone.NEUTRAL)
        headerMetaPanel.add(claimStatusPill)
        headerMetaPanel.add(FlatIconButton("认领到本机", AllIcons.General.Add, "将本票据包后续下行定向路由到我本机断点", primary = true) {
            onClaimPackageToMe(packageNo) {
                refreshClaimBadge(packageNo, claimStatusPill)
            }
        })
        headerMetaPanel.revalidate()
        headerMetaPanel.repaint()
        refreshClaimBadge(packageNo, claimStatusPill)

        var targetRow = 0
        val normalizedHint = subrangeHint?.replace(",", "~")?.trim().orEmpty()
        items.forEachIndexed { idx, b ->
            val id = b.str("id")
            val startNo = b.str("rangeStartNo").ifBlank { b.str("subrangeStart") }
            val endNo = b.str("rangeEndNo").ifBlank { b.str("subrangeEnd") }
            val range = if (startNo.isNotBlank() && endNo.isNotBlank()) "$startNo ~ $endNo" else "-"
            val amount = b.str("faceAmount").ifBlank { b.str("billAmount") }
            val status = b.str("billStatus")
            val circ = b.str("circulationFlag")
            val holder = b.str("currentHolderName").ifBlank { b.str("holderName") }

            subBillsModel.addRow(arrayOf("#$id", range, amount, status, circ, holder))
            if (normalizedHint.isNotEmpty() && "$startNo~$endNo".contains(normalizedHint)) {
                targetRow = idx
            }
        }
        configureSubBillColumnWidths()

        if (items.isNotEmpty()) {
            subBillsTable.setRowSelectionInterval(targetRow, targetRow)
            loadSelectedSubBill(items[targetRow])
        } else {
            val emptyCard = RoundedCardPanel().apply {
                add(JBLabel("未查询到票据包号 $packageNo 的子票记录。").apply {
                    foreground = CpesUiKit.TEXT_MUTED
                }, BorderLayout.CENTER)
            }
            detailCardScroll.setViewportView(CpesUiKit.verticalCardStack(emptyCard))
            rawJsonViewer.clear()
            convModel.rowCount = 0
        }
    }

    private fun refreshClaimBadge(packageNo: String, pill: StatusPill) {
        ApplicationManager.getApplication().executeOnPooledThread {
            val claimsResp = runCatching { SimulatorHttpClient.getInstance(project).findBillClaims(packageNo) }.getOrNull()
            val claims = claimsResp?.getAsJsonArray("claims")
            val active = claims?.firstOrNull { it.isJsonObject }?.asJsonObject
            ApplicationManager.getApplication().invokeLater {
                if (project.isDisposed || currentPackageNo != packageNo) return@invokeLater
                if (active != null) {
                    val owner = active.str("workstationDevName").ifBlank { active.str("overrideEndpointUrl") }
                    pill.updateStyle(
                        "已认领: ${owner.ifBlank { "定向路由" }}",
                        CpesUiKit.PillTone.SUCCESS.bg,
                        CpesUiKit.PillTone.SUCCESS.fg,
                        CpesUiKit.PillTone.SUCCESS.border
                    )
                } else {
                    pill.updateStyle(
                        "未认领",
                        CpesUiKit.PillTone.NEUTRAL.bg,
                        CpesUiKit.PillTone.NEUTRAL.fg,
                        CpesUiKit.PillTone.NEUTRAL.border
                    )
                }
            }
        }
    }

    private fun configureSubBillRenderers() {
        val cm = subBillsTable.columnModel
        if (cm.columnCount >= 6) {
            cm.getColumn(0).cellRenderer = CpesTextTableCellRenderer(mono = true, muted = true)
            cm.getColumn(1).cellRenderer = CpesTextTableCellRenderer(mono = true)
            cm.getColumn(2).cellRenderer = CpesTextTableCellRenderer(mono = true, bold = true, align = SwingConstants.RIGHT)
            cm.getColumn(3).cellRenderer = CpesPillTableCellRenderer(CpesUiKit::toneForBillStatus)
            cm.getColumn(4).cellRenderer = CpesPillTableCellRenderer(CpesUiKit::toneForCirculationFlag)
            cm.getColumn(5).cellRenderer = CpesTextTableCellRenderer()
        }
    }

    private fun configureConvRenderers() {
        val cm = convTable.columnModel
        if (cm.columnCount >= 5) {
            cm.getColumn(0).cellRenderer = CpesTextTableCellRenderer(mono = true, muted = true)
            cm.getColumn(1).cellRenderer = CpesTextTableCellRenderer(mono = true, bold = true)
            cm.getColumn(2).cellRenderer = CpesPillTableCellRenderer(CpesUiKit::toneForDirection) { dir ->
                when (dir.uppercase()) {
                    "U" -> "上行 U"
                    "D" -> "下行 D"
                    else -> dir
                }
            }
            cm.getColumn(3).cellRenderer = CpesPillTableCellRenderer(CpesUiKit::toneForMessageStatus)
            cm.getColumn(4).cellRenderer = CpesTextTableCellRenderer(mono = true)
        }
    }

    private fun configureSubBillColumnWidths() {
        val cm = subBillsTable.columnModel
        if (cm.columnCount >= 6) {
            cm.getColumn(0).preferredWidth = JBUI.scale(52)
            cm.getColumn(0).maxWidth = JBUI.scale(72)
            cm.getColumn(1).preferredWidth = JBUI.scale(130)
            cm.getColumn(2).preferredWidth = JBUI.scale(88)
            cm.getColumn(3).preferredWidth = JBUI.scale(76)
            cm.getColumn(4).preferredWidth = JBUI.scale(84)
            cm.getColumn(5).preferredWidth = JBUI.scale(160)
        }
    }

    private fun loadSelectedSubBill(summaryObj: JsonObject) {
        val id = summaryObj.get("id")?.asLong
        val startNo = summaryObj.str("rangeStartNo").ifBlank { summaryObj.str("subrangeStart") }
        val endNo = summaryObj.str("rangeEndNo").ifBlank { summaryObj.str("subrangeEnd") }
        onSelectionChanged(currentPackageNo, startNo, endNo, currentPackageNo)

        // 先用列表行数据秒渲染圆角卡片，零白屏等待
        setBillDetailView(summaryObj)
        rawJsonViewer.setCode(prettyJson(summaryObj), CpesCodeViewer.Language.JSON, "票据 #$id 原始 JSON")

        if (id == null) return
        val seq = detailLoadSeq.incrementAndGet()
        ApplicationManager.getApplication().executeOnPooledThread {
            val client = SimulatorHttpClient.getInstance(project)
            val detail = runCatching { client.fetchBillDetail(id) }.getOrNull() ?: summaryObj
            val conv = runCatching { client.fetchBillConversation(id) }.getOrDefault(JsonArray())
            ApplicationManager.getApplication().invokeLater {
                if (project.isDisposed || seq != detailLoadSeq.get()) return@invokeLater
                setBillDetailView(detail)
                rawJsonViewer.setCode(prettyJson(detail), CpesCodeViewer.Language.JSON, "票据 #$id 原始 JSON")
                renderConversationTable(conv)
            }
        }
    }

    private fun setBillDetailView(b: JsonObject) {
        detailCardScroll.setViewportView(buildBillCards(b))
        detailCardScroll.verticalScrollBar.value = 0
    }

    private fun renderConversationTable(conv: JsonArray) {
        convModel.rowCount = 0
        val ids = ArrayList<String>()
        conv.forEach { elem ->
            if (!elem.isJsonObject) return@forEach
            val m = elem.asJsonObject
            val time = m.str("receivedAt").ifBlank { m.str("createdAt") }.replace('T', ' ').take(19)
            val code = m.str("messageCode")
            val dir = m.str("direction")
            val status = m.str("processingStatus")
            val msgId = m.str("messageId")
            convModel.addRow(arrayOf(time, code, dir, status, msgId))
            ids.add(msgId)
        }
        conversationMsgIds = ids
        detailTabs.setTitleAt(1, "关联报文链 (${ids.size})")
        val cm = convTable.columnModel
        if (cm.columnCount >= 5) {
            cm.getColumn(0).preferredWidth = JBUI.scale(136)
            cm.getColumn(1).preferredWidth = JBUI.scale(96)
            cm.getColumn(2).preferredWidth = JBUI.scale(68)
            cm.getColumn(3).preferredWidth = JBUI.scale(92)
            cm.getColumn(4).preferredWidth = JBUI.scale(235)
        }
    }

    private fun buildBillCards(b: JsonObject): JPanel {
        val id = b.str("id")
        val pkg = b.str("packageNo")
        val startNo = b.str("rangeStartNo").ifBlank { b.str("subrangeStart") }
        val endNo = b.str("rangeEndNo").ifBlank { b.str("subrangeEnd") }
        val parentStart = b.str("parentRangeStartNo")
        val parentEnd = b.str("parentRangeEndNo")
        val amount = b.str("faceAmount").ifBlank { b.str("billAmount") }
        val billType = b.str("billType")
        val billTypeLabel = when (billType) {
            "AC01" -> "AC01 银票/财票"
            "AC02" -> "AC02 商业承兑汇票"
            else -> billType
        }
        val media = b.str("mediaCode").ifBlank { "ME02" }
        val transferMark = b.str("transferabilityMark")
        val transferLabel = if (transferMark == "EM01") "不可转让 (EM01)" else "可再转让 (EM00)"
        val splitLabel = if (b.str("splitFlag") == "1") "可拆包" else "不可拆包"
        val frozen = b.str("frozenFlag") == "1"
        val stopPay = b.str("stopPaymentFlag") == "1"
        val overdue = b.str("overdueFlag") == "1"
        val settled = b.str("settledFlag") == "1"
        val risk = b.str("riskStatus").ifBlank { "RS00" }
        val hasAlert = frozen || stopPay || overdue || (risk != "RS00" && risk.isNotBlank())

        // 1) Hero 概览卡（金额 + 状态胶囊）
        val heroStripe = if (hasAlert) CpesUiKit.PillTone.DANGER.fg
        else if (settled) CpesUiKit.PillTone.SUCCESS.fg
        else CpesUiKit.ACCENT

        val heroBody = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
        }
        val amountRow = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0)).apply {
            isOpaque = false
            alignmentX = Component.LEFT_ALIGNMENT
            add(JBLabel("¥ ${amount.ifBlank { "0.00" }}").apply {
                font = CpesUiKit.monoFont(5f, bold = true)
                foreground = CpesUiKit.ACCENT
            })
            if (id.isNotBlank()) {
                add(StatusPill("子票 #$id", CpesUiKit.PillTone.NEUTRAL))
            }
            if (startNo.isNotBlank() && endNo.isNotBlank()) {
                add(StatusPill("$startNo ~ $endNo", CpesUiKit.PillTone.PRIMARY))
            }
        }
        val pills = ArrayList<StatusPill>()
        b.str("billStatus").takeIf { it.isNotBlank() }?.let {
            pills.add(StatusPill(it, CpesUiKit.toneForBillStatus(it)))
        }
        b.str("circulationFlag").takeIf { it.isNotBlank() }?.let {
            pills.add(StatusPill(it, CpesUiKit.toneForCirculationFlag(it)))
        }
        if (billTypeLabel.isNotBlank()) {
            pills.add(StatusPill(billTypeLabel, CpesUiKit.PillTone.PRIMARY))
        }
        pills.add(StatusPill(splitLabel, if (b.str("splitFlag") == "1") CpesUiKit.PillTone.NEUTRAL else CpesUiKit.PillTone.WARNING))
        if (transferMark == "EM01") pills.add(StatusPill("不得转让 EM01", CpesUiKit.PillTone.WARNING))
        if (frozen) pills.add(StatusPill("司法冻结", CpesUiKit.PillTone.DANGER))
        if (stopPay) pills.add(StatusPill("已止付", CpesUiKit.PillTone.DANGER))
        if (overdue) pills.add(StatusPill("已逾期", CpesUiKit.PillTone.DANGER))
        if (settled) pills.add(StatusPill("已结清", CpesUiKit.PillTone.SUCCESS))
        if (risk != "RS00" && risk.isNotBlank()) pills.add(StatusPill("风险 $risk", CpesUiKit.PillTone.DANGER))

        val pillRow = CpesUiKit.pillWrapPanel(*pills.toTypedArray()).apply {
            alignmentX = Component.LEFT_ALIGNMENT
        }
        heroBody.add(amountRow)
        heroBody.add(Box.createVerticalStrut(JBUI.scale(6)))
        heroBody.add(pillRow)
        val heroCard = RoundedCardPanel(accentStripeColor = heroStripe).apply {
            add(heroBody, BorderLayout.CENTER)
        }

        // 2) 票面核心要素卡
        val kv = CpesUiKit.keyValueGrid()
        kv.addFullRow("票据包号", CpesUiKit.copyableMono(pkg))
        val rangeDisplay = if (startNo.isNotBlank() && endNo.isNotBlank()) "$startNo ~ $endNo" else "-"
        val parentSuffix = if (b.str("parentBillId").isNotBlank()) {
            "  (拆自父票 #${b.str("parentBillId")}，原剩余 $parentStart~$parentEnd)"
        } else ""
        val rangePanel = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
            isOpaque = false
            add(CpesUiKit.copyableMono(if (startNo.isNotBlank() && endNo.isNotBlank()) "$startNo,$endNo" else "", rangeDisplay))
            if (parentSuffix.isNotBlank()) {
                add(JBLabel(parentSuffix).apply {
                    font = CpesUiKit.uiFont(-1f)
                    foreground = CpesUiKit.TEXT_MUTED
                })
            }
        }
        kv.addFullRow("子票区间", rangePanel)
        kv.addPairRow("出票日期", b.str("issueDate"), "到期日期", b.str("dueDate"), boldValues = true)
        kv.addPairRow("票据介质", "$media 电票", "转让限制", transferLabel)
        kv.addPairRow("标准金额", "${b.str("standardAmount").ifBlank { "0.01" }} 元", "更新时间", b.str("updatedAt").replace('T', ' ').take(19))

        val coreCard = RoundedCardPanel().apply {
            add(CpesUiKit.sectionHeader("票面核心要素"), BorderLayout.NORTH)
            add(kv, BorderLayout.CENTER)
        }

        // 3) 参与主体与权属卡
        val partyList = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
        }
        val parties = listOf(
            PartyRowData("当前持票人", b.str("currentHolderName").ifBlank { b.str("holderName") }, b.str("currentHolderChannelCode"), b.str("currentHolderParticipantCode"), true),
            PartyRowData("出票人", b.str("drawerName"), b.str("drawerChannelCode"), b.str("drawerParticipantCode"), false),
            PartyRowData("承兑人", b.str("acceptorName"), b.str("acceptorChannelCode"), b.str("acceptorParticipantCode"), false),
            PartyRowData("收款人", b.str("payeeName"), b.str("payeeChannelCode"), b.str("payeeParticipantCode"), false)
        )
        parties.forEachIndexed { idx, p ->
            val row = buildPartyRow(p, addBottomDivider = idx < parties.lastIndex)
            row.alignmentX = Component.LEFT_ALIGNMENT
            partyList.add(row)
        }
        val partyCard = RoundedCardPanel().apply {
            add(CpesUiKit.sectionHeader("参与主体与权属"), BorderLayout.NORTH)
            add(partyList, BorderLayout.CENTER)
        }

        return CpesUiKit.verticalCardStack(heroCard, coreCard, partyCard)
    }

    private data class PartyRowData(
        val role: String,
        val name: String,
        val channel: String,
        val participant: String,
        val highlight: Boolean
    )

    private fun buildPartyRow(p: PartyRowData, addBottomDivider: Boolean): JPanel {
        val row = JPanel(BorderLayout(JBUI.scale(8), 0)).apply {
            isOpaque = false
            border = if (addBottomDivider) {
                BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.TABLE_GRID),
                    JBUI.Borders.empty(6, 0)
                )
            } else {
                JBUI.Borders.empty(6, 0, 2, 0)
            }
        }
        val rolePill = StatusPill(
            p.role,
            if (p.highlight) CpesUiKit.PillTone.PRIMARY else CpesUiKit.PillTone.NEUTRAL
        ).apply {
            preferredSize = java.awt.Dimension(JBUI.scale(74), preferredSize.height)
        }
        val infoPanel = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            add(JBLabel(p.name.ifBlank { "-" }).apply {
                font = CpesUiKit.uiFont(-0.5f, bold = p.highlight)
                foreground = CpesUiKit.TEXT_PRIMARY
                alignmentX = Component.LEFT_ALIGNMENT
            })
            val metaParts = listOfNotNull(
                p.channel.takeIf { it.isNotBlank() }?.let { "渠道 $it" },
                p.participant.takeIf { it.isNotBlank() }?.let { "机构 $it" }
            )
            if (metaParts.isNotEmpty()) {
                add(JBLabel(metaParts.joinToString("  ·  ")).apply {
                    font = CpesUiKit.monoFont(-1.5f)
                    foreground = CpesUiKit.TEXT_MUTED
                    alignmentX = Component.LEFT_ALIGNMENT
                })
            }
        }
        val leftWrap = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
            isOpaque = false
            add(rolePill)
        }
        row.add(leftWrap, BorderLayout.WEST)
        row.add(infoPanel, BorderLayout.CENTER)
        return row
    }

    private fun prettyJson(obj: JsonObject): String =
        GsonBuilder().setPrettyPrinting().create().toJson(obj)

    private fun JsonObject.str(key: String): String =
        get(key)?.takeIf { !it.isJsonNull }?.asString.orEmpty()
}
