package com.finance.cpes.companion.search

import com.finance.cpes.companion.dictionary.CpesDictionaryService
import com.finance.cpes.companion.dictionary.CpesOnboardingCacheService
import com.finance.cpes.companion.toolwindow.CpesToolWindowService
import com.intellij.icons.AllIcons
import com.intellij.ide.actions.searcheverywhere.SearchEverywhereContributor
import com.intellij.ide.actions.searcheverywhere.SearchEverywhereContributorFactory
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.project.Project
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.SimpleTextAttributes
import com.intellij.util.Processor
import javax.swing.JList
import javax.swing.ListCellRenderer

/**
 * F-18 / Batch 3 增强：双击 Shift（Search Everywhere）全局直查仿真器：
 * 支持 30 位票号、33 位 MsgId、已报备企业/机构/渠道/电票账户（Onboarding）、报文规范、码值与错误码检索。
 */
class CpesSearchEverywhereContributorFactory : SearchEverywhereContributorFactory<CpesSearchItem> {
    override fun createContributor(initEvent: AnActionEvent): SearchEverywhereContributor<CpesSearchItem> =
        CpesSearchEverywhereContributor(initEvent.project)
}

sealed class CpesSearchItem(val title: String, val subtitle: String, val tag: String) {
    class LiveBill(val packageNo: String) :
        CpesSearchItem(packageNo, "实时查询仿真器票据主档与流转链路（支持一键认领本机）", "票据")

    class LiveMessage(val msgId: String) :
        CpesSearchItem(msgId, "实时查询仿真器实景因果泳道、191B 报头与 XML", "报文")

    class SubjectSpec(val entry: CpesOnboardingCacheService.SubjectEntry) :
        CpesSearchItem(
            entry.name,
            buildString {
                append("渠道 ${entry.channelCode}")
                if (entry.participantCode.isNotBlank()) append(" · 机构 ${entry.participantCode}")
                if (entry.socCode.isNotBlank()) append(" · 信用码 ${entry.socCode}")
                if (entry.ticketAccounts.isNotEmpty()) append(" · 电票户 ${entry.ticketAccounts.first()}")
            },
            if (entry.kind == "BRANCH") "参与机构" else "报备企业"
        )

    class MessageSpec(val entry: CpesDictionaryService.MessageEntry) :
        CpesSearchItem(entry.code, "${entry.name} · ${entry.summary}", entry.family)

    class CodeSpec(val entry: CpesDictionaryService.CodeEntry) :
        CpesSearchItem(entry.code, "${entry.group}：${entry.meaning}", "码值")

    class ErrorSpec(val guide: CpesDictionaryService.ErrorGuide) :
        CpesSearchItem(guide.code, guide.cause, "错误码")
}

class CpesSearchEverywhereContributor(private val project: Project?) :
    SearchEverywhereContributor<CpesSearchItem> {

    override fun getSearchProviderId(): String = "CpesCompanionSearchEverywhere"
    override fun getGroupName(): String = "CPES"
    override fun getSortWeight(): Int = 350
    override fun showInFindResults(): Boolean = false
    override fun isShownInSeparateTab(): Boolean = true

    override fun fetchElements(
        pattern: String,
        progressIndicator: ProgressIndicator,
        consumer: Processor<in CpesSearchItem>
    ) {
        val proj = project ?: return
        val q = pattern.trim()
        if (q.length < 2) return

        // 1) 精确 33 位 MsgId
        if (q.matches(Regex("^\\d{33}$"))) {
            if (!consumer.process(CpesSearchItem.LiveMessage(q))) return
        }
        // 2) 精确 30 位票据包号
        if (q.matches(Regex("^\\d{30}$"))) {
            if (!consumer.process(CpesSearchItem.LiveBill(q))) return
        }

        val lower = q.lowercase()
        var count = 0

        // 3) 匹配联调主体与账户（来自 /api/system/onboarding 缓存）
        val subjects = CpesOnboardingCacheService.getInstance(proj).getSubjects()
        for (subj in subjects) {
            if (progressIndicator.isCanceled) return
            val matches = subj.name.lowercase().contains(lower)
                || subj.channelCode.contains(lower)
                || subj.channelName.lowercase().contains(lower)
                || subj.participantCode.contains(lower)
                || subj.socCode.lowercase().contains(lower)
                || subj.ticketAccounts.any { it.lowercase().contains(lower) }
                || subj.settlementAccounts.any { it.lowercase().contains(lower) }
            if (matches) {
                if (!consumer.process(CpesSearchItem.SubjectSpec(subj))) return
                if (++count >= 10) break
            }
        }

        val dict = CpesDictionaryService.getInstance(proj)
        val normalizedMsg = dict.normalizeMessageCode(q)

        // 4) 匹配报文（支持宽容写法与中文名）
        for (msg in dict.allMessages()) {
            if (progressIndicator.isCanceled) return
            val matches = msg.code.equals(normalizedMsg, ignoreCase = true)
                || msg.code.lowercase().contains(lower)
                || msg.code.replace(".", "").lowercase().contains(lower)
                || msg.name.lowercase().contains(lower)
                || msg.summary.lowercase().contains(lower)
            if (matches) {
                if (!consumer.process(CpesSearchItem.MessageSpec(msg))) return
                if (++count >= 22) break
            }
        }

        // 5) 匹配码值
        for (code in dict.allCodes()) {
            if (progressIndicator.isCanceled) return
            if (code.code.lowercase().contains(lower)
                || code.meaning.lowercase().contains(lower)
                || code.group.lowercase().contains(lower)
            ) {
                if (!consumer.process(CpesSearchItem.CodeSpec(code))) return
                if (++count >= 30) break
            }
        }

        // 6) 匹配错误码
        for (err in dict.allErrorCodes()) {
            if (progressIndicator.isCanceled) return
            if (err.code.lowercase().contains(lower) || err.cause.lowercase().contains(lower)) {
                if (!consumer.process(CpesSearchItem.ErrorSpec(err))) return
                if (++count >= 36) break
            }
        }
    }

    override fun processSelectedItem(selected: CpesSearchItem, modifiers: Int, searchText: String): Boolean {
        val proj = project ?: return false
        val tw = CpesToolWindowService.getInstance(proj)
        when (selected) {
            is CpesSearchItem.LiveBill -> tw.inspectBillByPackageNo(selected.packageNo, null)
            is CpesSearchItem.LiveMessage -> tw.inspectMessageByMsgId(selected.msgId)
            is CpesSearchItem.SubjectSpec -> tw.inspectSubjectEntry(selected.entry)
            is CpesSearchItem.MessageSpec -> tw.inspectMessageSample(selected.entry.code)
            is CpesSearchItem.CodeSpec -> tw.inspectCodeEntry(selected.entry)
            is CpesSearchItem.ErrorSpec -> tw.inspectErrorGuide(selected.guide)
        }
        return true
    }

    override fun getElementsRenderer(): ListCellRenderer<in CpesSearchItem> {
        return object : ColoredListCellRenderer<CpesSearchItem>() {
            override fun customizeCellRenderer(
                list: JList<out CpesSearchItem>,
                value: CpesSearchItem?,
                index: Int,
                selected: Boolean,
                hasFocus: Boolean
            ) {
                if (value == null) return
                icon = when (value) {
                    is CpesSearchItem.LiveBill -> AllIcons.Actions.Preview
                    is CpesSearchItem.LiveMessage -> AllIcons.Actions.Find
                    is CpesSearchItem.SubjectSpec -> AllIcons.General.User
                    is CpesSearchItem.MessageSpec -> AllIcons.Actions.Lightning
                    is CpesSearchItem.CodeSpec -> AllIcons.Nodes.Constant
                    is CpesSearchItem.ErrorSpec -> AllIcons.General.Warning
                }
                append("[${value.tag}] ", SimpleTextAttributes.GRAYED_BOLD_ATTRIBUTES)
                append(value.title, SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
                if (value.subtitle.isNotBlank()) {
                    append("   ${value.subtitle}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
                }
            }
        }
    }

    override fun getDataForItem(element: CpesSearchItem, dataId: String): Any? = null
}
