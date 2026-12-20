package com.finance.billsim.web;

import com.finance.billsim.service.IdeDictionaryAndSampleService;
import com.finance.billsim.service.IdeEnvironmentEventBus;
import com.finance.billsim.service.IdeXmlPrecheckService;
import java.util.List;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * IntelliJ IDEA 联调插件（CPES Companion）服务端配套 API。
 *
 * <p><b>职责契约：</b>HTTP 边界：提供无状态 XML/191B 报头预检、共享环境防背刺 SSE 广播、
 * CPES V1.4 权威词典、官方 XSD 样例查询与合规模拟下行触发接口；不绕过任何核心协议校验。
 * <p><b>结构说明：</b>全部端点归口在 {@code /api/ide/**}，与管理前端 API 保持清晰隔离。
 * <p><b>关键不变量：</b>预检与字典查询零落库、零业务副作用；模拟下行必须经过真实 XSD、签名与 Outbox。
 */
@RestController
@RequestMapping("/api/ide")
public class IdeCompanionController {
    private final IdeXmlPrecheckService xmlPrecheckService;
    private final IdeEnvironmentEventBus eventBus;
    private final IdeDictionaryAndSampleService dictionaryAndSampleService;

    /**
     * 构造 IDEA 插件配套控制器。
     *
     * @param xmlPrecheckService 无状态 XML 与 191 字节报头预检服务。
     * @param eventBus 共享环境变更 SSE 广播总线。
     * @param dictionaryAndSampleService 权威词典、样例生成与模拟下行触发服务。
     */
    public IdeCompanionController(
        IdeXmlPrecheckService xmlPrecheckService,
        IdeEnvironmentEventBus eventBus,
        IdeDictionaryAndSampleService dictionaryAndSampleService
    ) {
        this.xmlPrecheckService = xmlPrecheckService;
        this.eventBus = eventBus;
        this.dictionaryAndSampleService = dictionaryAndSampleService;
    }

    /**
     * 无状态预检 XML 或完整 191 字节传输报文（F-03）。
     *
     * @param body 请求体，支持 {@code payload}、{@code rawBase64}、{@code messageCode}、{@code direction}。
     *
     * @return 结构化校验结果（不落库、不消耗流水号）。
     */
    @PostMapping("/validate-xml")
    public Map<String, Object> validateXml(@RequestBody(required = false) Map<String, String> body) {
        String payload = body == null ? "" : body.get("payload");
        String rawBase64 = body == null ? "" : body.get("rawBase64");
        String messageCode = body == null ? "" : body.get("messageCode");
        String direction = body == null ? "" : body.get("direction");
        return xmlPrecheckService.precheck(payload, rawBase64, messageCode, direction);
    }

    /**
     * 建立共享环境变更防背刺 SSE 实时事件流（F-12）。
     *
     * @param channelCode 可选的 6 位渠道代码，用于订阅该渠道专属告警。
     *
     * @return SSE 发射器。
     */
    @GetMapping(value = "/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter subscribeEvents(
        @RequestParam(name = "channelCode", required = false, defaultValue = "") String channelCode
    ) {
        return eventBus.subscribe(channelCode);
    }

    /**
     * 查询最近共享环境变更事件列表（供插件启动同步或断线兜底）。
     *
     * @param channelCode 可选的 6 位渠道代码过滤条件。
     * @param limit 返回上限（1..50）。
     *
     * @return 按时间倒序排列的事件列表。
     */
    @GetMapping("/events/recent")
    public List<IdeEnvironmentEventBus.IdeEnvironmentEvent> recentEvents(
        @RequestParam(name = "channelCode", required = false, defaultValue = "") String channelCode,
        @RequestParam(name = "limit", defaultValue = "20") int limit
    ) {
        return eventBus.recent(channelCode, limit);
    }

    /**
     * 获取 CPES V1.4 权威词典（报文、码值、XML 标签中文释义与错误码指南）。
     *
     * @return 词典快照。
     */
    @GetMapping("/dictionary")
    public Map<String, Object> dictionary() {
        return dictionaryAndSampleService.dictionarySnapshot();
    }

    /**
     * 获取指定报文的标准合规 XML 样例与核心字段速查表（F-02）。
     *
     * @param code CPES 报文号（支持宽容写法如 nes006）。
     * @param direction 可选方向（U 或 D）。
     *
     * @return 合规样例与字段列表。
     */
    @GetMapping("/messages/{code}/sample")
    public Map<String, Object> messageSample(
        @PathVariable("code") String code,
        @RequestParam(name = "direction", required = false, defaultValue = "") String direction
    ) {
        return dictionaryAndSampleService.sampleForMessage(code, direction);
    }

    /**
     * 向指定 6 位外部渠道触发一条真实合规的模拟下行报文（F-02）。
     *
     * @param body 请求体，包含 {@code messageCode}、{@code targetChannelCode} 与可选 {@code packageNo}。
     *
     * @return 入库记录与 Outbox 投递结果。
     */
    @PostMapping("/downlinks/trigger-sample")
    public Map<String, Object> triggerSampleDownlink(
        @RequestBody(required = false) Map<String, String> body
    ) {
        String messageCode = body == null ? "" : body.get("messageCode");
        String targetChannelCode = body == null ? "" : body.get("targetChannelCode");
        String packageNo = body == null ? "" : body.get("packageNo");
        return dictionaryAndSampleService.triggerSampleDownlink(
            messageCode,
            targetChannelCode,
            packageNo
        );
    }
}
