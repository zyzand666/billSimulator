package com.finance.cpes.companion.editor

import com.finance.cpes.companion.config.CpesCompanionSettings
import com.finance.cpes.companion.dictionary.CpesDictionaryService
import com.intellij.codeInsight.hints.ChangeListener
import com.intellij.codeInsight.hints.FactoryInlayHintsCollector
import com.intellij.codeInsight.hints.ImmediateConfigurable
import com.intellij.codeInsight.hints.InlayGroup
import com.intellij.codeInsight.hints.InlayHintsCollector
import com.intellij.codeInsight.hints.InlayHintsProvider
import com.intellij.codeInsight.hints.InlayHintsSink
import com.intellij.codeInsight.hints.NoSettings
import com.intellij.codeInsight.hints.SettingsKey
import com.intellij.openapi.editor.Editor
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.PsiMethod
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.xml.XmlComment
import com.intellij.psi.xml.XmlTag
import com.intellij.psi.xml.XmlText
import com.intellij.psi.xml.XmlTokenType
import javax.swing.JComponent
import javax.swing.JPanel

/**
 * Java 文件行内中文翻译提供器（F-01 码值/报文号 + F-16 JAXB 注解与 DTO 驼峰字段/方法）。
 * 跳过注释，超长译文自动截断，完整释义由 Ctrl+Q 展示。
 */
@Suppress("UnstableApiUsage")
class CpesJavaInlayHintsProvider : InlayHintsProvider<NoSettings> {
    override val key: SettingsKey<NoSettings> = SettingsKey("cpes.companion.java.inlay")
    override val name: String = "CPES 码值/报文号/JAXB 字段中文翻译"
    override val previewText: String = """
        @XmlElement(name = "BnedMtmrk")
        private String bnedMtmrk = "EM01";
        String msgType = "nes006";
    """.trimIndent()
    override val group: InlayGroup = InlayGroup.VALUES_GROUP

    override fun createSettings(): NoSettings = NoSettings()

    override fun createConfigurable(settings: NoSettings): ImmediateConfigurable =
        object : ImmediateConfigurable {
            override fun createComponent(listener: ChangeListener): JComponent = JPanel()
        }

    override fun getCollectorFor(
        file: PsiFile,
        editor: Editor,
        settings: NoSettings,
        sink: InlayHintsSink
    ): InlayHintsCollector {
        val project = file.project
        val compSettings = CpesCompanionSettings.getInstance(project)
        val dict = CpesDictionaryService.getInstance(project)

        return object : FactoryInlayHintsCollector(editor) {
            override fun collect(element: PsiElement, editor: Editor, sink: InlayHintsSink): Boolean {
                if (!compSettings.isInlayHintsEnabled()) return false
                if (element is PsiComment || PsiTreeUtil.getParentOfType(element, PsiComment::class.java, false) != null) {
                    return true
                }
                when (element) {
                    is PsiLiteralExpression -> {
                        val value = element.value as? String ?: return true
                        val trimmed = value.trim()
                        if (trimmed.isEmpty() || trimmed.length > 40) return true
                        val hint = resolveLiteralHint(element, trimmed, dict) ?: return true
                        addHint(sink, element.textRange.endOffset, hint)
                    }
                    is PsiField -> {
                        val nameId = element.nameIdentifier
                        val tag = dict.findXmlTagMeaning(element.name) ?: return true
                        // 若字段上已有同名的 JAXB @XmlElement 注解则不重复在字段名再标一次
                        val hasMatchingJaxb = element.annotations.any { ann ->
                            val qn = ann.qualifiedName.orEmpty()
                            qn.endsWith("XmlElement") && ann.findAttributeValue("name")?.text
                                ?.trim('"')?.equals(element.name, ignoreCase = true) == true
                        }
                        if (!hasMatchingJaxb) {
                            addHint(sink, nameId.textRange.endOffset, dict.shortInlineLabel(tag.second))
                        }
                    }
                    is PsiMethod -> {
                        val nameId = element.nameIdentifier ?: return true
                        val methodName = element.name
                        if (methodName.startsWith("get") || methodName.startsWith("set") || methodName.startsWith("is")) {
                            val tag = dict.findXmlTagMeaning(methodName) ?: return true
                            addHint(sink, nameId.textRange.endOffset, dict.shortInlineLabel(tag.second))
                        }
                    }
                }
                return true
            }

            private fun resolveLiteralHint(
                literal: PsiLiteralExpression,
                trimmed: String,
                dict: CpesDictionaryService
            ): String? {
                // 1) JAXB 注解里的标签名优先查 XML 标签词典
                val parentAnn = PsiTreeUtil.getParentOfType(literal, PsiAnnotation::class.java)
                if (parentAnn != null) {
                    val qn = parentAnn.qualifiedName.orEmpty()
                    if (qn.endsWith("XmlElement") || qn.endsWith("XmlRootElement")
                        || qn.endsWith("XmlElementWrapper") || qn.endsWith("XmlType")
                    ) {
                        dict.findXmlTagMeaning(trimmed)?.let { return dict.shortInlineLabel(it.second) }
                    }
                }
                // 2) 报文号（宽容匹配 nes006 / NES.006.001 / ces_004）
                dict.findMessage(trimmed)?.let { return dict.shortInlineLabel(it.name) }
                // 3) CPES 码值（整值大小写不敏感匹配）
                dict.findCode(trimmed)?.let { return dict.shortInlineLabel(it.meaning) }
                // 4) 仿真器错误码
                dict.findErrorGuide(trimmed)?.let { return dict.shortInlineLabel(it.cause) }
                return null
            }

            private fun addHint(sink: InlayHintsSink, offset: Int, text: String) {
                val presentation = factory.roundWithBackground(factory.smallText(" $text "))
                sink.addInlineElement(offset, relatesToPrecedingText = true, presentation = presentation, placeAtTheEndOfLine = false)
            }
        }
    }
}

/**
 * XML 文件行内中文翻译提供器（F-16 XML 标签名 + F-01 文本节点码值与报文号）。
 */
@Suppress("UnstableApiUsage")
class CpesXmlInlayHintsProvider : InlayHintsProvider<NoSettings> {
    override val key: SettingsKey<NoSettings> = SettingsKey("cpes.companion.xml.inlay")
    override val name: String = "CPES XML 标签与码值中文翻译"
    override val previewText: String = """
        <DraftBasicInf>
          <BnedMtmrk>EM01</BnedMtmrk>
          <SgnUpMk>SU00</SgnUpMk>
        </DraftBasicInf>
    """.trimIndent()
    override val group: InlayGroup = InlayGroup.VALUES_GROUP

    override fun createSettings(): NoSettings = NoSettings()

    override fun createConfigurable(settings: NoSettings): ImmediateConfigurable =
        object : ImmediateConfigurable {
            override fun createComponent(listener: ChangeListener): JComponent = JPanel()
        }

    override fun getCollectorFor(
        file: PsiFile,
        editor: Editor,
        settings: NoSettings,
        sink: InlayHintsSink
    ): InlayHintsCollector {
        val project = file.project
        val compSettings = CpesCompanionSettings.getInstance(project)
        val dict = CpesDictionaryService.getInstance(project)

        return object : FactoryInlayHintsCollector(editor) {
            override fun collect(element: PsiElement, editor: Editor, sink: InlayHintsSink): Boolean {
                if (!compSettings.isInlayHintsEnabled()) return false
                if (element is XmlComment) return true
                when (element) {
                    is XmlTag -> {
                        val tagInfo = dict.findXmlTagMeaning(element.localName) ?: return true
                        val startTagEnd = element.children.firstOrNull {
                            it.node.elementType == XmlTokenType.XML_TAG_END ||
                                it.node.elementType == XmlTokenType.XML_EMPTY_ELEMENT_END
                        } ?: return true
                        val presentation = factory.roundWithBackground(
                            factory.smallText(" ${dict.shortInlineLabel(tagInfo.second)} ")
                        )
                        sink.addInlineElement(
                            startTagEnd.textRange.endOffset,
                            relatesToPrecedingText = true,
                            presentation = presentation,
                            placeAtTheEndOfLine = false
                        )
                    }
                    is XmlText -> {
                        val trimmed = element.text.trim()
                        if (trimmed.isEmpty() || trimmed.length > 40) return true
                        val hint = dict.findMessage(trimmed)?.let { dict.shortInlineLabel(it.name) }
                            ?: dict.findCode(trimmed)?.let { dict.shortInlineLabel(it.meaning) }
                            ?: return true
                        val presentation = factory.roundWithBackground(factory.smallText(" $hint "))
                        sink.addInlineElement(
                            element.textRange.endOffset,
                            relatesToPrecedingText = true,
                            presentation = presentation,
                            placeAtTheEndOfLine = false
                        )
                    }
                }
                return true
            }
        }
    }
}
