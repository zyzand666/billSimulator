package com.finance.cpes.companion.console

import com.finance.cpes.companion.dictionary.CpesDictionaryService
import com.finance.cpes.companion.toolwindow.CpesToolWindowService
import com.intellij.execution.filters.ConsoleFilterProvider
import com.intellij.execution.filters.Filter
import com.intellij.execution.filters.HyperlinkInfo
import com.intellij.openapi.project.Project

/**
 * F-04 Console 日志超链接过滤器：
 * 自动识别 33 位 MsgId、30 位票据包号及仿真器错误码并转为蓝色可点击超链接，直达右侧 CPES 实时透视。
 */
class CpesConsoleFilterProvider : ConsoleFilterProvider {
    override fun getDefaultFilters(project: Project): Array<Filter> = arrayOf(CpesConsoleFilter(project))
}

class CpesConsoleFilter(private val project: Project) : Filter {
    private val msgIdRegex = Regex("(?<!\\d)\\d{33}(?!\\d)")
    private val packageNoRegex = Regex("(?<!\\d)\\d{30}(?!\\d)")
    private val errorCodeRegex = Regex("\\b[A-Z][A-Z0-9]{2,}(?:_[A-Z0-9]{2,}){1,5}\\b")

    override fun applyFilter(line: String, entireLength: Int): Filter.Result? {
        val lineStartOffset = entireLength - line.length
        val items = ArrayList<Filter.ResultItem>()

        // 1) 33 位 MsgId
        msgIdRegex.findAll(line).forEach { m ->
            val msgId = m.value
            items.add(
                Filter.ResultItem(
                    lineStartOffset + m.range.first,
                    lineStartOffset + m.range.last + 1,
                    HyperlinkInfo { p ->
                        CpesToolWindowService.getInstance(p).inspectMessageByMsgId(msgId)
                    }
                )
            )
        }

        // 2) 30 位票据包号
        packageNoRegex.findAll(line).forEach { m ->
            val pkgNo = m.value
            items.add(
                Filter.ResultItem(
                    lineStartOffset + m.range.first,
                    lineStartOffset + m.range.last + 1,
                    HyperlinkInfo { p ->
                        CpesToolWindowService.getInstance(p).inspectBillByPackageNo(pkgNo, null)
                    }
                )
            )
        }

        // 3) 仿真器错误码（如 DVP_ON_HOLIDAY / XML_BOM_INVALID）
        val dict = CpesDictionaryService.getInstance(project)
        errorCodeRegex.findAll(line).forEach { m ->
            val guide = dict.findErrorGuide(m.value) ?: return@forEach
            items.add(
                Filter.ResultItem(
                    lineStartOffset + m.range.first,
                    lineStartOffset + m.range.last + 1,
                    HyperlinkInfo { p ->
                        CpesToolWindowService.getInstance(p).inspectErrorGuide(guide)
                    }
                )
            )
        }

        return if (items.isEmpty()) null else Filter.Result(items)
    }
}
