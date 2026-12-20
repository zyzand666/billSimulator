package com.finance.cpes.companion.editor

import com.finance.cpes.companion.dictionary.CpesDictionaryService
import com.intellij.codeInsight.completion.CompletionContributor
import com.intellij.codeInsight.completion.CompletionParameters
import com.intellij.codeInsight.completion.CompletionProvider
import com.intellij.codeInsight.completion.CompletionResultSet
import com.intellij.codeInsight.completion.CompletionType
import com.intellij.codeInsight.lookup.LookupElementBuilder
import com.intellij.patterns.PlatformPatterns
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.xml.XmlText
import com.intellij.util.ProcessingContext

/**
 * F-01 CPES 码值与标准报文号输入补全（在 Java 字符串字面量与 XML 文本中生效）。
 */
class CpesCompletionContributor : CompletionContributor() {
    init {
        extend(
            CompletionType.BASIC,
            PlatformPatterns.psiElement(),
            object : CompletionProvider<CompletionParameters>() {
                override fun addCompletions(
                    parameters: CompletionParameters,
                    context: ProcessingContext,
                    result: CompletionResultSet
                ) {
                    val position = parameters.position
                    val inString = PsiTreeUtil.getParentOfType(position, PsiLiteralExpression::class.java, false) != null
                    val inXmlText = PsiTreeUtil.getParentOfType(position, XmlText::class.java, false) != null
                    if (!inString && !inXmlText) return

                    val prefix = result.prefixMatcher.prefix.trim()
                    if (prefix.length < 2) return

                    val dict = CpesDictionaryService.getInstance(position.project)
                    val upperPrefix = prefix.uppercase()
                    if (upperPrefix.matches(Regex("^[A-Z]{2,3}[._-]?[0-9]{0,3}.*"))) {
                        for (msg in dict.allMessages()) {
                            val compact = msg.code.replace(".", "")
                            if (msg.code.startsWith(upperPrefix) || compact.startsWith(upperPrefix.replace(".", ""))) {
                                result.addElement(
                                    LookupElementBuilder.create(msg.code)
                                        .withLookupString(compact)
                                        .withLookupString(compact.lowercase())
                                        .withTailText("  ${msg.name}", true)
                                        .withTypeText("CPES ${msg.defaultDirection}", true)
                                )
                            }
                        }
                        for (code in dict.allCodes()) {
                            if (code.code.startsWith(upperPrefix)) {
                                result.addElement(
                                    LookupElementBuilder.create(code.code)
                                        .withLookupString(code.code.lowercase())
                                        .withTailText("  ${code.meaning}", true)
                                        .withTypeText(code.group, true)
                                )
                            }
                        }
                    }
                }
            }
        )
    }
}
