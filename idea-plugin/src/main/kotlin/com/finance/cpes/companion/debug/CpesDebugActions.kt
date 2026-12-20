package com.finance.cpes.companion.debug

import com.finance.cpes.companion.toolwindow.CpesToolWindowService
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.ui.Messages
import com.intellij.xdebugger.frame.XCompositeNode
import com.intellij.xdebugger.frame.XFullValueEvaluator
import com.intellij.xdebugger.frame.XValueChildrenList
import com.intellij.xdebugger.frame.XValueNode
import com.intellij.xdebugger.frame.XValuePlace
import com.intellij.xdebugger.frame.presentation.XValuePresentation
import com.intellij.xdebugger.impl.ui.tree.actions.XDebuggerTreeActionBase
import com.intellij.xdebugger.impl.ui.tree.nodes.XValueNodeImpl
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.Icon

/**
 * F-05 / Batch 2 增强：Debug 变量右键「透视仿真器实时票据 / 报文」：
 * - 自动识别 33 位 MsgId（拉取实景因果泳道与 XML）或 30 位票据包号（拉取子票主从卡片）；
 * - 既支持直接右键 String 变量，也支持右键业务对象自动浅层探测内部 MsgId / 票号 / 子票区间字段。
 */
class CpesDebugInspectBillAction : AnAction() {
    private val msgIdRegex = Regex("(?<!\\d)\\d{33}(?!\\d)")
    private val billNoRegex = Regex("(?<!\\d)\\d{30}(?!\\d)")
    private val msgIdPriorityNames = setOf(
        "msgid", "messageid", "orgnlmsgid", "originalmessageid", "businessmsgid", "reqmsgid"
    )
    private val billPriorityNames = setOf(
        "cdno", "billno", "packageno", "draftno", "businesspackageno", "billpackageno"
    )
    private val subrangeFieldNames = setOf(
        "cdrange", "subrange", "recrange", "billrange", "subrangestart", "subrangeend"
    )

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val node: XValueNodeImpl = XDebuggerTreeActionBase.getSelectedNode(e.dataContext) ?: return
        val rawValue = node.rawValue ?: node.valuePresentation?.let { extractPresentationText(it) }.orEmpty()

        // 情况 A1：当前变量自身即为 33 位 MsgId
        msgIdRegex.find(rawValue)?.value?.let { msgId ->
            CpesToolWindowService.getInstance(project).inspectMessageByMsgId(msgId)
            return
        }

        // 情况 A2：当前变量自身即为 30 位票据包号
        billNoRegex.find(rawValue)?.value?.let { pkgNo ->
            CpesToolWindowService.getInstance(project).inspectBillByPackageNo(pkgNo, null)
            return
        }

        // 情况 B：业务对象，浅层扫描其子字段自动定位 30 位票号或 33 位 MsgId
        val inspectedValues = ConcurrentHashMap<String, String>()
        node.valueContainer.computeChildren(object : XCompositeNode {
            override fun addChildren(children: XValueChildrenList, last: Boolean) {
                val count = children.size()
                if (count == 0) {
                    if (last) {
                        ApplicationManager.getApplication().invokeLater {
                            Messages.showWarningDialog(
                                project,
                                "未在变量 [${node.name}] 及其子字段中发现 30 位票据包号或 33 位 MsgId。",
                                "CPES Companion"
                            )
                        }
                    }
                    return
                }
                val remaining = AtomicInteger(count)
                for (i in 0 until count) {
                    val fieldName = children.getName(i)
                    val childValue = children.getValue(i)
                    childValue.computePresentation(object : XValueNode {
                        override fun setPresentation(icon: Icon?, type: String?, value: String, hasChildren: Boolean) {
                            inspectedValues[fieldName] = value.trim().trim('"')
                            if (remaining.decrementAndGet() == 0) {
                                resolveAndInspect(project, node.name, inspectedValues)
                            }
                        }

                        override fun setPresentation(icon: Icon?, presentation: XValuePresentation, hasChildren: Boolean) {
                            inspectedValues[fieldName] = extractPresentationText(presentation).trim().trim('"')
                            if (remaining.decrementAndGet() == 0) {
                                resolveAndInspect(project, node.name, inspectedValues)
                            }
                        }

                        override fun setFullValueEvaluator(fullValueEvaluator: XFullValueEvaluator) {}
                        override fun isObsolete(): Boolean = false
                    }, XValuePlace.TREE)
                }
            }

            override fun tooManyChildren(remaining: Int) {}
            override fun setAlreadySorted(alreadySorted: Boolean) {}
            override fun setErrorMessage(errorMessage: String) {}
            override fun setErrorMessage(errorMessage: String, link: com.intellij.xdebugger.frame.XDebuggerTreeNodeHyperlink?) {}
            override fun setMessage(message: String, icon: Icon?, attributes: com.intellij.ui.SimpleTextAttributes, link: com.intellij.xdebugger.frame.XDebuggerTreeNodeHyperlink?) {}
            override fun isObsolete(): Boolean = false
        })
    }

    private fun resolveAndInspect(
        project: com.intellij.openapi.project.Project,
        rootName: String?,
        fields: Map<String, String>
    ) {
        // 优先识别 30 位票据包号（若同时存在票号与 MsgId，业务对象通常以票据主档优先；纯报文对象则命中 MsgId）
        val billCandidate = fields.entries
            .filter { billNoRegex.containsMatchIn(it.value) && !msgIdRegex.containsMatchIn(it.value) }
            .sortedByDescending { if (it.key.lowercase() in billPriorityNames) 1 else 0 }
            .firstOrNull()

        val msgIdCandidate = fields.entries
            .filter { msgIdRegex.containsMatchIn(it.value) }
            .sortedByDescending { if (it.key.lowercase() in msgIdPriorityNames) 1 else 0 }
            .firstOrNull()

        if (billCandidate != null) {
            val pkgNo = billNoRegex.find(billCandidate.value)!!.value
            val subrangeHint = fields.entries.firstOrNull {
                it.key.lowercase() in subrangeFieldNames && it.value.isNotBlank() && it.value != "null"
            }?.value
            ApplicationManager.getApplication().invokeLater {
                CpesToolWindowService.getInstance(project).inspectBillByPackageNo(pkgNo, subrangeHint)
            }
            return
        }

        if (msgIdCandidate != null) {
            val msgId = msgIdRegex.find(msgIdCandidate.value)!!.value
            ApplicationManager.getApplication().invokeLater {
                CpesToolWindowService.getInstance(project).inspectMessageByMsgId(msgId)
            }
            return
        }

        ApplicationManager.getApplication().invokeLater {
            Messages.showWarningDialog(
                project,
                "未在对象 [$rootName] 的直接字段中探测到 30 位票据包号或 33 位 MsgId。",
                "CPES Companion"
            )
        }
    }
}

/**
 * F-03 Debug 变量右键「预检变量 XML（XSD & 191B）」。
 */
class CpesDebugPrecheckXmlAction : AnAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val node: XValueNodeImpl = XDebuggerTreeActionBase.getSelectedNode(e.dataContext) ?: return
        readFullNodeText(project, node) { text ->
            CpesToolWindowService.getInstance(project).runXmlPrecheck(
                payload = text,
                rawBase64 = Base64.getEncoder().encodeToString(text.toByteArray(StandardCharsets.UTF_8)),
                hintMessageCode = null
            )
        }
    }
}

/**
 * Batch 2 新增：Debug 变量右键「拆解 191B 传输报文（12 段报头校验 + 格式化 XML）」：
 * 兼容 String 与 byte[]（IDEA Debugger 对 byte[] 的展示如 `{123, 72, 58, ...}` 或字符串）。
 */
class CpesDebugParse191HeaderAction : AnAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val node: XValueNodeImpl = XDebuggerTreeActionBase.getSelectedNode(e.dataContext) ?: return
        readFullNodeText(project, node) { rawText ->
            val bytes = decodeDebugPayloadBytes(rawText)
            CpesToolWindowService.getInstance(project).inspect191Header(bytes)
        }
    }

    private fun decodeDebugPayloadBytes(rawText: String): ByteArray {
        val trimmed = rawText.trim()
        // 兼容 Java Debugger 中 byte[] 的 `[123, 72, 58, ...]` 或 `{123, 72, 58, ...}` 表现形式
        if ((trimmed.startsWith("[") && trimmed.endsWith("]")) ||
            (trimmed.startsWith("{") && trimmed.endsWith("}") && !trimmed.startsWith("{H:"))
        ) {
            val inner = trimmed.substring(1, trimmed.length - 1).trim()
            val parts = inner.split(',')
            if (parts.size >= 10 && parts.take(10).all { it.trim().toIntOrNull() in -128..127 }) {
                val parsed = ByteArray(parts.size)
                var allOk = true
                for (i in parts.indices) {
                    val v = parts[i].trim().toIntOrNull()
                    if (v == null || v !in -128..127) {
                        allOk = false
                        break
                    }
                    parsed[i] = v.toByte()
                }
                if (allOk) return parsed
            }
        }
        return rawText.toByteArray(StandardCharsets.UTF_8)
    }
}

private fun readFullNodeText(
    project: com.intellij.openapi.project.Project,
    node: XValueNodeImpl,
    onReady: (String) -> Unit
) {
    val evaluator = node.fullValueEvaluator
    if (evaluator != null) {
        evaluator.startEvaluation(object : XFullValueEvaluator.XFullValueEvaluationCallback {
            override fun evaluated(fullValue: String) {
                ApplicationManager.getApplication().invokeLater {
                    onReady(fullValue)
                }
            }

            override fun evaluated(fullValue: String, font: java.awt.Font?) = evaluated(fullValue)

            override fun errorOccurred(errorMessage: String) {
                ApplicationManager.getApplication().invokeLater {
                    Messages.showErrorDialog(project, "读取变量完整值失败：$errorMessage", "CPES Companion")
                }
            }

            override fun isObsolete(): Boolean = false
        })
        return
    }
    val raw = node.rawValue ?: node.valuePresentation?.let { extractPresentationText(it) }.orEmpty()
    if (raw.isEmpty()) {
        Messages.showWarningDialog(project, "当前变量值为空，无法解析。", "CPES Companion")
        return
    }
    onReady(raw)
}

private fun extractPresentationText(presentation: XValuePresentation): String {
    val sb = StringBuilder()
    presentation.renderValue(object : XValuePresentation.XValueTextRenderer {
        override fun renderValue(value: String) { sb.append(value) }
        override fun renderStringValue(value: String) { sb.append(value) }
        override fun renderNumericValue(value: String) { sb.append(value) }
        override fun renderKeywordValue(value: String) { sb.append(value) }
        override fun renderValue(value: String, key: com.intellij.openapi.editor.colors.TextAttributesKey) { sb.append(value) }
        override fun renderStringValue(value: String, additionalSpecialCharsToHighlight: String?, maxLength: Int) { sb.append(value) }
        override fun renderComment(comment: String) {}
        override fun renderSpecialSymbol(symbol: String) { sb.append(symbol) }
        override fun renderError(error: String) { sb.append(error) }
    })
    return sb.toString()
}
