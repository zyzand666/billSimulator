package com.finance.cpes.companion.ui

import com.intellij.icons.AllIcons
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.ui.JBColor
import com.intellij.ui.components.JBLabel
import com.intellij.ui.table.JBTable
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Cursor
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Insets
import java.awt.RenderingHints
import java.awt.datatransfer.StringSelection
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.geom.RoundRectangle2D
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.Icon
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel
import javax.swing.JTable
import javax.swing.SwingConstants
import javax.swing.Timer
import javax.swing.table.DefaultTableCellRenderer
import javax.swing.table.TableCellRenderer

/**
 * CPES Companion 统一 UI 规范组件库（对齐 IntelliJ New UI，兼容 IDEA 2022.1 ~ 2026.x）。
 *
 * 规范要点：
 * 1. 所有色彩必须使用 [JBColor] 双色对，严禁单色硬编码；
 * 2. 详情展示一律使用抗锯齿圆角卡片 [RoundedCardPanel] + [StatusPill] + 结构化网格，禁用 JEditorPane 拼古董 HTML；
 * 3. 代码/报文区一律使用 [CpesCodeViewer]（IDEA 原生语法高亮只读编辑器），禁用裸 JTextArea；
 * 4. 分割线统一使用 OnePixelSplitter，工具按钮统一使用扁平 [FlatIconButton] + 矢量图标。
 */
object CpesUiKit {
    // ==================== 主题自适应色彩令牌 ====================

    /** 工具窗底层画布色（略深于卡片，制造柔和层次感） */
    val CANVAS: Color = JBColor(Color(0xF5F7FA), Color(0x1E1F22))

    /** 卡片浮层表面色 */
    val SURFACE: Color = JBColor(Color(0xFFFFFF), Color(0x2B2D30))

    /** 卡片/区块细边框 */
    val CARD_BORDER: Color = JBColor(Color(0xDFE5EE), Color(0x393B40))

    /** 工具栏与区块 1px 分隔线 */
    val DIVIDER: Color = JBColor(Color(0xE2E8F0), Color(0x36383D))

    /** 表格细网格线 */
    val TABLE_GRID: Color = JBColor(Color(0xEDF1F7), Color(0x323438))

    /** 表格斑马纹 */
    val TABLE_STRIPE: Color = JBColor(Color(0xF8FAFD), Color(0x26282B))

    /** 表格表头背景 */
    val TABLE_HEADER_BG: Color = JBColor(Color(0xF1F5F9), Color(0x25272A))

    /** 主文本 */
    val TEXT_PRIMARY: Color = JBColor(Color(0x1E293B), Color(0xDFE1E5))

    /** 次级/辅助说明文本（浅色与深色均保证 >= 4.5:1 对比度） */
    val TEXT_MUTED: Color = JBColor(Color(0x5F7285), Color(0x8C95A6))

    /** 品牌主强调色（海湾蓝） */
    val ACCENT: Color = JBColor(Color(0x1E5AA8), Color(0x589DF6))

    /** 扁平按钮悬停底色 */
    val HOVER_BG: Color = JBColor(Color(0xE8EEF6), Color(0x393D43))

    /** 扁平按钮按下底色 */
    val PRESS_BG: Color = JBColor(Color(0xDCE6F3), Color(0x434850))

    enum class PillTone(val bg: Color, val fg: Color, val border: Color) {
        PRIMARY(
            JBColor(Color(0xE7F0FC), Color(0x21334A)),
            JBColor(Color(0x1E5AA8), Color(0x8AC4FF)),
            JBColor(Color(0xC5DDF9), Color(0x2F4B6E))
        ),
        SUCCESS(
            JBColor(Color(0xE7F6EC), Color(0x1D3829)),
            JBColor(Color(0x157347), Color(0x6EE7B7)),
            JBColor(Color(0xBCE5CA), Color(0x2A553E))
        ),
        WARNING(
            JBColor(Color(0xFEF3E2), Color(0x3F2E18)),
            JBColor(Color(0xB45309), Color(0xFCD34D)),
            JBColor(Color(0xF8D7A4), Color(0x634721))
        ),
        DANGER(
            JBColor(Color(0xFCE8E6), Color(0x442326)),
            JBColor(Color(0xB42318), Color(0xFCA5A5)),
            JBColor(Color(0xF5C2BD), Color(0x6B3238))
        ),
        INFO(
            JBColor(Color(0xE8F5F3), Color(0x1A3835)),
            JBColor(Color(0x0F766E), Color(0x5EEAD4)),
            JBColor(Color(0xBCE3DE), Color(0x285752))
        ),
        NEUTRAL(
            JBColor(Color(0xEFF3F8), Color(0x31343A)),
            JBColor(Color(0x475569), Color(0xB4BDCB)),
            JBColor(Color(0xD7E0EB), Color(0x454952))
        )
    }

    // ==================== 字体工具 ====================

    fun uiFont(sizeOffset: Float = 0f, bold: Boolean = false): Font {
        val base = UIUtil.getLabelFont()
        val style = if (bold) Font.BOLD else Font.PLAIN
        return base.deriveFont(style, (base.size2D + sizeOffset).coerceAtLeast(11f))
    }

    fun monoFont(sizeOffset: Float = 0f, bold: Boolean = false): Font {
        val baseSize = (UIUtil.getLabelFont().size2D + sizeOffset).coerceAtLeast(11f)
        val style = if (bold) Font.BOLD else Font.PLAIN
        return Font(Font.MONOSPACED, style, baseSize.toInt())
    }

    // ==================== 语义环境色（与 Web 端 environmentBadge.js 同源） ====================

    private val STANDARD_ENV_HUES = mapOf(
        "DEV" to 210,
        "ST" to 150,
        "UAT" to 38,
        "REPRD" to 355,
        "PRD" to 355,
        "PROD" to 355,
        "SIT" to 168
    )

    fun resolveEnvironmentHue(name: String): Int {
        val clean = name.trim().ifBlank { "DEV" }.uppercase()
        STANDARD_ENV_HUES[clean]?.let { return it }
        var hash = 0x811c9dc5.toInt()
        for (ch in clean) {
            hash = hash xor ch.code
            hash *= 0x01000193
        }
        return ((hash.toLong() and 0xFFFFFFFFL) % 360L).toInt()
    }

    fun environmentColors(name: String): Triple<Color, Color, Color> {
        val hue = resolveEnvironmentHue(name) / 360f
        val bg = JBColor(
            hslToColor(hue, 0.72f, 0.94f),
            hslToColor(hue, 0.48f, 0.22f)
        )
        val border = JBColor(
            hslToColor(hue, 0.56f, 0.78f),
            hslToColor(hue, 0.45f, 0.42f)
        )
        val fg = JBColor(
            hslToColor(hue, 0.68f, 0.30f),
            hslToColor(hue, 0.85f, 0.84f)
        )
        return Triple(bg, fg, border)
    }

    private fun hslToColor(h: Float, s: Float, l: Float): Color {
        val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
        val p = 2f * l - q
        val r = hue2rgb(p, q, h + 1f / 3f)
        val g = hue2rgb(p, q, h)
        val b = hue2rgb(p, q, h - 1f / 3f)
        return Color(
            (r * 255).toInt().coerceIn(0, 255),
            (g * 255).toInt().coerceIn(0, 255),
            (b * 255).toInt().coerceIn(0, 255)
        )
    }

    private fun hue2rgb(p: Float, q: Float, tIn: Float): Float {
        var t = tIn
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 1f / 2f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }

    // ==================== 通用组件工厂 ====================

    fun sectionHeader(title: String, trailing: JComponent? = null): JPanel {
        return JPanel(BorderLayout(JBUI.scale(6), 0)).apply {
            isOpaque = false
            border = JBUI.Borders.emptyBottom(6)
            val label = JBLabel(title).apply {
                font = uiFont(0f, bold = true)
                foreground = ACCENT
            }
            add(label, BorderLayout.WEST)
            if (trailing != null) {
                add(trailing, BorderLayout.EAST)
            }
        }
    }

    fun verticalCardStack(vararg cards: JComponent): JPanel {
        val stack = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            background = CANVAS
            isOpaque = true
            border = JBUI.Borders.empty(8, 10, 10, 10)
        }
        cards.forEachIndexed { idx, card ->
            card.alignmentX = Component.LEFT_ALIGNMENT
            stack.add(card)
            if (idx < cards.lastIndex) {
                stack.add(Box.createVerticalStrut(JBUI.scale(8)))
            }
        }
        // 外包一层 BorderLayout.NORTH，保证卡片按自然高度紧贴顶部，不被滚动容器拉长变形
        return JPanel(BorderLayout()).apply {
            background = CANVAS
            isOpaque = true
            add(stack, BorderLayout.NORTH)
        }
    }

    fun keyValueGrid(): KeyValueGridPanel = KeyValueGridPanel()

    fun pillWrapPanel(vararg pills: JComponent): JPanel {
        val panel = JPanel(WrapFlowLayout(FlowLayout.LEFT, JBUI.scale(5), JBUI.scale(4))).apply {
            isOpaque = false
        }
        pills.forEach { panel.add(it) }
        return panel
    }

    fun copyableMono(value: String, displayText: String = value): JComponent {
        val clean = value.trim()
        val label = JBLabel(displayText.ifBlank { "-" }).apply {
            font = monoFont(-0.5f, bold = false)
            foreground = TEXT_PRIMARY
        }
        if (clean.isBlank() || clean == "-") return label

        label.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        label.toolTipText = "点击复制：$clean"
        label.icon = AllIcons.Actions.Copy
        label.horizontalTextPosition = SwingConstants.LEFT
        label.iconTextGap = JBUI.scale(4)
        label.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                CopyPasteManager.getInstance().setContents(StringSelection(clean))
                val oldText = label.text
                val oldColor = label.foreground
                label.text = "已复制"
                label.foreground = PillTone.SUCCESS.fg
                Timer(950) {
                    label.text = oldText
                    label.foreground = oldColor
                }.apply {
                    isRepeats = false
                    start()
                }
            }

            override fun mouseEntered(e: MouseEvent) {
                label.foreground = ACCENT
            }

            override fun mouseExited(e: MouseEvent) {
                if (label.text != "已复制") {
                    label.foreground = TEXT_PRIMARY
                }
            }
        })
        return label
    }

    fun styleTable(table: JBTable) {
        table.rowHeight = JBUI.scale(28)
        table.showHorizontalLines = true
        table.showVerticalLines = false
        table.gridColor = TABLE_GRID
        table.intercellSpacing = Dimension(0, 0)
        table.background = SURFACE
        table.foreground = TEXT_PRIMARY
        table.font = uiFont(-0.5f)
        table.setStriped(false)
        table.fillsViewportHeight = true
        table.tableHeader?.apply {
            reorderingAllowed = false
            background = TABLE_HEADER_BG
            foreground = TEXT_MUTED
            font = uiFont(-1f, bold = true)
            border = BorderFactory.createMatteBorder(0, 0, 1, 0, DIVIDER)
            preferredSize = Dimension(preferredSize.width, JBUI.scale(28))
        }
    }

    fun toneForBillStatus(status: String): PillTone = when {
        status.contains("结清") || status.contains("已收票") || status.contains("已承兑") -> PillTone.PRIMARY
        status.contains("到期") || status.contains("逾期") -> PillTone.WARNING
        status.contains("终止") || status.contains("作废") || status.contains("拒") -> PillTone.DANGER
        else -> PillTone.NEUTRAL
    }

    fun toneForCirculationFlag(flag: String): PillTone = when {
        flag.contains("可流通") -> PillTone.SUCCESS
        flag.contains("处理中") || flag.contains("待收票") || flag.contains("托收") || flag.contains("待赎回") -> PillTone.INFO
        flag.contains("不可转让") || flag.contains("质押") -> PillTone.WARNING
        flag.contains("追索") || flag.contains("冻结") || flag.contains("止付") -> PillTone.DANGER
        flag.contains("结束") -> PillTone.NEUTRAL
        else -> PillTone.NEUTRAL
    }

    fun toneForMessageStatus(status: String): PillTone = when (status.uppercase()) {
        "SUCCEEDED", "SUCCESS", "ACCEPTED", "SENT", "COMPLETED" -> PillTone.SUCCESS
        "REJECTED", "FAILED", "ERROR", "INVALID" -> PillTone.DANGER
        "PENDING", "PROCESSING", "RETRY", "WAITING" -> PillTone.WARNING
        else -> PillTone.NEUTRAL
    }

    fun toneForDirection(dir: String): PillTone = when (dir.uppercase()) {
        "U", "INBOUND", "上行" -> PillTone.PRIMARY
        "D", "OUTBOUND", "下行" -> PillTone.INFO
        else -> PillTone.NEUTRAL
    }
}

/**
 * 抗锯齿圆角卡片容器（支持可选左侧 3px 语义色条，自动适配浅色/深色主题）。
 */
open class RoundedCardPanel(
    private val accentStripeColor: Color? = null,
    private val arc: Int = 10,
    padding: Insets = JBUI.insets(10, 12)
) : JPanel(BorderLayout()) {

    init {
        isOpaque = false
        val leftPad = if (accentStripeColor != null) padding.left + JBUI.scale(4) else padding.left
        border = JBUI.Borders.empty(padding.top, leftPad, padding.bottom, padding.right)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            val w = width.toFloat()
            val h = height.toFloat()
            val radius = JBUI.scale(arc).toFloat()
            val shape = RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, radius, radius)

            g2.color = CpesUiKit.SURFACE
            g2.fill(shape)

            if (accentStripeColor != null) {
                val oldClip = g2.clip
                g2.clip(shape)
                g2.color = accentStripeColor
                g2.fillRect(0, 0, JBUI.scale(4), height)
                g2.clip = oldClip
            }

            g2.color = CpesUiKit.CARD_BORDER
            g2.draw(shape)
        } finally {
            g2.dispose()
        }
        super.paintComponent(g)
    }
}

/**
 * 语义圆角胶囊徽标（替代 HTML span，支持抗锯齿圆角与 1px 描边）。
 */
class StatusPill(
    text: String,
    tone: CpesUiKit.PillTone = CpesUiKit.PillTone.NEUTRAL,
    private val customColors: Triple<Color, Color, Color>? = null,
    private val leadingDotColor: Color? = null
) : JLabel(text) {

    private var pillBg: Color = customColors?.first ?: tone.bg
    private var pillFg: Color = customColors?.second ?: tone.fg
    private var pillBorder: Color = customColors?.third ?: tone.border
    private var dotColor: Color? = leadingDotColor

    init {
        isOpaque = false
        font = CpesUiKit.uiFont(-1.5f, bold = true)
        foreground = pillFg
        horizontalAlignment = SwingConstants.CENTER
        updateInsets()
    }

    private fun updateInsets() {
        val left = if (dotColor != null) JBUI.scale(15) else JBUI.scale(7)
        border = JBUI.Borders.empty(2, left, 2, 7)
    }

    fun updateStyle(
        text: String,
        bg: Color,
        fg: Color,
        borderColor: Color,
        dot: Color? = null
    ) {
        this.text = text
        this.pillBg = bg
        this.pillFg = fg
        this.pillBorder = borderColor
        this.dotColor = dot
        this.foreground = fg
        updateInsets()
        revalidate()
        repaint()
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            val arc = JBUI.scale(10).toFloat()
            val rect = RoundRectangle2D.Float(0.5f, 0.5f, width - 1f, height - 1f, arc, arc)
            g2.color = pillBg
            g2.fill(rect)
            g2.color = pillBorder
            g2.draw(rect)

            dotColor?.let { dc ->
                val d = JBUI.scale(6)
                val x = JBUI.scale(6)
                val y = (height - d) / 2
                g2.color = dc
                g2.fillOval(x, y, d, d)
            }
        } finally {
            g2.dispose()
        }
        super.paintComponent(g)
    }
}

/**
 * 扁平矢量工具按钮（对齐 IDEA New UI：默认透明无边框，悬停出现柔和圆角底色）。
 */
class FlatIconButton(
    text: String = "",
    icon: Icon? = null,
    tooltip: String = "",
    private val primary: Boolean = false,
    onClick: () -> Unit = {}
) : JButton(text, icon) {

    private var hovered = false

    init {
        isOpaque = false
        isContentAreaFilled = false
        isBorderPainted = false
        isFocusPainted = false
        isFocusable = false
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        toolTipText = tooltip.ifBlank { text }
        font = CpesUiKit.uiFont(-0.5f, bold = primary)
        foreground = if (primary) CpesUiKit.PillTone.PRIMARY.fg else CpesUiKit.TEXT_PRIMARY
        iconTextGap = JBUI.scale(4)
        border = if (text.isBlank()) JBUI.Borders.empty(4, 6) else JBUI.Borders.empty(4, 8)
        addActionListener { onClick() }
        addMouseListener(object : MouseAdapter() {
            override fun mouseEntered(e: MouseEvent) {
                hovered = true
                repaint()
            }

            override fun mouseExited(e: MouseEvent) {
                hovered = false
                repaint()
            }
        })
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            val arc = JBUI.scale(6).toFloat()
            val rect = RoundRectangle2D.Float(0.5f, 0.5f, width - 1f, height - 1f, arc, arc)
            when {
                primary -> {
                    g2.color = if (model.isPressed) CpesUiKit.PRESS_BG
                    else if (hovered) CpesUiKit.PillTone.PRIMARY.border
                    else CpesUiKit.PillTone.PRIMARY.bg
                    g2.fill(rect)
                    g2.color = CpesUiKit.PillTone.PRIMARY.border
                    g2.draw(rect)
                }
                model.isPressed -> {
                    g2.color = CpesUiKit.PRESS_BG
                    g2.fill(rect)
                }
                hovered -> {
                    g2.color = CpesUiKit.HOVER_BG
                    g2.fill(rect)
                }
            }
        } finally {
            g2.dispose()
        }
        super.paintComponent(g)
    }
}

/**
 * 2 列或 4 列自适应键值网格，适合票面核心要素与报文元信息展示。
 */
class KeyValueGridPanel : JPanel(GridBagLayout()) {
    private var rowIdx = 0

    init {
        isOpaque = false
    }

    fun addFullRow(label: String, valueComp: JComponent) {
        val keyLabel = JBLabel(label).apply {
            font = CpesUiKit.uiFont(-0.5f)
            foreground = CpesUiKit.TEXT_MUTED
        }
        add(keyLabel, gbc(0, rowIdx, 1, 0.0, JBUI.insets(3, 0, 3, 8)))
        add(valueComp, gbc(1, rowIdx, 3, 1.0, JBUI.insets(3, 0, 3, 0)))
        rowIdx++
    }

    fun addFullRow(label: String, value: String, bold: Boolean = false, mono: Boolean = false) {
        val comp = JBLabel(value.ifBlank { "-" }).apply {
            font = if (mono) CpesUiKit.monoFont(-0.5f, bold) else CpesUiKit.uiFont(-0.5f, bold)
            foreground = CpesUiKit.TEXT_PRIMARY
        }
        addFullRow(label, comp)
    }

    fun addPairRow(
        label1: String,
        value1: String,
        label2: String,
        value2: String,
        boldValues: Boolean = false
    ) {
        val k1 = JBLabel(label1).apply {
            font = CpesUiKit.uiFont(-0.5f)
            foreground = CpesUiKit.TEXT_MUTED
        }
        val v1 = JBLabel(value1.ifBlank { "-" }).apply {
            font = CpesUiKit.uiFont(-0.5f, boldValues)
            foreground = CpesUiKit.TEXT_PRIMARY
        }
        val k2 = JBLabel(label2).apply {
            font = CpesUiKit.uiFont(-0.5f)
            foreground = CpesUiKit.TEXT_MUTED
        }
        val v2 = JBLabel(value2.ifBlank { "-" }).apply {
            font = CpesUiKit.uiFont(-0.5f, boldValues)
            foreground = CpesUiKit.TEXT_PRIMARY
        }
        add(k1, gbc(0, rowIdx, 1, 0.0, JBUI.insets(3, 0, 3, 8)))
        add(v1, gbc(1, rowIdx, 1, 0.5, JBUI.insets(3, 0, 3, 12)))
        add(k2, gbc(2, rowIdx, 1, 0.0, JBUI.insets(3, 0, 3, 8)))
        add(v2, gbc(3, rowIdx, 1, 0.5, JBUI.insets(3, 0, 3, 0)))
        rowIdx++
    }

    private fun gbc(x: Int, y: Int, gridWidth: Int, weightX: Double, insets: Insets): GridBagConstraints =
        GridBagConstraints().apply {
            gridx = x
            gridy = y
            gridwidth = gridWidth
            weightx = weightX
            fill = GridBagConstraints.HORIZONTAL
            anchor = GridBagConstraints.WEST
            this.insets = insets
        }
}

/**
 * 表格内圆角胶囊渲染器：状态、方向、流通标志等离散字段统一用彩色小胶囊呈现。
 */
class CpesPillTableCellRenderer(
    private val toneResolver: (String) -> CpesUiKit.PillTone,
    private val labelMapper: (String) -> String = { it }
) : TableCellRenderer {

    private val wrapper = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), JBUI.scale(3)))
    private val pill = StatusPill("")

    init {
        wrapper.isOpaque = true
        wrapper.add(pill)
    }

    override fun getTableCellRendererComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        hasFocus: Boolean,
        row: Int,
        column: Int
    ): Component {
        val raw = value?.toString().orEmpty().trim()
        val display = labelMapper(raw).ifBlank { "-" }
        val tone = toneResolver(raw)
        wrapper.background = when {
            isSelected -> table.selectionBackground
            row % 2 == 1 -> CpesUiKit.TABLE_STRIPE
            else -> CpesUiKit.SURFACE
        }
        pill.updateStyle(display, tone.bg, tone.fg, tone.border)
        return wrapper
    }
}

/**
 * 表格普通文本/等宽数字渲染器（带柔和斑马纹与舒适内边距）。
 */
class CpesTextTableCellRenderer(
    private val mono: Boolean = false,
    private val bold: Boolean = false,
    private val align: Int = SwingConstants.LEFT,
    private val muted: Boolean = false
) : DefaultTableCellRenderer() {

    init {
        horizontalAlignment = align
    }

    override fun getTableCellRendererComponent(
        table: JTable,
        value: Any?,
        isSelected: Boolean,
        hasFocus: Boolean,
        row: Int,
        column: Int
    ): Component {
        super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column)
        font = if (mono) CpesUiKit.monoFont(-0.5f, bold) else CpesUiKit.uiFont(-0.5f, bold)
        border = JBUI.Borders.empty(0, 8)
        if (!isSelected) {
            background = if (row % 2 == 1) CpesUiKit.TABLE_STRIPE else CpesUiKit.SURFACE
            foreground = if (muted) CpesUiKit.TEXT_MUTED else CpesUiKit.TEXT_PRIMARY
        }
        return this
    }
}

/**
 * 支持在 BoxLayout / ScrollPane 中按父容器实际宽度自动折行的 FlowLayout，用于多枚 StatusPill 自然排布。
 */
class WrapFlowLayout(
    align: Int = LEFT,
    hgap: Int = 5,
    vgap: Int = 4
) : FlowLayout(align, hgap, vgap) {

    override fun preferredLayoutSize(target: java.awt.Container): Dimension = layoutSize(target, true)

    override fun minimumLayoutSize(target: java.awt.Container): Dimension {
        val min = layoutSize(target, false)
        min.width -= (hgap + 1)
        return min
    }

    private fun layoutSize(target: java.awt.Container, preferred: Boolean): Dimension {
        synchronized(target.treeLock) {
            var targetWidth = target.size.width
            var container: java.awt.Container? = target
            while (targetWidth == 0 && container != null) {
                targetWidth = container.size.width
                container = container.parent
            }
            if (targetWidth <= 0) {
                targetWidth = JBUI.scale(360)
            }
            val insets = target.insets
            val maxWidth = (targetWidth - (insets.left + insets.right + hgap * 2)).coerceAtLeast(JBUI.scale(120))
            val dim = Dimension(0, 0)
            var rowWidth = 0
            var rowHeight = 0

            for (i in 0 until target.componentCount) {
                val m = target.getComponent(i)
                if (!m.isVisible) continue
                val d = if (preferred) m.preferredSize else m.minimumSize
                if (rowWidth + d.width > maxWidth && rowWidth > 0) {
                    dim.width = maxOf(dim.width, rowWidth)
                    if (dim.height > 0) dim.height += vgap
                    dim.height += rowHeight
                    rowWidth = 0
                    rowHeight = 0
                }
                if (rowWidth > 0) rowWidth += hgap
                rowWidth += d.width
                rowHeight = maxOf(rowHeight, d.height)
            }
            dim.width = maxOf(dim.width, rowWidth)
            if (dim.height > 0) dim.height += vgap
            dim.height += rowHeight
            dim.width += insets.left + insets.right + hgap * 2
            dim.height += insets.top + insets.bottom + vgap * 2
            return dim
        }
    }
}
