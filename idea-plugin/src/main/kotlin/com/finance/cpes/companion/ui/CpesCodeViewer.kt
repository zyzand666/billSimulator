package com.finance.cpes.companion.ui

import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.editor.highlighter.EditorHighlighterFactory
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.JBUI
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.datatransfer.StringSelection
import java.nio.charset.StandardCharsets
import javax.swing.BorderFactory
import javax.swing.JPanel

/**
 * 原生 IntelliJ 只读代码查看器（替代裸 JTextArea）：
 * - 自带 XML / JSON 语法高亮、代码折叠、行号、软换行与深浅色主题联动；
 * - 顶部自带紧凑元信息栏（语言徽标、UTF-8 字节数、软换行切换、一键复制）；
 * - 实现 [Disposable]，销毁时释放 Editor 实例避免内存泄漏。
 */
class CpesCodeViewer(
    private val project: Project,
    private val title: String = "原始报文"
) : JPanel(BorderLayout()), Disposable {

    enum class Language(val ext: String, val label: String) {
        XML("xml", "XML"),
        JSON("json", "JSON"),
        TEXT("txt", "TEXT")
    }

    private val titleLabel = JBLabel(title).apply {
        font = CpesUiKit.uiFont(-1f, bold = true)
        foreground = CpesUiKit.TEXT_MUTED
    }
    private val langPill = StatusPill("XML", CpesUiKit.PillTone.PRIMARY)
    private val metaLabel = JBLabel("0 B").apply {
        font = CpesUiKit.monoFont(-1.5f)
        foreground = CpesUiKit.TEXT_MUTED
    }
    private val document = EditorFactory.getInstance().createDocument("")
    private val editor: EditorEx = (EditorFactory.getInstance().createViewer(document, project) as EditorEx).apply {
        settings.apply {
            isLineNumbersShown = true
            isFoldingOutlineShown = true
            isLineMarkerAreaShown = false
            isRightMarginShown = false
            isCaretRowShown = false
            isUseSoftWraps = true
            additionalLinesCount = 1
            additionalColumnsCount = 2
            isVirtualSpace = false
        }
        setBorder(JBUI.Borders.empty())
    }

    @Volatile
    private var currentText: String = ""

    init {
        isOpaque = true
        background = CpesUiKit.SURFACE

        val headerLeft = JPanel(FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0)).apply {
            isOpaque = false
            add(titleLabel)
            add(langPill)
            add(metaLabel)
        }

        val wrapBtn = FlatIconButton(
            text = "换行",
            icon = AllIcons.Actions.ToggleSoftWrap,
            tooltip = "切换自动软换行"
        ) {
            editor.settings.isUseSoftWraps = !editor.settings.isUseSoftWraps
        }
        val copyBtn = FlatIconButton(
            text = "复制",
            icon = AllIcons.Actions.Copy,
            tooltip = "复制全部代码内容"
        ) {
            if (currentText.isNotBlank()) {
                CopyPasteManager.getInstance().setContents(StringSelection(currentText))
            }
        }
        val headerRight = JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(2), 0)).apply {
            isOpaque = false
            add(wrapBtn)
            add(copyBtn)
        }

        val headerBar = JPanel(BorderLayout()).apply {
            background = CpesUiKit.TABLE_HEADER_BG
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, CpesUiKit.DIVIDER),
                JBUI.Borders.empty(3, 8, 3, 6)
            )
            add(headerLeft, BorderLayout.WEST)
            add(headerRight, BorderLayout.EAST)
        }

        add(headerBar, BorderLayout.NORTH)
        add(editor.component, BorderLayout.CENTER)
        applyLanguage(Language.XML)
    }

    fun setCode(text: String, language: Language, customTitle: String? = null) {
        val normalized = text.replace("\r\n", "\n").replace("\r", "\n")
        currentText = text
        if (!customTitle.isNullOrBlank()) {
            titleLabel.text = customTitle
        }
        applyLanguage(language)
        val bytes = text.toByteArray(StandardCharsets.UTF_8).size
        val lines = if (normalized.isEmpty()) 0 else normalized.count { it == '\n' } + 1
        metaLabel.text = "$bytes B · $lines 行"

        ApplicationManager.getApplication().runWriteAction {
            document.setReadOnly(false)
            document.setText(normalized)
            document.setReadOnly(true)
        }
        editor.caretModel.moveToOffset(0)
        editor.scrollingModel.scrollVertically(0)
    }

    fun clear() {
        setCode("", Language.TEXT, title)
    }

    private fun applyLanguage(language: Language) {
        val tone = when (language) {
            Language.XML -> CpesUiKit.PillTone.PRIMARY
            Language.JSON -> CpesUiKit.PillTone.INFO
            Language.TEXT -> CpesUiKit.PillTone.NEUTRAL
        }
        langPill.updateStyle(language.label, tone.bg, tone.fg, tone.border)
        val fileType = FileTypeManager.getInstance().getFileTypeByExtension(language.ext)
        editor.highlighter = EditorHighlighterFactory.getInstance().createEditorHighlighter(project, fileType)
    }

    override fun dispose() {
        if (!editor.isDisposed) {
            EditorFactory.getInstance().releaseEditor(editor)
        }
    }
}
