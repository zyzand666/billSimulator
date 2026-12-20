package com.finance.cpes.companion.editor

import com.finance.cpes.companion.client.SimulatorHttpClient
import com.finance.cpes.companion.config.CpesCompanionSettings
import com.finance.cpes.companion.dictionary.CpesDictionaryService
import com.finance.cpes.companion.toolwindow.CpesToolWindowService
import com.intellij.codeInsight.daemon.GutterIconNavigationHandler
import com.intellij.codeInsight.daemon.LineMarkerInfo
import com.intellij.codeInsight.daemon.LineMarkerProvider
import com.intellij.icons.AllIcons
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.ui.popup.PopupStep
import com.intellij.openapi.ui.popup.util.BaseListPopupStep
import com.intellij.psi.PsiAnnotation
import com.intellij.psi.PsiClass
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiField
import com.intellij.psi.PsiLiteralExpression
import com.intellij.psi.PsiMethod
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.xml.XmlTag
import com.intellij.psi.xml.XmlText
import com.intellij.ui.awt.RelativePoint
import java.awt.event.MouseEvent

/**
 * F-02 Java 代码行号旁 ⚡ 小闪电触发器：
 * - 识别类/方法名（如 Nes006Handler / handleCim004）、注解路由（@Service/@MsgHandler）与常量定义；
 * - 同一类/方法内对同一报文号严格去重，仅挂 1 个 ⚡（D-023）；
 * - 集成官方 XSD 样例速查、合规 SM2 模拟下行推送、DTO 与官方 XSD 字段/顺序静态体检及联调控制台入口。
 */
class CpesJavaLineMarkerProvider : LineMarkerProvider {
    override fun getLineMarkerInfo(element: PsiElement): LineMarkerInfo<*>? = null

    override fun collectSlowLineMarkers(
        elements: MutableList<out PsiElement>,
        result: MutableCollection<in LineMarkerInfo<*>>
    ) {
        if (elements.isEmpty()) return
        val project = elements.first().project
        val dict = CpesDictionaryService.getInstance(project)
        val seenKeys = HashSet<String>()

        for (element in elements) {
            val pair = detectAnchorAndMessageCode(element, dict) ?: continue
            val (anchor, code) = pair
            val ownerClass = PsiTreeUtil.getParentOfType(element, PsiClass::class.java, false)
            val dedupKey = "${ownerClass?.qualifiedName ?: element.containingFile?.name}::$code"
            if (!seenKeys.add(dedupKey)) continue

            val meta = dict.findMessage(code)
            val tooltip = if (meta != null) {
                "CPES ⚡ ${meta.code}（${meta.name}）：点击查看 XSD 样例、静态体检 DTO 或触发联调动作"
            } else {
                "CPES ⚡ $code：点击查看 XSD 样例或触发联调动作"
            }
            val navHandler = GutterIconNavigationHandler<PsiElement> { mouseEvent, _ ->
                CpesLightningMenu.show(project, code, mouseEvent, ownerClass)
            }
            result.add(
                LineMarkerInfo(
                    anchor,
                    anchor.textRange,
                    AllIcons.Actions.Lightning,
                    { tooltip },
                    navHandler,
                    GutterIconRenderer.Alignment.RIGHT,
                    { "CPES $code" }
                )
            )
        }
    }

    private fun detectAnchorAndMessageCode(
        element: PsiElement,
        dict: CpesDictionaryService
    ): Pair<PsiElement, String>? {
        return when (element) {
            is PsiClass -> {
                val anchor = element.nameIdentifier ?: return null
                val code = dict.extractMessageCodeFromIdentifier(element.name) ?: return null
                anchor to code
            }
            is PsiMethod -> {
                val anchor = element.nameIdentifier ?: return null
                val code = dict.extractMessageCodeFromIdentifier(element.name) ?: return null
                anchor to code
            }
            is PsiField -> {
                val anchor = element.nameIdentifier
                val initStr = (element.initializer as? PsiLiteralExpression)?.value as? String
                val code = dict.normalizeMessageCode(initStr)
                    ?: dict.extractMessageCodeFromIdentifier(element.name)
                    ?: return null
                anchor to code
            }
            is PsiAnnotation -> {
                val nameRef = element.nameReferenceElement ?: return null
                val code = element.parameterList.attributes.asSequence()
                    .mapNotNull { (it.value as? PsiLiteralExpression)?.value as? String }
                    .mapNotNull { dict.normalizeMessageCode(it) ?: dict.extractMessageCodeFromIdentifier(it) }
                    .firstOrNull() ?: return null
                nameRef to code
            }
            else -> null
        }
    }
}

/**
 * F-02 XML 文件行号旁 ⚡ 小闪电触发器（识别 `<MesgType>` / 文件名中的报文号）。
 */
class CpesXmlLineMarkerProvider : LineMarkerProvider {
    override fun getLineMarkerInfo(element: PsiElement): LineMarkerInfo<*>? = null

    override fun collectSlowLineMarkers(
        elements: MutableList<out PsiElement>,
        result: MutableCollection<in LineMarkerInfo<*>>
    ) {
        if (elements.isEmpty()) return
        val project = elements.first().project
        val dict = CpesDictionaryService.getInstance(project)
        val seenCodes = HashSet<String>()

        for (element in elements) {
            if (element is XmlTag && element.localName == "Document") {
                val fileCode = dict.extractMessageCodeFromIdentifier(element.containingFile?.name)
                if (fileCode != null && seenCodes.add(fileCode)) {
                    val anchor = element.firstChild ?: element
                    result.add(createMarker(project, anchor, fileCode, dict))
                }
            } else if (element is XmlText) {
                val code = dict.normalizeMessageCode(element.text.trim()) ?: continue
                if (!seenCodes.add(code)) continue
                result.add(createMarker(project, element, code, dict))
            }
        }
    }

    private fun createMarker(
        project: Project,
        anchor: PsiElement,
        code: String,
        dict: CpesDictionaryService
    ): LineMarkerInfo<PsiElement> {
        val meta = dict.findMessage(code)
        val tooltip = "CPES ⚡ $code${if (meta != null) "（${meta.name}）" else ""}：点击查看样例或推送下行"
        return LineMarkerInfo(
            anchor,
            anchor.textRange,
            AllIcons.Actions.Lightning,
            { tooltip },
            { mouseEvent, _ -> CpesLightningMenu.show(project, code, mouseEvent, null) },
            GutterIconRenderer.Alignment.RIGHT,
            { "CPES $code" }
        )
    }
}

/**
 * ⚡ 小闪电统一动作菜单。
 */
object CpesLightningMenu {
    fun show(
        project: Project,
        messageCode: String,
        mouseEvent: MouseEvent? = null,
        ownerClass: PsiClass? = null
    ) {
        val dict = CpesDictionaryService.getInstance(project)
        val meta = dict.findMessage(messageCode)
        val settings = CpesCompanionSettings.getInstance(project)
        val channel = settings.effectiveChannelCode().ifBlank { "100596" }

        val actions = mutableListOf<String>()
        actions.add("查看标准 XML 样例与核心字段速查")
        if (meta == null || meta.hasDownSchema) {
            actions.add("向当前渠道（$channel）推送合规模拟下行")
        }
        if (ownerClass != null) {
            actions.add("静态体检当前 DTO（${ownerClass.name}）与官方 XSD 顺序一致性")
        }
        actions.add("打开联调控制台（本机工作站分流 / 待办速批 / 失败重放）")

        val title = if (meta != null) "CPES ⚡ ${meta.code} · ${meta.name}" else "CPES ⚡ $messageCode"
        val step = object : BaseListPopupStep<String>(title, actions) {
            override fun onChosen(selectedValue: String, finalChoice: Boolean): PopupStep<*>? {
                return doFinalStep {
                    when {
                        selectedValue.startsWith("查看标准") ->
                            CpesToolWindowService.getInstance(project).inspectMessageSample(messageCode)
                        selectedValue.startsWith("向当前渠道") ->
                            triggerDownlink(project, messageCode, channel)
                        selectedValue.startsWith("静态体检") && ownerClass != null ->
                            CpesToolWindowService.getInstance(project).inspectDtoXsdCheck(ownerClass, messageCode)
                        selectedValue.startsWith("打开联调控制台") ->
                            CpesToolWindowService.getInstance(project).showWorkbenchTab()
                    }
                }
            }
        }
        val popup = JBPopupFactory.getInstance().createListPopup(step)
        if (mouseEvent != null) {
            popup.show(RelativePoint(mouseEvent))
        } else {
            popup.showCenteredInCurrentWindow(project)
        }
    }

    private fun triggerDownlink(project: Project, messageCode: String, channelCode: String) {
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val res = SimulatorHttpClient.getInstance(project)
                    .triggerSampleDownlink(messageCode, channelCode)
                val msgId = res.get("messageId")?.asString.orEmpty()
                val outboxId = res.get("outboxId")?.asString.orEmpty()
                val endpoint = res.get("endpointUrl")?.asString.orEmpty()
                val prettyXml = res.get("prettyXml")?.asString.orEmpty()
                ApplicationManager.getApplication().invokeLater {
                    CpesToolWindowService.getInstance(project).showTriggeredDownlinkResult(
                        messageCode = messageCode,
                        messageId = msgId,
                        channelCode = channelCode,
                        outboxId = outboxId,
                        endpointUrl = endpoint,
                        prettyXml = prettyXml
                    )
                }
            } catch (ex: Exception) {
                ApplicationManager.getApplication().invokeLater {
                    Messages.showErrorDialog(
                        project,
                        "触发 $messageCode 模拟下行失败：\n${ex.message}",
                        "CPES Companion"
                    )
                }
            }
        }
    }
}
