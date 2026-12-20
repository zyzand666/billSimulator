package com.finance.cpes.companion.editor

import com.finance.cpes.companion.dictionary.CpesDictionaryService
import com.intellij.lang.documentation.AbstractDocumentationProvider
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.PsiMethod
import com.intellij.psi.xml.XmlTag
import com.intellij.psi.xml.XmlText

/**
 * Ctrl+Q 悬停文档提供器：展示 CPES 完整报文说明、同组全量枚举对照表、XML 标签释义与错误码修复建议。
 */
class CpesDocumentationProvider : AbstractDocumentationProvider() {
    override fun generateDoc(element: PsiElement?, originalElement: PsiElement?): String? {
        val target = originalElement ?: element ?: return null
        val dict = CpesDictionaryService.getInstance(target.project)
        val token = extractCandidateToken(target) ?: extractCandidateToken(element) ?: return null

        dict.findMessage(token)?.let { msg ->
            val dirsList = ArrayList<String>()
            if (msg.hasUpSchema) dirsList.add("上行(U)")
            if (msg.hasDownSchema) dirsList.add("下行(D)")
            val dirs = dirsList.joinToString(" / ").ifEmpty { msg.defaultDirection }
            return buildString {
                append("<div class='definition'><pre><b>${msg.code}</b> — ${msg.name}</pre></div>")
                append("<div class='content'>")
                append("<p><b>报文家族：</b>${msg.family} &nbsp;|&nbsp; <b>支持方向：</b>$dirs</p>")
                if (msg.summary.isNotBlank()) {
                    append("<p><b>业务说明：</b>${escapeHtml(msg.summary)}</p>")
                }
                append("<p style='color:gray'>提示：按 Alt+Enter 或点击行号旁 ⚡ 可查看官方 XSD 样例 / 触发模拟下行。</p>")
                append("</div>")
            }
        }

        dict.findCode(token)?.let { code ->
            val siblings = dict.findCodesInSameGroup(code.group)
            return buildString {
                append("<div class='definition'><pre><b>${code.code}</b> — ${escapeHtml(code.meaning)}</pre></div>")
                append("<div class='content'>")
                append("<p><b>CPES 码值分组：</b>${escapeHtml(code.group)}</p>")
                if (siblings.size > 1) {
                    append("<table style='border-collapse:collapse;margin-top:6px'>")
                    append("<tr><th align='left' style='padding:2px 8px 2px 0'>码值</th><th align='left'>官方释义</th></tr>")
                    for (sib in siblings) {
                        val bold = sib.code.equals(code.code, ignoreCase = true)
                        val c = if (bold) "<b>${sib.code}</b>" else sib.code
                        val m = if (bold) "<b>${escapeHtml(sib.meaning)}</b>" else escapeHtml(sib.meaning)
                        append("<tr><td style='padding:2px 8px 2px 0'>$c</td><td>$m</td></tr>")
                    }
                    append("</table>")
                }
                append("</div>")
            }
        }

        dict.findXmlTagMeaning(token)?.let { (officialTag, meaning) ->
            return buildString {
                append("<div class='definition'><pre>&lt;<b>$officialTag</b>&gt;</pre></div>")
                append("<div class='content'>")
                append("<p><b>CPES 官方字段释义：</b>${escapeHtml(meaning)}</p>")
                append("</div>")
            }
        }

        dict.findErrorGuide(token)?.let { guide ->
            return buildString {
                append("<div class='definition'><pre><b>${guide.code}</b></pre></div>")
                append("<div class='content'>")
                append("<p><b>根因说明：</b>${escapeHtml(guide.cause)}</p>")
                append("<p><b>排查与修复建议：</b>${escapeHtml(guide.fix)}</p>")
                append("</div>")
            }
        }
        return null
    }

    override fun getQuickNavigateInfo(element: PsiElement?, originalElement: PsiElement?): String? {
        val target = originalElement ?: element ?: return null
        val dict = CpesDictionaryService.getInstance(target.project)
        val token = extractCandidateToken(target) ?: return null
        dict.findMessage(token)?.let { return "${it.code}：${it.name}" }
        dict.findCode(token)?.let { return "${it.code}（${it.group}）：${it.meaning}" }
        dict.findXmlTagMeaning(token)?.let { return "<${it.first}>：${it.second}" }
        dict.findErrorGuide(token)?.let { return "${it.code}：${it.cause}" }
        return null
    }

    private fun extractCandidateToken(element: PsiElement?): String? {
        if (element == null) return null
        return when (element) {
            is PsiLiteralExpression -> (element.value as? String)?.trim()
            is PsiField -> element.name
            is PsiMethod -> element.name
            is XmlTag -> element.localName
            is XmlText -> element.text.trim()
            else -> {
                val parent = element.parent
                when (parent) {
                    is PsiLiteralExpression -> (parent.value as? String)?.trim()
                    is PsiField -> parent.name
                    is PsiMethod -> parent.name
                    is XmlTag -> parent.localName
                    else -> element.text?.trim()?.trim('"', '\'', '<', '>', '/')
                }
            }
        }?.takeIf { it.isNotEmpty() && it.length <= 64 }
    }

    private fun escapeHtml(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
