package com.finance.cpes.companion.dictionary

import com.finance.cpes.companion.client.SimulatorHttpClient
import com.finance.cpes.companion.config.CpesCompanionSettings
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap

/**
 * CPES V1.4 权威词典与宽容识别引擎（供 F-01 / F-02 / F-16 / F-18 共享）。
 *
 * 内置完整离线 JSON 词典，无网络也可瞬间工作；连上仿真器后自动拉取 `/api/ide/dictionary` 增量更新。
 */
@Service(Service.Level.PROJECT)
class CpesDictionaryService(private val project: Project) {

    data class MessageEntry(
        val code: String,
        val name: String,
        val family: String,
        val summary: String,
        val hasUpSchema: Boolean,
        val hasDownSchema: Boolean,
        val defaultDirection: String
    )

    data class CodeEntry(
        val code: String,
        val group: String,
        val meaning: String
    )

    data class ErrorGuide(
        val code: String,
        val cause: String,
        val fix: String
    )

    private val messagesByCode = ConcurrentHashMap<String, MessageEntry>()
    private val shortToFullMessage = ConcurrentHashMap<String, String>()
    private val codesByLower = ConcurrentHashMap<String, CodeEntry>()
    private val xmlTagsByLower = ConcurrentHashMap<String, Pair<String, String>>()
    private val errorGuidesByUpper = ConcurrentHashMap<String, ErrorGuide>()

    @Volatile
    var dictionaryVersion: String = "offline"
        private set

    init {
        loadBundledDictionary()
    }

    private fun loadBundledDictionary() {
        val stream = javaClass.classLoader.getResourceAsStream("dictionary/cpes-v14-dictionary.json")
            ?: return
        stream.use { input ->
            val root = Gson().fromJson(
                InputStreamReader(input, StandardCharsets.UTF_8),
                JsonObject::class.java
            )
            if (root != null) {
                applyDictionaryJson(root)
            }
        }
    }

    fun refreshFromSimulatorAsync() {
        ApplicationManager.getApplication().executeOnPooledThread {
            val json = SimulatorHttpClient.getInstance(project).fetchDictionary()
            if (json != null) {
                applyDictionaryJson(json)
            }
        }
    }

    fun applyDictionaryJson(root: JsonObject) {
        root.get("version")?.asString?.let { dictionaryVersion = it }
        root.getAsJsonArray("messages")?.forEach { elem ->
            if (!elem.isJsonObject) return@forEach
            val obj = elem.asJsonObject
            val code = obj.get("code")?.asString?.trim()?.uppercase().orEmpty()
            if (code.isEmpty()) return@forEach
            val entry = MessageEntry(
                code = code,
                name = obj.get("name")?.asString.orEmpty(),
                family = obj.get("family")?.asString.orEmpty(),
                summary = obj.get("summary")?.asString.orEmpty(),
                hasUpSchema = obj.get("hasUpSchema")?.asBoolean ?: false,
                hasDownSchema = obj.get("hasDownSchema")?.asBoolean ?: false,
                defaultDirection = obj.get("defaultDirection")?.asString.orEmpty()
            )
            messagesByCode[code] = entry
            val lastDot = code.lastIndexOf('.')
            if (lastDot > 0) {
                shortToFullMessage[code.substring(0, lastDot)] = code
            }
        }
        root.getAsJsonObject("codes")?.entrySet()?.forEach { (_, elem) ->
            if (!elem.isJsonObject) return@forEach
            val obj = elem.asJsonObject
            val code = obj.get("code")?.asString?.trim().orEmpty()
            if (code.isNotEmpty()) {
                codesByLower[code.lowercase()] = CodeEntry(
                    code = code,
                    group = obj.get("group")?.asString.orEmpty(),
                    meaning = obj.get("meaning")?.asString.orEmpty()
                )
            }
        }
        root.getAsJsonObject("xmlTags")?.entrySet()?.forEach { (tag, valElem) ->
            val meaning = valElem.asString.orEmpty()
            if (tag.isNotBlank() && meaning.isNotBlank()) {
                xmlTagsByLower[tag.lowercase()] = tag to meaning
            }
        }
        root.getAsJsonObject("errorCodes")?.entrySet()?.forEach { (errCode, elem) ->
            if (!elem.isJsonObject) return@forEach
            val obj = elem.asJsonObject
            errorGuidesByUpper[errCode.uppercase()] = ErrorGuide(
                code = obj.get("code")?.asString ?: errCode,
                cause = obj.get("cause")?.asString.orEmpty(),
                fix = obj.get("fix")?.asString.orEmpty()
            )
        }
    }

    /**
     * 宽容报文号归一化：兼容大小写、无点号、无版本号、下划线、连字符。
     * 例：`nes006` / `NES_006` / `nes-006-001` / `ces004002` -> 标准报文号。
     */
    fun normalizeMessageCode(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        val m = LOOSE_MESSAGE_EXACT.matchEntire(trimmed) ?: return null
        val family = m.groupValues[1].uppercase()
        if (family !in KNOWN_FAMILIES) return null
        val num = m.groupValues[2]
        val ver = m.groupValues[3]
        if (ver.isNotEmpty()) {
            val full = "$family.$num.$ver"
            return if (messagesByCode.containsKey(full) || family in KNOWN_FAMILIES) full else null
        }
        val shortKey = "$family.$num"
        shortToFullMessage[shortKey]?.let { return it }
        val defaultVer = when (family) {
            "NES", "PKM", "PAM" -> "001"
            "CES", "CAS", "CCM" -> "002"
            else -> "001"
        }
        return "$shortKey.$defaultVer"
    }

    /**
     * 从驼峰/下划线类名、方法名或常量名中提取标准报文号（供 F-02 ⚡ 小闪电）。
     * 例：`Nes006Handler`、`handleCim004Downlink`、`CES_004_QUOTE` -> `NES.006.001` 等。
     */
    fun extractMessageCodeFromIdentifier(identifier: String?): String? {
        if (identifier.isNullOrBlank()) return null
        val m = IDENTIFIER_MESSAGE_FRAGMENT.find(identifier) ?: return null
        val family = m.groupValues[1].uppercase()
        if (family !in KNOWN_FAMILIES) return null
        val num = m.groupValues[2]
        val ver = m.groupValues[3]
        val raw = if (ver.isNotEmpty()) "$family.$num.$ver" else "$family.$num"
        return normalizeMessageCode(raw)
    }

    fun findMessage(raw: String?): MessageEntry? {
        val normalized = normalizeMessageCode(raw) ?: return null
        return messagesByCode[normalized]
    }

    fun findCode(raw: String?): CodeEntry? {
        if (raw.isNullOrBlank()) return null
        val lower = raw.trim().lowercase()
        if (isIgnored(lower)) return null
        val alias = CpesCompanionSettings.getInstance(project).allCustomAliasesLowercase()[lower]
        if (alias != null) {
            return CodeEntry(raw.trim(), "项目自定义", alias)
        }
        return codesByLower[lower]
    }

    fun findCodesInSameGroup(group: String): List<CodeEntry> =
        codesByLower.values.filter { it.group == group }.sortedBy { it.code }

    /**
     * 大小写不敏感查找 CPES XML 标签或 Java DTO 驼峰字段/getter/setter 的中文释义（F-16）。
     */
    fun findXmlTagMeaning(rawName: String?): Pair<String, String>? {
        if (rawName.isNullOrBlank()) return null
        val stripped = stripAccessorPrefix(rawName.trim())
        val lower = stripped.lowercase()
        if (lower.length < 3 || isIgnored(lower)) return null
        val custom = CpesCompanionSettings.getInstance(project).allCustomAliasesLowercase()[lower]
        if (custom != null) {
            return stripped to custom
        }
        return xmlTagsByLower[lower]
    }

    fun findErrorGuide(raw: String?): ErrorGuide? {
        if (raw.isNullOrBlank()) return null
        return errorGuidesByUpper[raw.trim().uppercase()]
    }

    fun allMessages(): List<MessageEntry> = messagesByCode.values.sortedBy { it.code }

    fun allCodes(): List<CodeEntry> = codesByLower.values.sortedBy { it.code }

    fun allErrorCodes(): Collection<ErrorGuide> = errorGuidesByUpper.values

    /**
     * 行内淡灰译文超长截断至 8 字以内（D-022）。
     */
    fun shortInlineLabel(text: String, maxChars: Int = 8): String {
        val clean = text.substringBefore('（').substringBefore('(').trim()
        return if (clean.length <= maxChars) clean else clean.take(maxChars - 1) + "…"
    }

    private fun stripAccessorPrefix(name: String): String {
        return when {
            name.length > 3 && (name.startsWith("get") || name.startsWith("set")) && name[3].isUpperCase() ->
                name.substring(3)
            name.length > 2 && name.startsWith("is") && name[2].isUpperCase() ->
                name.substring(2)
            else -> name
        }
    }

    private fun isIgnored(lowerToken: String): Boolean =
        lowerToken in CpesCompanionSettings.getInstance(project).allIgnoredTokensLowercase()

    companion object {
        private val KNOWN_FAMILIES = setOf(
            "NES", "CIM", "CAS", "CES", "CCM", "PKM", "MEM", "PAM", "PAY", "CPP", "CPR", "CBS", "NCP"
        )
        internal val LOOSE_MESSAGE_EXACT =
            Regex("(?i)^([a-z]{3})[._-]?([0-9]{3})(?:[._-]?([0-9]{3}))?$")
        internal val IDENTIFIER_MESSAGE_FRAGMENT =
            Regex("(?:^|[^A-Za-z]|(?<=[a-z])(?=[A-Z]))(?i:(NES|CIM|CAS|CES|CCM|PKM|MEM|PAM))[._-]?([0-9]{3})(?:[._-]?([0-9]{3}))?(?![0-9])")

        fun getInstance(project: Project): CpesDictionaryService =
            project.getService(CpesDictionaryService::class.java)
    }
}
