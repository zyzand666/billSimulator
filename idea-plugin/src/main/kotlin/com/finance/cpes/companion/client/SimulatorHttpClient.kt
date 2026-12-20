package com.finance.cpes.companion.client

import com.finance.cpes.companion.config.CpesCompanionSettings
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/**
 * 仿真器轻量 HTTP 客户端（零外部网络库依赖，直接复用 JDK 11+ 标准 HttpClient）。
 */
@Service(Service.Level.PROJECT)
class SimulatorHttpClient(private val project: Project) {
    private val gson = Gson()
    private val client: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(4))
        .build()

    data class ConnectionTestResult(
        val ok: Boolean,
        val environmentName: String = "",
        val businessDate: String = "",
        val systemStatus: String = "SS00",
        val channels: List<ChannelItem> = emptyList(),
        val error: String = ""
    )

    data class ChannelItem(
        val channelCode: String,
        val channelName: String,
        val sessionStatus: String = ""
    ) {
        fun displayLabel(): String {
            val statusTag = when (sessionStatus) {
                "LOGGED_IN" -> " [在线]"
                "FORCED_OUT" -> " [已强退]"
                else -> ""
            }
            return if (channelName.isBlank()) {
                "$channelCode$statusTag"
            } else {
                "$channelCode - $channelName$statusTag"
            }
        }
    }

    fun baseUrl(): String = CpesCompanionSettings.getInstance(project).effectiveSimulatorUrl()

    fun testConnection(overrideBaseUrl: String? = null): ConnectionTestResult {
        val base = (overrideBaseUrl ?: baseUrl()).trim().trimEnd('/')
        if (base.isBlank()) return ConnectionTestResult(false, error = "仿真器地址为空")
        return try {
            val dateJson = getJson("$base/api/system/business-date")
            val envJson = runCatching { getJson("$base/api/system/environment") }.getOrNull()
            val bizDate = dateJson?.get("currentBusinessDate")?.asString
                ?: dateJson?.get("businessDate")?.asString.orEmpty()
            val sysStatus = dateJson?.get("systemStatus")?.asString ?: "SS00"
            val envName = envJson?.get("environmentName")?.asString
                ?: envJson?.get("name")?.asString ?: "CPES Simulator"
            val channels = if (bizDate.isNotBlank()) fetchChannelsFromBase(base) else emptyList()
            ConnectionTestResult(
                ok = bizDate.isNotBlank(),
                environmentName = envName,
                businessDate = bizDate,
                systemStatus = sysStatus,
                channels = channels,
                error = if (bizDate.isBlank()) "接口返回中未包含业务日期" else ""
            )
        } catch (ex: Exception) {
            ConnectionTestResult(false, error = ex.message ?: ex.javaClass.simpleName)
        }
    }

    fun fetchChannelsFromBase(base: String): List<ChannelItem> {
        val clean = base.trim().trimEnd('/')
        val readiness = runCatching { getJson("$clean/api/channel-sessions/readiness") }.getOrNull()
            ?: return emptyList()
        val channelsElem = readiness.get("channels") ?: return emptyList()
        val list = ArrayList<ChannelItem>()
        if (channelsElem.isJsonObject) {
            channelsElem.asJsonObject.entrySet().forEach { (key, elem) ->
                if (elem.isJsonObject) {
                    val obj = elem.asJsonObject
                    val code = obj.get("channelCode")?.asString?.trim().orEmpty().ifBlank { key.trim() }
                    val name = obj.get("channelName")?.asString?.trim().orEmpty()
                    val status = obj.get("sessionStatus")?.asString?.trim().orEmpty()
                    if (code.matches(Regex("^\\d{6}$"))) {
                        list.add(ChannelItem(code, name, status))
                    }
                }
            }
        } else if (channelsElem.isJsonArray) {
            channelsElem.asJsonArray.forEach { elem ->
                if (elem.isJsonObject) {
                    val obj = elem.asJsonObject
                    val code = obj.get("channelCode")?.asString?.trim().orEmpty()
                    val name = obj.get("channelName")?.asString?.trim().orEmpty()
                    val status = obj.get("sessionStatus")?.asString?.trim().orEmpty()
                    if (code.matches(Regex("^\\d{6}$"))) {
                        list.add(ChannelItem(code, name, status))
                    }
                }
            }
        }
        return list.sortedBy { it.channelCode }
    }

    fun fetchDictionary(): JsonObject? = runCatching {
        getJson("${baseUrl()}/api/ide/dictionary")
    }.getOrNull()

    fun fetchOnboarding(): JsonObject =
        getJsonOrThrow("${baseUrl()}/api/system/onboarding")

    fun validateXml(
        payload: String,
        rawBase64: String? = null,
        messageCode: String? = null,
        direction: String? = null
    ): JsonObject {
        val body = linkedMapOf<String, String>()
        body["payload"] = payload
        if (!rawBase64.isNullOrBlank()) body["rawBase64"] = rawBase64
        if (!messageCode.isNullOrBlank()) body["messageCode"] = messageCode
        if (!direction.isNullOrBlank()) body["direction"] = direction
        return postJson("${baseUrl()}/api/ide/validate-xml", body)
    }

    fun fetchMessageSample(code: String, direction: String? = null): JsonObject {
        val encoded = urlEncode(code)
        val suffix = if (direction.isNullOrBlank()) "" else "?direction=${urlEncode(direction)}"
        return getJsonOrThrow("${baseUrl()}/api/ide/messages/$encoded/sample$suffix")
    }

    fun triggerSampleDownlink(
        messageCode: String,
        targetChannelCode: String,
        packageNo: String? = null
    ): JsonObject {
        val body = linkedMapOf(
            "messageCode" to messageCode,
            "targetChannelCode" to targetChannelCode
        )
        if (!packageNo.isNullOrBlank()) body["packageNo"] = packageNo
        return postJson("${baseUrl()}/api/ide/downlinks/trigger-sample", body)
    }

    fun sendRawInbound(rawBytes: ByteArray): JsonObject {
        val req = HttpRequest.newBuilder(URI.create("${baseUrl()}/exchange/inbound"))
            .timeout(Duration.ofSeconds(15))
            .header("Content-Type", "application/octet-stream")
            .POST(HttpRequest.BodyPublishers.ofByteArray(rawBytes))
            .build()
        val resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        val bodyText = resp.body().orEmpty()
        if (resp.statusCode() !in 200..299) {
            throw IllegalStateException(extractErrorMessage(resp.statusCode(), bodyText))
        }
        return runCatching { JsonParser.parseString(bodyText).asJsonObject }
            .getOrElse {
                JsonObject().apply {
                    addProperty("rawResponse", bodyText)
                    addProperty("httpStatus", resp.statusCode())
                }
            }
    }

    // ==================== 票据、报文与实景链路追踪 ====================

    fun findBillsByPackageNo(packageNo: String): JsonObject {
        val q = urlEncode(packageNo.trim())
        return getJsonOrThrow("${baseUrl()}/api/bills/page?packageNo=$q&page=0&size=20")
    }

    fun fetchBillDetail(billId: Long): JsonObject =
        getJsonOrThrow("${baseUrl()}/api/bills/$billId")

    fun fetchBillConversation(billId: Long): JsonArray {
        val req = HttpRequest.newBuilder(URI.create("${baseUrl()}/api/bills/$billId/conversation"))
            .timeout(Duration.ofSeconds(8))
            .GET()
            .build()
        val resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        if (resp.statusCode() !in 200..299) {
            return JsonArray()
        }
        val elem = JsonParser.parseString(resp.body())
        return if (elem.isJsonArray) elem.asJsonArray else JsonArray()
    }

    fun findMessagesByMsgId(messageId: String): JsonObject {
        val q = urlEncode(messageId.trim())
        return getJsonOrThrow("${baseUrl()}/api/messages/page?messageId=$q&page=0&size=10")
    }

    fun fetchMessageDetail(id: Long): JsonObject =
        getJsonOrThrow("${baseUrl()}/api/messages/$id")

    fun fetchMessageTrace(messageInstanceId: Long): JsonObject? = runCatching {
        getJson("${baseUrl()}/api/messages/$messageInstanceId/trace")
    }.getOrNull()

    fun findProtocolFailuresByMsgId(messageId: String): JsonObject? = runCatching {
        val q = urlEncode(messageId.trim())
        getJson("${baseUrl()}/api/protocol-failures/page?messageId=$q&page=0&size=5")
    }.getOrNull()

    fun fetchProtocolFailureTrace(failureId: Long): JsonObject? = runCatching {
        getJson("${baseUrl()}/api/protocol-failures/$failureId/trace")
    }.getOrNull()

    // ==================== V64/V65 同渠道多开发者智能染色分流 ====================

    fun fetchSmartRoutingSnapshot(): JsonObject =
        getJsonOrThrow("${baseUrl()}/api/downlinks/smart-routing")

    fun saveWorkstation(
        id: Long?,
        devName: String,
        workstationIp: String,
        channelCode: String,
        callbackUrl: String,
        lineageEnabled: Boolean,
        enabled: Boolean,
        remark: String = ""
    ): JsonObject {
        val payload = linkedMapOf<String, Any>(
            "devName" to devName,
            "workstationIp" to workstationIp,
            "channelCode" to channelCode,
            "callbackUrl" to callbackUrl,
            "lineageEnabled" to lineageEnabled,
            "enabled" to enabled,
            "remark" to remark
        )
        return if (id == null) {
            postJson("${baseUrl()}/api/downlinks/smart-routing/workstations", payload)
        } else {
            putJson("${baseUrl()}/api/downlinks/smart-routing/workstations/$id", payload)
        }
    }

    fun claimBillPackage(
        packageNo: String,
        channelCode: String,
        workstationId: Long?,
        overrideEndpointUrl: String = "",
        remark: String = "IDEA 插件一键认领"
    ): JsonObject {
        val payload = linkedMapOf<String, Any>(
            "packageNo" to packageNo.trim(),
            "channelCode" to channelCode.trim().ifBlank { "*" },
            "overrideEndpointUrl" to overrideEndpointUrl.trim(),
            "remark" to remark
        )
        if (workstationId != null) {
            payload["workstationId"] = workstationId
        }
        return postJson("${baseUrl()}/api/downlinks/smart-routing/bill-claims", payload)
    }

    fun findBillClaims(packageNo: String): JsonObject =
        getJsonOrThrow("${baseUrl()}/api/downlinks/smart-routing/bill-claims/by-package?packageNo=${urlEncode(packageNo.trim())}")

    fun deleteSmartRoutingRule(ruleId: Long): JsonObject =
        deleteJson("${baseUrl()}/api/downlinks/smart-routing/rules/$ruleId")

    fun dryRunSmartRouting(
        channelCode: String,
        messageCode: String,
        businessType: String = "",
        packageNo: String = ""
    ): JsonObject {
        val payload = linkedMapOf<String, Any>(
            "channelCode" to channelCode.trim(),
            "messageCode" to messageCode.trim(),
            "businessType" to businessType.trim(),
            "packageNo" to packageNo.trim()
        )
        return postJson("${baseUrl()}/api/downlinks/smart-routing/dry-run", payload)
    }

    fun reassignDownlinkTask(
        taskId: Long,
        workstationId: Long?,
        endpointUrl: String = "",
        targetLabel: String = "",
        reason: String = "IDEA 插件改派重发到本机断点"
    ): JsonObject {
        val payload = linkedMapOf<String, Any>(
            "endpointUrl" to endpointUrl,
            "targetLabel" to targetLabel,
            "reason" to reason
        )
        if (workstationId != null) {
            payload["workstationId"] = workstationId
        }
        return postJson("${baseUrl()}/api/downlinks/smart-routing/tasks/$taskId/reassign", payload)
    }

    // ==================== 人工待办、默认应答策略与异步下行重发 ====================

    fun fetchPendingApprovals(): JsonArray {
        val req = HttpRequest.newBuilder(URI.create("${baseUrl()}/api/approvals/pending"))
            .timeout(Duration.ofSeconds(8))
            .GET()
            .build()
        val resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        if (resp.statusCode() !in 200..299) {
            throw IllegalStateException(extractErrorMessage(resp.statusCode(), resp.body()))
        }
        val elem = JsonParser.parseString(resp.body())
        return if (elem.isJsonArray) elem.asJsonArray else JsonArray()
    }

    fun decideApproval(taskId: Long, accepted: Boolean, note: String): JsonObject {
        val body = linkedMapOf<String, Any>(
            "accepted" to accepted,
            "note" to note
        )
        return postJson("${baseUrl()}/api/approvals/$taskId/decision", body)
    }

    fun fetchGlobalResponsePolicy(): JsonObject =
        getJsonOrThrow("${baseUrl()}/api/response-policies/global")

    fun setGlobalResponsePolicy(autoRespond: Boolean): JsonObject =
        postJson("${baseUrl()}/api/response-policies/global?autoRespond=$autoRespond", emptyMap<String, Any>())

    fun fetchDownlinkPage(
        sendStatus: String = "",
        messageCode: String = "",
        packageNo: String = "",
        size: Int = 20
    ): JsonObject {
        val params = ArrayList<String>()
        params.add("page=0")
        params.add("size=$size")
        if (sendStatus.isNotBlank()) params.add("sendStatus=${urlEncode(sendStatus)}")
        if (messageCode.isNotBlank()) params.add("messageCode=${urlEncode(messageCode)}")
        if (packageNo.isNotBlank()) params.add("packageNo=${urlEncode(packageNo)}")
        return getJsonOrThrow("${baseUrl()}/api/downlinks/page?${params.joinToString("&")}")
    }

    fun resendDownlinkTask(taskId: Long, reason: String = "IDEA 插件人工重发"): JsonObject =
        postJson("${baseUrl()}/api/downlinks/$taskId/resend?reason=${urlEncode(reason)}", emptyMap<String, Any>())

    // ==================== 渠道体检与回调探测 ====================

    fun fetchChannelReadiness(): JsonObject =
        getJsonOrThrow("${baseUrl()}/api/channel-sessions/readiness")

    fun fetchDownlinkEndpoints(): JsonObject =
        getJsonOrThrow("${baseUrl()}/api/downlinks/endpoints")

    fun probeChannelEndpoint(channelCode: String): JsonObject =
        postJson("${baseUrl()}/api/downlinks/endpoints/probe", mapOf("targetChannelCode" to channelCode))

    fun loginChannel(channelCode: String): JsonObject =
        postJson("${baseUrl()}/api/channel-sessions/login", mapOf("channelCode" to channelCode))

    fun checkScenarioFactoryAvailable(): Boolean = runCatching {
        val req = HttpRequest.newBuilder(URI.create("${baseUrl()}/api/test-tools/scenario-factory/catalog"))
            .timeout(Duration.ofSeconds(3))
            .GET()
            .build()
        val resp = client.send(req, HttpResponse.BodyHandlers.discarding())
        resp.statusCode() in 200..299
    }.getOrDefault(false)

    // ==================== 底层 HTTP 封装 ====================

    private fun getJson(url: String): JsonObject? {
        val req = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(6))
            .GET()
            .build()
        val resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        if (resp.statusCode() !in 200..299) return null
        val elem: JsonElement = JsonParser.parseString(resp.body())
        return if (elem.isJsonObject) elem.asJsonObject else null
    }

    private fun getJsonOrThrow(url: String): JsonObject {
        val req = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(8))
            .GET()
            .build()
        val resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        if (resp.statusCode() !in 200..299) {
            throw IllegalStateException(extractErrorMessage(resp.statusCode(), resp.body()))
        }
        return JsonParser.parseString(resp.body()).asJsonObject
    }

    private fun postJson(url: String, payload: Any): JsonObject {
        val json = gson.toJson(payload)
        val req = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(10))
            .header("Content-Type", "application/json;charset=UTF-8")
            .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
            .build()
        val resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        if (resp.statusCode() !in 200..299) {
            throw IllegalStateException(extractErrorMessage(resp.statusCode(), resp.body()))
        }
        val text = resp.body().orEmpty()
        return if (text.isBlank()) JsonObject() else JsonParser.parseString(text).asJsonObject
    }

    private fun putJson(url: String, payload: Any): JsonObject {
        val json = gson.toJson(payload)
        val req = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(10))
            .header("Content-Type", "application/json;charset=UTF-8")
            .PUT(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
            .build()
        val resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        if (resp.statusCode() !in 200..299) {
            throw IllegalStateException(extractErrorMessage(resp.statusCode(), resp.body()))
        }
        val text = resp.body().orEmpty()
        return if (text.isBlank()) JsonObject() else JsonParser.parseString(text).asJsonObject
    }

    private fun deleteJson(url: String): JsonObject {
        val req = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(10))
            .DELETE()
            .build()
        val resp = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
        if (resp.statusCode() !in 200..299) {
            throw IllegalStateException(extractErrorMessage(resp.statusCode(), resp.body()))
        }
        val text = resp.body().orEmpty()
        return if (text.isBlank()) JsonObject() else JsonParser.parseString(text).asJsonObject
    }

    private fun extractErrorMessage(status: Int, body: String): String {
        return try {
            val obj = JsonParser.parseString(body).asJsonObject
            val code = obj.get("code")?.asString.orEmpty()
            val msg = obj.get("message")?.asString ?: obj.get("error")?.asString ?: body
            if (code.isNotBlank()) "HTTP $status [$code] $msg" else "HTTP $status $msg"
        } catch (_: Exception) {
            "HTTP $status: ${body.take(200)}"
        }
    }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8)

    companion object {
        fun getInstance(project: Project): SimulatorHttpClient =
            project.getService(SimulatorHttpClient::class.java)
    }
}
