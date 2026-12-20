package com.finance.cpes.companion.dictionary

import com.finance.cpes.companion.client.SimulatorHttpClient
import com.finance.cpes.companion.config.CpesCompanionSettings
import com.google.gson.JsonObject
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project

/**
 * 联调主体/账户速查缓存服务（直连 GET /api/system/onboarding）：
 * 供双击 Shift（Search Everywhere `CPES` 页签）毫秒级检索已报备外部渠道、直接参与者机构、
 * 企业名称、统一社会信用代码、电票账号与结算账号，并一键生成合规参与方 XML 片段。
 */
@Service(Service.Level.PROJECT)
class CpesOnboardingCacheService(private val project: Project) {

    data class SubjectEntry(
        val kind: String, // "ENTERPRISE" or "BRANCH"
        val channelCode: String,
        val channelName: String,
        val name: String,
        val socCode: String,
        val participantCode: String,
        val subjectIdentifier: String,
        val ticketAccounts: List<String>,
        val settlementAccounts: List<String>,
        val businessReady: Boolean
    ) {
        fun buildXmlSnippet(): String {
            return if (kind == "BRANCH") {
                """
                <DrtPtcptInf>
                  <AcctSvcr>$participantCode</AcctSvcr>
                </DrtPtcptInf>
                """.trimIndent()
            } else {
                val acct = ticketAccounts.firstOrNull().orEmpty()
                val bankAcct = settlementAccounts.firstOrNull().orEmpty()
                """
                <NoDrtPtcptInf>
                  <Nm>$name</Nm>
                  <Id>$socCode</Id>
                  <IdTp>CT01</IdTp>
                  <Acct>$acct</Acct>
                  <BankAcct>$bankAcct</BankAcct>
                </NoDrtPtcptInf>
                """.trimIndent()
            }
        }
    }

    @Volatile
    private var cachedSubjects: List<SubjectEntry> = emptyList()

    @Volatile
    private var cachedUrl: String = ""

    @Volatile
    private var lastLoadedEpochMs: Long = 0L

    @Volatile
    private var loading: Boolean = false

    fun getSubjects(): List<SubjectEntry> {
        val currentUrl = CpesCompanionSettings.getInstance(project).effectiveSimulatorUrl()
        val stale = cachedUrl != currentUrl || (System.currentTimeMillis() - lastLoadedEpochMs > 120_000L)
        if (stale && !loading) {
            refreshAsync()
        }
        return cachedSubjects
    }

    fun invalidateAndRefresh() {
        cachedUrl = ""
        lastLoadedEpochMs = 0L
        refreshAsync()
    }

    fun refreshAsync() {
        if (loading || project.isDisposed) return
        loading = true
        val targetUrl = CpesCompanionSettings.getInstance(project).effectiveSimulatorUrl()
        ApplicationManager.getApplication().executeOnPooledThread {
            try {
                val root = SimulatorHttpClient.getInstance(project).fetchOnboarding()
                val parsed = parseOnboardingSubjects(root)
                cachedSubjects = parsed
                cachedUrl = targetUrl
                lastLoadedEpochMs = System.currentTimeMillis()
            } catch (_: Exception) {
                // 离线或仿真器不可达时保持现有缓存
            } finally {
                loading = false
            }
        }
    }

    private fun parseOnboardingSubjects(root: JsonObject): List<SubjectEntry> {
        val result = ArrayList<SubjectEntry>()
        val channels = root.getAsJsonArray("externalChannels") ?: return result
        channels.forEach { elem ->
            if (!elem.isJsonObject) return@forEach
            val ch = elem.asJsonObject
            val chCode = ch.str("channelCode")
            val chName = ch.str("channelName")
            val ready = ch.getAsJsonObject("gateStatus")?.get("businessReady")?.asBoolean == true

            val branches = ch.getAsJsonArray("branches")
            val firstBranchCode = branches?.firstOrNull()?.asJsonObject?.str("participantCode").orEmpty()
            branches?.forEach { bElem ->
                if (!bElem.isJsonObject) return@forEach
                val b = bElem.asJsonObject
                val pCode = b.str("participantCode")
                val bName = b.str("name")
                if (pCode.isNotBlank()) {
                    result.add(
                        SubjectEntry(
                            kind = "BRANCH",
                            channelCode = chCode,
                            channelName = chName,
                            name = bName.ifBlank { pCode },
                            socCode = "",
                            participantCode = pCode,
                            subjectIdentifier = pCode,
                            ticketAccounts = emptyList(),
                            settlementAccounts = emptyList(),
                            businessReady = ready
                        )
                    )
                }
            }

            val enterprises = ch.getAsJsonArray("enterprises")
            enterprises?.forEach { eElem ->
                if (!eElem.isJsonObject) return@forEach
                val ent = eElem.asJsonObject
                val tickets = ent.getAsJsonArray("ticketAccounts")?.mapNotNull { it.asString } ?: emptyList()
                val settles = ent.getAsJsonArray("settlementAccounts")?.mapNotNull { it.asString } ?: emptyList()
                result.add(
                    SubjectEntry(
                        kind = "ENTERPRISE",
                        channelCode = chCode,
                        channelName = chName,
                        name = ent.str("customerName"),
                        socCode = ent.str("socCode"),
                        participantCode = firstBranchCode,
                        subjectIdentifier = ent.str("subjectIdentifier"),
                        ticketAccounts = tickets,
                        settlementAccounts = settles,
                        businessReady = ready
                    )
                )
            }
        }
        return result
    }

    private fun JsonObject.str(key: String): String =
        get(key)?.takeIf { !it.isJsonNull }?.asString.orEmpty()

    companion object {
        fun getInstance(project: Project): CpesOnboardingCacheService =
            project.getService(CpesOnboardingCacheService::class.java)
    }
}
