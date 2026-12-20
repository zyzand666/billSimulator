package com.finance.cpes.companion.config

import com.finance.cpes.companion.dictionary.CpesDictionaryService
import com.finance.cpes.companion.notify.CpesSseEventService
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.WindowManager
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 项目级插件配置持久化 + 多套仿真器环境（DEV / ST / UAT）管理 + `.cpes-sim.json` 零配置共享加载器（F-15）。
 */
@Service(Service.Level.PROJECT)
@State(
    name = "CpesCompanionSettings",
    storages = [Storage("cpes-companion.xml")]
)
class CpesCompanionSettings(private val project: Project) :
    PersistentStateComponent<CpesCompanionSettings.StateData> {

    data class ChannelOption(
        val code: String,
        val label: String
    ) {
        override fun toString(): String = if (label.isBlank()) code else "$code ($label)"
    }

    data class SimulatorProfile(
        var name: String = "本地仿真器",
        var url: String = "http://localhost:8080",
        var defaultChannelCode: String = "100596"
    ) {
        override fun toString(): String {
            val cleanUrl = url.trim().trimEnd('/')
            return if (name.isBlank()) cleanUrl else "$name ($cleanUrl)"
        }
    }

    data class StateData(
        var simulatorUrl: String = "http://localhost:8080",
        var channelCode: String = "100596",
        var activeProfileName: String = "本地仿真器",
        var profiles: MutableList<SimulatorProfile> = mutableListOf(
            SimulatorProfile("本地仿真器", "http://localhost:8080", "100596")
        ),
        var inlayHintsEnabled: Boolean = true,
        var inlayEnableInExtraFiles: Boolean = false,
        var watchGlobalHighRisk: Boolean = true,
        var watchChannelEvents: Boolean = true,
        var muteUntilEpochMs: Long = 0L,
        var ignoreTokensCsv: String = "",
        var customAliasesJson: String = "{}",
        var userOverriddenUrl: Boolean = false,
        var userOverriddenChannel: Boolean = false
    )

    private var myState = StateData()
    private val changeListeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile
    var availableChannels: List<ChannelOption> = emptyList()
        private set

    @Volatile
    var projectIgnoreTokens: Set<String> = emptySet()
        private set

    @Volatile
    var projectCustomAliases: Map<String, String> = emptyMap()
        private set

    @Volatile
    var currentBusinessDate: String = ""

    @Volatile
    var currentSystemStatus: String = "SS00"

    @Volatile
    var environmentName: String = ""

    @Volatile
    var connected: Boolean = false

    override fun getState(): StateData = myState

    override fun loadState(state: StateData) {
        myState = state
        ensureAtLeastOneProfile()
    }

    fun addChangeListener(listener: () -> Unit) {
        changeListeners.add(listener)
    }

    fun notifyConfigChanged() {
        changeListeners.forEach { runCatching { it() } }
    }

    fun effectiveSimulatorUrl(): String = myState.simulatorUrl.trim().trimEnd('/')

    fun effectiveChannelCode(): String = myState.channelCode.trim()

    fun getProfiles(): List<SimulatorProfile> {
        ensureAtLeastOneProfile()
        val merged = LinkedHashMap<String, SimulatorProfile>()
        // 1) 优先展示用户全局保存的常用地址与别名
        CpesGlobalEnvironmentsState.getInstance().listSaved().forEach { p ->
            val key = p.url.trim().trimEnd('/').lowercase()
            if (key.isNotBlank()) merged[key] = p.copy()
        }
        // 2) 合并本项目 .cpes-sim.json 或项目级配置中的环境
        myState.profiles.forEach { p ->
            val key = p.url.trim().trimEnd('/').lowercase()
            if (key.isNotBlank() && !merged.containsKey(key)) {
                merged[key] = p.copy()
            }
        }
        return merged.values.toList()
    }

    fun saveProfilesAndActive(
        profiles: List<SimulatorProfile>,
        activeUrl: String,
        activeChannelCode: String,
        activeName: String? = null
    ) {
        val cleaned = profiles
            .map {
                SimulatorProfile(
                    name = it.name.trim().ifBlank { it.url.trim().trimEnd('/') },
                    url = it.url.trim().trimEnd('/'),
                    defaultChannelCode = it.defaultChannelCode.trim().ifBlank { "100596" }
                )
            }
            .filter { it.url.isNotBlank() }
            .toMutableList()

        val normalizedUrl = activeUrl.trim().trimEnd('/')
        val normalizedCh = activeChannelCode.trim().ifBlank { "100596" }
        if (normalizedUrl.isNotBlank() && cleaned.none { it.url.equals(normalizedUrl, ignoreCase = true) }) {
            cleaned.add(0, SimulatorProfile(activeName?.ifBlank { "自定义环境" } ?: "自定义环境", normalizedUrl, normalizedCh))
        }
        if (cleaned.isEmpty()) {
            cleaned.add(SimulatorProfile("本机 8080", "http://localhost:8080", "100596"))
        }

        // 同步持久化到 IDEA 全局常用环境列表，跨项目永久生效
        CpesGlobalEnvironmentsState.getInstance().saveAll(cleaned)
        myState.profiles = cleaned
        myState.simulatorUrl = normalizedUrl.ifBlank { cleaned[0].url }
        myState.channelCode = normalizedCh
        val matched = cleaned.firstOrNull { it.url.equals(myState.simulatorUrl, ignoreCase = true) }
        myState.activeProfileName = matched?.name ?: (activeName ?: cleaned[0].name)
        myState.userOverriddenUrl = true
        myState.userOverriddenChannel = true

        notifyConfigChanged()
        WindowManager.getInstance().getStatusBar(project)?.updateWidget(CpesBusinessDateWidget.ID)
        CpesDictionaryService.getInstance(project).refreshFromSimulatorAsync()
        CpesSseEventService.getInstance(project).reconnect()
    }

    fun switchToProfile(profile: SimulatorProfile) {
        val normalizedUrl = profile.url.trim().trimEnd('/')
        if (normalizedUrl.isBlank()) return
        myState.simulatorUrl = normalizedUrl
        myState.activeProfileName = profile.name
        if (profile.defaultChannelCode.isNotBlank()) {
            myState.channelCode = profile.defaultChannelCode.trim()
        }
        myState.userOverriddenUrl = true
        myState.userOverriddenChannel = true
        notifyConfigChanged()
        WindowManager.getInstance().getStatusBar(project)?.updateWidget(CpesBusinessDateWidget.ID)
        CpesDictionaryService.getInstance(project).refreshFromSimulatorAsync()
        CpesSseEventService.getInstance(project).reconnect()
    }

    private fun ensureAtLeastOneProfile() {
        if (myState.profiles.isEmpty()) {
            val url = myState.simulatorUrl.trim().trimEnd('/').ifBlank { "http://localhost:8080" }
            val ch = myState.channelCode.trim().ifBlank { "100596" }
            myState.profiles.add(SimulatorProfile(myState.activeProfileName.ifBlank { "默认环境" }, url, ch))
        }
    }

    fun isInlayHintsEnabled(): Boolean = myState.inlayHintsEnabled

    fun setInlayHintsEnabled(enabled: Boolean) {
        myState.inlayHintsEnabled = enabled
    }

    fun isNotificationsMutedNow(): Boolean = System.currentTimeMillis() < myState.muteUntilEpochMs

    fun muteNotificationsForHours(hours: Int) {
        myState.muteUntilEpochMs = System.currentTimeMillis() + hours * 3600_000L
    }

    fun clearMute() {
        myState.muteUntilEpochMs = 0L
    }

    fun allIgnoredTokensLowercase(): Set<String> {
        val result = LinkedHashSet<String>()
        result.addAll(projectIgnoreTokens)
        myState.ignoreTokensCsv.split(',', ';', '\n', ' ')
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .forEach { result.add(it) }
        return result
    }

    fun allCustomAliasesLowercase(): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        result.putAll(projectCustomAliases)
        try {
            val obj = Gson().fromJson(myState.customAliasesJson, JsonObject::class.java)
            if (obj != null) {
                for (entry in obj.entrySet()) {
                    result[entry.key.trim().lowercase()] = entry.value.asString
                }
            }
        } catch (_: Exception) {
            // 忽略用户手填的非法 JSON
        }
        return result
    }

    /**
     * 读取项目根目录 `.cpes-sim.json` 和 `.cpes-sim.local.json`（支持多环境 `environments` 数组）。
     */
    fun loadProjectConfigFiles(forceOverride: Boolean = false): Boolean {
        val basePath = project.basePath ?: return false
        val sharedFile = File(basePath, ".cpes-sim.json")
        val localFile = File(basePath, ".cpes-sim.local.json")
        var loaded = false
        val channels = LinkedHashMap<String, ChannelOption>()
        val ignores = LinkedHashSet<String>()
        val aliases = LinkedHashMap<String, String>()
        val configProfiles = LinkedHashMap<String, SimulatorProfile>()

        listOf(sharedFile, localFile).forEach { file ->
            if (!file.isFile) return@forEach
            try {
                val root = Gson().fromJson(file.readText(Charsets.UTF_8), JsonObject::class.java)
                    ?: return@forEach
                loaded = true
                val isLocal = file == localFile
                root.get("simulatorUrl")?.asString?.trim()?.takeIf { it.isNotEmpty() }?.let { url ->
                    val clean = url.trimEnd('/')
                    if (forceOverride || isLocal || !myState.userOverriddenUrl) {
                        myState.simulatorUrl = clean
                    }
                    configProfiles.putIfAbsent(
                        clean.lowercase(),
                        SimulatorProfile(
                            name = "项目默认环境",
                            url = clean,
                            defaultChannelCode = root.get("defaultChannelCode")?.asString?.trim().orEmpty().ifBlank { "100596" }
                        )
                    )
                }
                root.get("defaultChannelCode")?.asString?.trim()?.takeIf { it.isNotEmpty() }?.let { ch ->
                    if (forceOverride || isLocal || !myState.userOverriddenChannel) {
                        myState.channelCode = ch
                    }
                }
                root.getAsJsonArray("environments")?.forEach { elem ->
                    if (elem.isJsonObject) {
                        val obj = elem.asJsonObject
                        val url = obj.get("url")?.asString?.trim()?.trimEnd('/').orEmpty()
                        if (url.isNotEmpty()) {
                            val name = obj.get("name")?.asString?.trim().orEmpty().ifBlank { url }
                            val ch = obj.get("defaultChannelCode")?.asString?.trim().orEmpty()
                                .ifBlank { myState.channelCode.ifBlank { "100596" } }
                            configProfiles[url.lowercase()] = SimulatorProfile(name, url, ch)
                        }
                    }
                }
                root.getAsJsonArray("availableChannels")?.forEach { elem ->
                    if (elem.isJsonObject) {
                        val obj = elem.asJsonObject
                        val code = obj.get("code")?.asString?.trim().orEmpty()
                        val label = obj.get("label")?.asString?.trim().orEmpty()
                        if (code.isNotEmpty()) {
                            channels[code] = ChannelOption(code, label)
                        }
                    }
                }
                root.getAsJsonObject("notifications")?.let { notif ->
                    notif.get("watchGlobalHighRisk")?.asBoolean?.let { myState.watchGlobalHighRisk = it }
                    notif.get("watchChannelEvents")?.asBoolean?.let { myState.watchChannelEvents = it }
                }
                root.getAsJsonObject("dictionary")?.let { dict ->
                    dict.getAsJsonArray("ignoreTokens")?.forEach { item ->
                        item.asString?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { ignores.add(it) }
                    }
                    dict.getAsJsonObject("customAliases")?.entrySet()?.forEach { (k, v) ->
                        aliases[k.trim().lowercase()] = v.asString
                    }
                }
            } catch (_: Exception) {
                // 配置文件语法错误时不阻断项目打开
            }
        }
        if (configProfiles.isNotEmpty()) {
            val merged = LinkedHashMap<String, SimulatorProfile>()
            configProfiles.forEach { (k, v) -> merged[k] = v }
            myState.profiles.forEach { existing ->
                val key = existing.url.trim().trimEnd('/').lowercase()
                if (key.isNotEmpty() && !merged.containsKey(key)) {
                    merged[key] = existing
                }
            }
            myState.profiles = merged.values.toMutableList()
            val active = myState.profiles.firstOrNull {
                it.url.equals(myState.simulatorUrl, ignoreCase = true)
            }
            if (active != null) {
                myState.activeProfileName = active.name
            }
        }
        ensureAtLeastOneProfile()
        availableChannels = channels.values.toList()
        projectIgnoreTokens = ignores
        projectCustomAliases = aliases
        notifyConfigChanged()
        return loaded
    }

    companion object {
        fun getInstance(project: Project): CpesCompanionSettings =
            project.getService(CpesCompanionSettings::class.java)
    }
}
