package com.finance.cpes.companion.editor

import com.finance.cpes.companion.config.CpesCompanionSettings
import com.finance.cpes.companion.config.CpesHintsToggleWidget
import com.finance.cpes.companion.dictionary.CpesDictionaryService
import com.finance.cpes.companion.toolwindow.CpesToolWindowService
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer
import com.intellij.codeInsight.intention.PsiElementBaseIntentionAction
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.wm.WindowManager
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.util.PsiTreeUtil
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Alt+Enter 意图菜单：光标停在任意报文号、JAXB DTO 或 XML 字符串上时一键呼出 ⚡ 菜单或 XSD 预检。
 */
class CpesMessageIntentionAction : PsiElementBaseIntentionAction() {
    override fun getFamilyName(): String = "CPES Companion"

    override fun isAvailable(project: Project, editor: Editor?, element: PsiElement): Boolean {
        val dict = CpesDictionaryService.getInstance(project)
        val token = extractToken(element) ?: return false
        val code = dict.normalizeMessageCode(token) ?: dict.extractMessageCodeFromIdentifier(token)
        if (code != null) {
            text = "CPES ⚡ 打开 $code 联调操作（样例 / 模拟下行 / DTO 体检）"
            return true
        }
        if (token.contains("<Document") || token.startsWith("{H:")) {
            text = "CPES: 对该文本执行实时 XSD 预检 & 191B 报头体检"
            return true
        }
        return false
    }

    override fun invoke(project: Project, editor: Editor?, element: PsiElement) {
        val dict = CpesDictionaryService.getInstance(project)
        val token = extractToken(element) ?: return
        val code = dict.normalizeMessageCode(token) ?: dict.extractMessageCodeFromIdentifier(token)
        if (code != null) {
            val ownerClass = PsiTreeUtil.getParentOfType(element, PsiClass::class.java, false)
            CpesLightningMenu.show(project, code, null, ownerClass)
            return
        }
        if (token.contains("<Document") || token.startsWith("{H:")) {
            val vFile = element.containingFile?.virtualFile
            CpesToolWindowService.getInstance(project).runXmlPrecheck(
                payload = token,
                rawBase64 = Base64.getEncoder().encodeToString(token.toByteArray(StandardCharsets.UTF_8)),
                hintMessageCode = null,
                sourceFile = vFile
            )
        }
    }

    private fun extractToken(element: PsiElement): String? {
        val literal = PsiTreeUtil.getParentOfType(element, PsiLiteralExpression::class.java, false)
        if (literal != null) {
            return (literal.value as? String)?.trim()
        }
        return element.text?.trim()?.trim('"', '\'')
    }
}

/**
 * F-03 编辑器右键动作：实时 XSD 预检 & 191B 报头体检（支持点击报错行列直接跳回编辑器）。
 */
class CpesPrecheckXmlAction : AnAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        val psiFile = e.getData(CommonDataKeys.PSI_FILE)
        val selected = editor.selectionModel.selectedText
        val payload: String
        val rawBase64: String?

        if (!selected.isNullOrBlank()) {
            payload = selected
            rawBase64 = Base64.getEncoder().encodeToString(selected.toByteArray(StandardCharsets.UTF_8))
        } else if (psiFile != null) {
            val vFile = psiFile.virtualFile
            payload = editor.document.text
            rawBase64 = runCatching {
                vFile?.contentsToByteArray()?.let { Base64.getEncoder().encodeToString(it) }
            }.getOrNull()
        } else {
            Messages.showWarningDialog(project, "请先选中 XML / 191B 报文文本，或在 XML 文件中执行预检。", "CPES Companion")
            return
        }

        val hintCode = CpesDictionaryService.getInstance(project)
            .extractMessageCodeFromIdentifier(psiFile?.name)
        CpesToolWindowService.getInstance(project).runXmlPrecheck(
            payload = payload,
            rawBase64 = rawBase64,
            hintMessageCode = hintCode,
            sourceFile = psiFile?.virtualFile
        )
    }
}

/**
 * Batch 3 新增：编辑器右键「自动封 191B 报头并真发入站（/exchange/inbound）」。
 */
class CpesSendInboundXmlAction : AnAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        val psiFile = e.getData(CommonDataKeys.PSI_FILE)
        val text = editor.selectionModel.selectedText?.takeIf { it.isNotBlank() } ?: editor.document.text
        if (!text.contains("<Document")) {
            Messages.showWarningDialog(project, "未检测到 <Document> CPES XML 报文内容，请先选中 XML 或打开报文文件。", "CPES Companion")
            return
        }
        val hintCode = CpesDictionaryService.getInstance(project)
            .extractMessageCodeFromIdentifier(psiFile?.name)
        CpesToolWindowService.getInstance(project).sendXmlWith191Header(text, hintCode)
    }
}

/**
 * Batch 2 新增：编辑器右键「拆解 191B 传输报文（12 段报头离线校验）」。
 */
class CpesParse191HeaderEditorAction : AnAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        val psiFile = e.getData(CommonDataKeys.PSI_FILE)
        val selected = editor.selectionModel.selectedText
        val bytes = when {
            !selected.isNullOrBlank() -> selected.toByteArray(StandardCharsets.UTF_8)
            psiFile?.virtualFile != null -> runCatching { psiFile.virtualFile.contentsToByteArray() }
                .getOrElse { editor.document.text.toByteArray(StandardCharsets.UTF_8) }
            else -> editor.document.text.toByteArray(StandardCharsets.UTF_8)
        }
        if (bytes.isEmpty()) {
            Messages.showWarningDialog(project, "当前内容为空，无法拆解 191B 报文。", "CPES Companion")
            return
        }
        CpesToolWindowService.getInstance(project).inspect191Header(bytes)
    }
}

/**
 * 快捷键 Ctrl+Alt+Shift+C 一键切换行内中文翻译显隐（D-022）。
 */
class CpesToggleHintsAction : AnAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val settings = CpesCompanionSettings.getInstance(project)
        settings.setInlayHintsEnabled(!settings.isInlayHintsEnabled())
        DaemonCodeAnalyzer.getInstance(project).restart()
        WindowManager.getInstance().getStatusBar(project)?.updateWidget(CpesHintsToggleWidget.ID)
    }
}
