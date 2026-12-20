package com.finance.cpes.companion.config

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage

/**
 * IDEA 全局级「常用模拟器地址与别名」持久化存储（跨项目共享）。
 *
 * 用户手动添加的常用地址与别名永久保存在 IDE 全局配置 `cpes-companion-environments.xml` 中，
 * 打开任意 Java 业务项目均可直接从右侧工具窗和底部状态栏一键切换。
 */
@Service(Service.Level.APP)
@State(
    name = "CpesGlobalEnvironmentsState",
    storages = [Storage("cpes-companion-environments.xml")]
)
class CpesGlobalEnvironmentsState : PersistentStateComponent<CpesGlobalEnvironmentsState.GlobalData> {

    data class GlobalData(
        var savedEnvironments: MutableList<CpesCompanionSettings.SimulatorProfile> = mutableListOf(
            CpesCompanionSettings.SimulatorProfile("本机 8080", "http://localhost:8080", "100596")
        )
    )

    private var data = GlobalData()

    override fun getState(): GlobalData = data

    override fun loadState(state: GlobalData) {
        data = state
        if (data.savedEnvironments.isEmpty()) {
            data.savedEnvironments.add(
                CpesCompanionSettings.SimulatorProfile("本机 8080", "http://localhost:8080", "100596")
            )
        }
    }

    fun listSaved(): List<CpesCompanionSettings.SimulatorProfile> =
        data.savedEnvironments.map { it.copy() }

    fun saveAll(profiles: List<CpesCompanionSettings.SimulatorProfile>) {
        val cleaned = LinkedHashMap<String, CpesCompanionSettings.SimulatorProfile>()
        profiles.forEach { p ->
            val url = p.url.trim().trimEnd('/')
            if (url.isNotBlank()) {
                val alias = p.name.trim().ifBlank { url }
                val ch = p.defaultChannelCode.trim().ifBlank { "100596" }
                cleaned[url.lowercase()] = CpesCompanionSettings.SimulatorProfile(alias, url, ch)
            }
        }
        if (cleaned.isEmpty()) {
            cleaned["http://localhost:8080"] =
                CpesCompanionSettings.SimulatorProfile("本机 8080", "http://localhost:8080", "100596")
        }
        data.savedEnvironments = cleaned.values.toMutableList()
    }

    fun upsert(alias: String, url: String, defaultChannelCode: String) {
        val normalizedUrl = url.trim().trimEnd('/')
        if (normalizedUrl.isBlank()) return
        val normalizedAlias = alias.trim().ifBlank { normalizedUrl }
        val normalizedCh = defaultChannelCode.trim().ifBlank { "100596" }
        val list = data.savedEnvironments.toMutableList()
        val existingIdx = list.indexOfFirst { it.url.equals(normalizedUrl, ignoreCase = true) }
        val entry = CpesCompanionSettings.SimulatorProfile(normalizedAlias, normalizedUrl, normalizedCh)
        if (existingIdx >= 0) {
            list[existingIdx] = entry
        } else {
            list.add(entry)
        }
        data.savedEnvironments = list
    }

    fun removeByUrl(url: String) {
        val normalizedUrl = url.trim().trimEnd('/')
        val remaining = data.savedEnvironments.filterNot { it.url.equals(normalizedUrl, ignoreCase = true) }
        if (remaining.isNotEmpty()) {
            data.savedEnvironments = remaining.toMutableList()
        }
    }

    companion object {
        fun getInstance(): CpesGlobalEnvironmentsState =
            ApplicationManager.getApplication().getService(CpesGlobalEnvironmentsState::class.java)
    }
}
