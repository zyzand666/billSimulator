package com.finance.cpes.companion.notify

import com.finance.cpes.companion.client.SimulatorHttpClient
import com.finance.cpes.companion.config.CpesBusinessDateWidget
import com.finance.cpes.companion.config.CpesCompanionSettings
import com.google.gson.JsonParser
import com.intellij.ide.BrowserUtil
import com.intellij.notification.NotificationAction
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.WindowManager
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * F-12 共享环境变更「防背刺广播」SSE 客户端：
 * - 实时监听 `/api/ide/events?channelCode=...`，更新底部状态栏当前业务日；
 * - 30 秒内连续同类/高频变更自动合并为 1 条气泡（D-025）；
 * - 气泡内置「静默 1 小时」与「打开仿真器 Web ↗」快捷动作。
 */
@Service(Service.Level.PROJECT)
class CpesSseEventService(private val project: Project) : Disposable {
    private val running = AtomicBoolean(false)
    private val generation = AtomicInteger(0)
    private val sseClient: HttpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build()

    private val mergeExecutor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "cpes-companion-notify-merge").apply { isDaemon = true }
    }
    private val pendingEvents = CopyOnWriteArrayList<BufferedEvent>()
    @Volatile
    private var flushTask: ScheduledFuture<*>? = null
    @Volatile
    private var lastFlushEpochMs: Long = 0L

    private data class BufferedEvent(
        val eventType: String,
        val scope: String,
        val severity: String,
        val title: String,
        val detail: String
    )

    fun start() {
        if (!running.compareAndSet(false, true)) return
        refreshStatusAsync()
        val gen = generation.incrementAndGet()
        launchLoop(gen)
    }

    fun reconnect() {
        running.set(true)
        refreshStatusAsync()
        val gen = generation.incrementAndGet()
        launchLoop(gen)
    }

    fun refreshStatusAsync() {
        ApplicationManager.getApplication().executeOnPooledThread {
            val settings = CpesCompanionSettings.getInstance(project)
            val res = SimulatorHttpClient.getInstance(project).testConnection()
            settings.connected = res.ok
            if (res.ok) {
                settings.currentBusinessDate = res.businessDate
                settings.currentSystemStatus = res.systemStatus
                settings.environmentName = res.environmentName
            }
            updateStatusBar()
        }
    }

    private fun launchLoop(myGeneration: Int) {
        ApplicationManager.getApplication().executeOnPooledThread {
            var backoffSeconds = 2L
            while (running.get() && !project.isDisposed && generation.get() == myGeneration) {
                try {
                    connectOnce(myGeneration)
                    backoffSeconds = 2L
                } catch (_: Exception) {
                    val settings = CpesCompanionSettings.getInstance(project)
                    settings.connected = false
                    updateStatusBar()
                }
                if (!running.get() || project.isDisposed || generation.get() != myGeneration) break
                try {
                    Thread.sleep(backoffSeconds * 1000L)
                } catch (_: InterruptedException) {
                    break
                }
                backoffSeconds = (backoffSeconds * 2).coerceAtMost(30L)
            }
        }
    }

    private fun connectOnce(myGeneration: Int) {
        val settings = CpesCompanionSettings.getInstance(project)
        val base = settings.effectiveSimulatorUrl()
        if (base.isBlank()) return
        val ch = URLEncoder.encode(settings.effectiveChannelCode(), StandardCharsets.UTF_8)
        val uri = URI.create("$base/api/ide/events?channelCode=$ch")
        val request = HttpRequest.newBuilder(uri)
            .header("Accept", "text/event-stream")
            .GET()
            .build()
        val response = sseClient.send(request, HttpResponse.BodyHandlers.ofInputStream())
        if (response.statusCode() !in 200..299) {
            response.body().close()
            throw IllegalStateException("SSE HTTP ${response.statusCode()}")
        }
        BufferedReader(InputStreamReader(response.body(), StandardCharsets.UTF_8)).use { reader ->
            var eventName = ""
            val dataLines = StringBuilder()
            while (running.get() && !project.isDisposed && generation.get() == myGeneration) {
                val line = reader.readLine() ?: break
                when {
                    line.startsWith("event:") -> eventName = line.substring(6).trim()
                    line.startsWith("data:") -> {
                        if (dataLines.isNotEmpty()) dataLines.append('\n')
                        dataLines.append(line.substring(5).trim())
                    }
                    line.isEmpty() -> {
                        if (dataLines.isNotEmpty()) {
                            handleSseMessage(eventName, dataLines.toString())
                        }
                        eventName = ""
                        dataLines.setLength(0)
                    }
                }
            }
        }
    }

    private fun handleSseMessage(eventName: String, jsonData: String) {
        val obj = runCatching { JsonParser.parseString(jsonData).asJsonObject }.getOrNull() ?: return
        val settings = CpesCompanionSettings.getInstance(project)
        obj.get("currentBusinessDate")?.asString?.takeIf { it.isNotBlank() }?.let {
            settings.currentBusinessDate = it
        }
        obj.get("systemStatus")?.asString?.takeIf { it.isNotBlank() }?.let {
            settings.currentSystemStatus = it
        }
        settings.connected = true
        updateStatusBar()

        if (eventName == "connected") return

        val scope = obj.get("scope")?.asString ?: "GLOBAL"
        val eventType = obj.get("eventType")?.asString.orEmpty()
        val severity = obj.get("severity")?.asString ?: "WARN"
        val title = obj.get("title")?.asString ?: "共享环境发生变更"
        val detail = obj.get("detail")?.asString.orEmpty()

        val state = settings.state
        if (scope == "GLOBAL" && !state.watchGlobalHighRisk) return
        if (scope == "CHANNEL" && !state.watchChannelEvents) return
        if (settings.isNotificationsMutedNow()) return

        enqueueMergedNotification(BufferedEvent(eventType, scope, severity, title, detail))
    }

    private fun enqueueMergedNotification(event: BufferedEvent) {
        pendingEvents.add(event)
        val now = System.currentTimeMillis()
        // 距离上次推送超过 30 秒则稍候 1.5 秒聚合短连击立即弹出；若在 30 秒合并窗口内则推迟到窗口末合并弹出
        val delayMs = if (now - lastFlushEpochMs >= 30_000L) 1_500L else (30_000L - (now - lastFlushEpochMs)).coerceAtLeast(1_500L)
        if (flushTask == null || flushTask?.isDone == true) {
            flushTask = mergeExecutor.schedule({ flushNotifications() }, delayMs, TimeUnit.MILLISECONDS)
        }
    }

    private fun flushNotifications() {
        val batch = ArrayList<BufferedEvent>()
        while (pendingEvents.isNotEmpty()) {
            pendingEvents.removeAt(0)?.let { batch.add(it) }
        }
        if (batch.isEmpty() || project.isDisposed) return
        lastFlushEpochMs = System.currentTimeMillis()

        val settings = CpesCompanionSettings.getInstance(project)
        if (settings.isNotificationsMutedNow()) return

        val hasCritical = batch.any { it.severity == "CRITICAL" }
        val notifType = if (hasCritical) NotificationType.WARNING else NotificationType.INFORMATION
        val title: String
        val content: String
        if (batch.size == 1) {
            title = "CPES 防背刺：${batch[0].title}"
            content = batch[0].detail
        } else {
            title = "CPES 防背刺：共享环境发生 ${batch.size} 项变更"
            content = batch.joinToString("<br/>") { "• <b>${it.title}</b>：${it.detail}" }
        }

        ApplicationManager.getApplication().invokeLater {
            if (project.isDisposed) return@invokeLater
            val notification = NotificationGroupManager.getInstance()
                .getNotificationGroup("CPES Companion")
                .createNotification(title, content, notifType)
            notification.addAction(NotificationAction.createSimple("静默 1 小时") {
                settings.muteNotificationsForHours(1)
                updateStatusBar()
                notification.expire()
            })
            notification.addAction(NotificationAction.createSimple("打开仿真器 Web ↗") {
                BrowserUtil.browse(settings.effectiveSimulatorUrl())
            })
            notification.notify(project)
        }
    }

    private fun updateStatusBar() {
        ApplicationManager.getApplication().invokeLater {
            if (!project.isDisposed) {
                WindowManager.getInstance().getStatusBar(project)?.updateWidget(CpesBusinessDateWidget.ID)
                runCatching {
                    com.finance.cpes.companion.toolwindow.CpesToolWindowService.getInstance(project)
                        .refreshEnvironmentStatusBadge()
                }
            }
        }
    }

    override fun dispose() {
        running.set(false)
        generation.incrementAndGet()
        mergeExecutor.shutdownNow()
    }

    companion object {
        fun getInstance(project: Project): CpesSseEventService =
            project.getService(CpesSseEventService::class.java)
    }
}
