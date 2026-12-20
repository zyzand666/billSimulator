package com.finance.cpes.companion.toolwindow

import com.finance.cpes.companion.config.CpesCompanionSettings
import com.finance.cpes.companion.ui.CpesUiKit
import com.finance.cpes.companion.ui.FlatIconButton
import com.finance.cpes.companion.ui.RoundedCardPanel
import com.intellij.icons.AllIcons
import com.intellij.ide.BrowserUtil
import com.intellij.openapi.Disposable
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.util.Disposer
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBTextField
import com.intellij.ui.jcef.JBCefApp
import com.intellij.ui.jcef.JBCefBrowser
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.FlowLayout
import javax.swing.BorderFactory
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * IDEA 内置票据仿真器 Web 操作面板（基于 IntelliJ 内置 Chromium JCEF，兼容 IDEA 2022.1 ~ 2026.x）。
 *
 * - 支持懒加载（首次切到本页签或主动跳转时才初始化浏览器内核，平时零资源开销）；
 * - 统一采用 CpesUiKit 扁平工具按钮与 1px 细分隔线，与原生工具窗视觉无缝融合。
 */
class CpesWebBrowserPanel(private val project: Project) : JPanel(BorderLayout()), Disposable {
    private val addressField = JBTextField()
    private val browserContainer = JPanel(BorderLayout()).apply {
        background = CpesUiKit.CANVAS
    }
    private var browser: JBCefBrowser? = null
    private var currentLoadedUrl: String = ""

    init {
        background = CpesUiKit.CANVAS

        val navRow = JPanel(BorderLayout(JBUI.scale(4), 0)).apply {
            background = CpesUiKit.SURFACE
            border = JBUI.Borders.empty(4, 6, 3, 6)
        }
        val leftBtns = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(2), 0)).apply {
            isOpaque = false
            add(FlatIconButton(icon = AllIcons.Actions.Back, tooltip = "后退") {
                browser?.cefBrowser?.goBack()
            })
            add(FlatIconButton(icon = AllIcons.Actions.Forward, tooltip = "前进") {
                browser?.cefBrowser?.goForward()
            })
            add(FlatIconButton(icon = AllIcons.Actions.Refresh, tooltip = "刷新当前页面") {
                val b = browser
                if (b != null) b.cefBrowser.reload() else loadCurrentEnvironment("")
            })
        }

        addressField.font = CpesUiKit.monoFont(-1f)
        addressField.addActionListener {
            val target = addressField.text.trim()
            if (target.startsWith("http://", true) || target.startsWith("https://", true)) {
                loadUrl(target)
            }
        }

        val rightBtns = JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(2), 0)).apply {
            isOpaque = false
            add(FlatIconButton(
                text = "大屏",
                icon = AllIcons.Actions.MoveTo2,
                tooltip = "在独立非模态大窗口中打开仿真器网页（不阻塞编码）"
            ) {
                val url = currentLoadedUrl.ifBlank { CpesCompanionSettings.getInstance(project).effectiveSimulatorUrl() }
                CpesWebPopoutDialog(project, url).show()
            })
            add(FlatIconButton(
                text = "外部",
                icon = AllIcons.Ide.External_link_arrow,
                tooltip = "在系统默认浏览器打开"
            ) {
                val url = currentLoadedUrl.ifBlank { CpesCompanionSettings.getInstance(project).effectiveSimulatorUrl() }
                BrowserUtil.browse(url)
            })
        }

        navRow.add(leftBtns, BorderLayout.WEST)
        navRow.add(addressField, BorderLayout.CENTER)
        navRow.add(rightBtns, BorderLayout.EAST)

        val quickRow = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(2), JBUI.scale(2))).apply {
            background = CpesUiKit.TABLE_HEADER_BG
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 1, 0, CpesUiKit.DIVIDER),
                JBUI.Borders.empty(2, 6)
            )
            add(FlatIconButton("报文", tooltip = "报文查询") { loadCurrentEnvironment("#messages") })
            add(FlatIconButton("票据", tooltip = "票据查询") { loadCurrentEnvironment("#bills") })
            add(FlatIconButton("发起", tooltip = "票据业务发起") { loadCurrentEnvironment("#business-initiation") })
            add(FlatIconButton("下行", tooltip = "异步下行") { loadCurrentEnvironment("#downlinks") })
            add(FlatIconButton("主体", tooltip = "业务主体与渠道") { loadCurrentEnvironment("#subjects") })
            add(FlatIconButton("参数", tooltip = "参数配置") { loadCurrentEnvironment("#parameters") })
            add(FlatIconButton("日终", tooltip = "日终批处理") { loadCurrentEnvironment("#day-end") })
        }

        val topPanel = JPanel(BorderLayout()).apply {
            add(navRow, BorderLayout.NORTH)
            add(quickRow, BorderLayout.SOUTH)
        }

        add(topPanel, BorderLayout.NORTH)
        add(browserContainer, BorderLayout.CENTER)
        showLazyPlaceholder()
    }

    fun ensureLoaded() {
        if (browser == null) {
            loadCurrentEnvironment("")
        }
    }

    fun onEnvironmentSwitched() {
        if (browser != null) {
            loadCurrentEnvironment("")
        } else {
            addressField.text = CpesCompanionSettings.getInstance(project).effectiveSimulatorUrl()
        }
    }

    fun loadCurrentEnvironment(hashPath: String) {
        val base = CpesCompanionSettings.getInstance(project).effectiveSimulatorUrl()
        if (base.isBlank()) return
        val fullUrl = if (hashPath.isBlank()) base else "$base/$hashPath"
        loadUrl(fullUrl)
    }

    fun loadUrl(url: String) {
        currentLoadedUrl = url
        addressField.text = url
        if (!JBCefApp.isSupported()) {
            browserContainer.removeAll()
            val card = RoundedCardPanel(accentStripeColor = CpesUiKit.PillTone.WARNING.fg).apply {
                add(JBLabel("当前 IDEA 运行时未启用 JCEF 内置浏览器，请点击右上角「外部」在系统浏览器打开：$url").apply {
                    foreground = CpesUiKit.TEXT_PRIMARY
                }, BorderLayout.CENTER)
            }
            browserContainer.add(CpesUiKit.verticalCardStack(card), BorderLayout.CENTER)
            browserContainer.revalidate()
            browserContainer.repaint()
            return
        }
        val existing = browser
        if (existing == null) {
            val created = JBCefBrowser(url)
            Disposer.register(this, created)
            browser = created
            browserContainer.removeAll()
            browserContainer.add(created.component, BorderLayout.CENTER)
            browserContainer.revalidate()
            browserContainer.repaint()
        } else {
            existing.loadURL(url)
        }
    }

    private fun showLazyPlaceholder() {
        val url = CpesCompanionSettings.getInstance(project).effectiveSimulatorUrl()
        addressField.text = url
        val card = RoundedCardPanel(accentStripeColor = CpesUiKit.ACCENT).apply {
            add(CpesUiKit.sectionHeader("内置仿真器控制台（懒加载）"), BorderLayout.NORTH)
            val body = JPanel(BorderLayout(0, JBUI.scale(8))).apply {
                isOpaque = false
                add(JBLabel("当前目标环境：$url（首次点击时才启动内置 Chromium，平时零内存占用）").apply {
                    foreground = CpesUiKit.TEXT_MUTED
                    font = CpesUiKit.uiFont(-0.5f)
                }, BorderLayout.NORTH)
                val btnRow = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
                    isOpaque = false
                    add(FlatIconButton(
                        text = "立即加载内置仿真器网页",
                        icon = AllIcons.General.Web,
                        primary = true
                    ) { loadCurrentEnvironment("") })
                }
                add(btnRow, BorderLayout.SOUTH)
            }
            add(body, BorderLayout.CENTER)
        }
        browserContainer.add(CpesUiKit.verticalCardStack(card), BorderLayout.CENTER)
    }

    override fun dispose() {
        browser = null
    }
}

/**
 * 非模态独立大屏窗口（可自由缩放、拖到副屏，不阻塞编辑器写代码与 Debug）。
 */
private class CpesWebPopoutDialog(
    private val project: Project,
    private val initialUrl: String
) : DialogWrapper(project, false) {
    private var popoutBrowser: JBCefBrowser? = null

    init {
        title = "CPES 票据仿真模拟器 — $initialUrl"
        isModal = false
        init()
    }

    override fun createCenterPanel(): JComponent {
        val panel = JPanel(BorderLayout()).apply {
            preferredSize = Dimension(1280, 820)
            background = CpesUiKit.CANVAS
        }
        val urlField = JBTextField(initialUrl).apply {
            font = CpesUiKit.monoFont(-0.5f)
        }
        val topBar = JPanel(BorderLayout(JBUI.scale(6), 0)).apply {
            background = CpesUiKit.SURFACE
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.DIVIDER),
                JBUI.Borders.empty(5, 8)
            )
        }
        val navLeft = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(2), 0)).apply {
            isOpaque = false
            add(FlatIconButton(icon = AllIcons.Actions.Back, tooltip = "后退") { popoutBrowser?.cefBrowser?.goBack() })
            add(FlatIconButton(icon = AllIcons.Actions.Forward, tooltip = "前进") { popoutBrowser?.cefBrowser?.goForward() })
            add(FlatIconButton(text = "刷新", icon = AllIcons.Actions.Refresh) { popoutBrowser?.cefBrowser?.reload() })
        }
        val goAction = {
            val u = urlField.text.trim()
            if (u.startsWith("http://", true) || u.startsWith("https://", true)) {
                popoutBrowser?.loadURL(u)
            }
        }
        urlField.addActionListener { goAction() }
        val navRight = JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0)).apply {
            isOpaque = false
            add(FlatIconButton(text = "跳转", icon = AllIcons.Actions.Execute, primary = true) { goAction() })
            add(FlatIconButton(text = "外部浏览器", icon = AllIcons.Ide.External_link_arrow) {
                BrowserUtil.browse(urlField.text.trim().ifBlank { initialUrl })
            })
        }
        topBar.add(navLeft, BorderLayout.WEST)
        topBar.add(urlField, BorderLayout.CENTER)
        topBar.add(navRight, BorderLayout.EAST)

        panel.add(topBar, BorderLayout.NORTH)
        if (JBCefApp.isSupported()) {
            val b = JBCefBrowser(initialUrl)
            Disposer.register(disposable, b)
            popoutBrowser = b
            panel.add(b.component, BorderLayout.CENTER)
        } else {
            panel.add(JBLabel("当前 IDEA 运行时未启用 JCEF，请点击右上角「外部浏览器」。").apply {
                border = JBUI.Borders.empty(16)
            }, BorderLayout.CENTER)
        }
        return panel
    }

    override fun createActions(): Array<javax.swing.Action> = emptyArray()
}
