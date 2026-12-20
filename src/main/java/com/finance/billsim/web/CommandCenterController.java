package com.finance.billsim.web;

import com.finance.billsim.service.CommandCenterAutopilotService;
import com.finance.billsim.service.CommandCenterEventBus;
import com.finance.billsim.service.CommandCenterQueryService;
import java.util.Map;
import javax.servlet.http.HttpServletRequest;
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
 * 指挥大屏态势快照、SSE 实时脉冲流、票据血缘拆分星图与自动驾驶演练 HTTP 接口。
 *
 * <p><b>职责契约：</b>HTTP 边界：只负责参数解析与调用只读聚合/演练调度服务，不直接读写数据库；
 * SSE 订阅直接返回 {@link SseEmitter}，由 {@link CommandCenterEventBus} 维护连接生命周期。
 */
@RestController
@RequestMapping("/api/command-center")
public class CommandCenterController {
    private final CommandCenterQueryService queryService;
    private final CommandCenterEventBus eventBus;
    private final CommandCenterAutopilotService autopilotService;

    /**
     * 构造指挥大屏控制器。
     *
     * @param queryService 指挥大屏聚合与血缘查询服务。
     * @param eventBus 指挥大屏 SSE 实时脉冲事件总线。
     * @param autopilotService 自动驾驶演练调度器。
     */
    public CommandCenterController(
        CommandCenterQueryService queryService,
        CommandCenterEventBus eventBus,
        CommandCenterAutopilotService autopilotService
    ) {
        this.queryService = queryService;
        this.eventBus = eventBus;
        this.autopilotService = autopilotService;
    }

    /**
     * 读取指挥大屏完整态势快照（默认命中 3 秒只读缓存）。
     *
     * @param force 为 true 时跳过 3 秒缓存立即重算。
     *
     * @return 大屏全景数据。
     */
    @GetMapping("/snapshot")
    public Map<String, Object> snapshot(
        @RequestParam(name = "force", defaultValue = "false") boolean force
    ) {
        return queryService.snapshot(force);
    }

    /**
     * 建立指挥大屏 SSE 实时报文脉冲订阅。
     *
     * @param request HTTP 请求对象，仅用于提取工作站 IP 统计在线端数。
     *
     * @return 长连接 SSE 发射器。
     */
    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(HttpServletRequest request) {
        String ip = request == null ? "unknown" : request.getRemoteAddr();
        return eventBus.subscribe(ip);
    }

    /**
     * 获取推荐展示的代表性票据血缘拆分星图（优先挑选近期含拆包关系的票包）。
     *
     * @return 血缘星图结构数据。
     */
    @GetMapping("/genealogy/featured")
    public Map<String, Object> featuredGenealogy() {
        return queryService.featuredGenealogy();
    }

    /**
     * 按 30 位票据包号查询血缘拆分树与状态演化时间轴。
     *
     * @param packageNo 30 位票据包号。
     *
     * @return 血缘星图结构数据。
     */
    @GetMapping("/genealogy/{packageNo}")
    public Map<String, Object> genealogy(@PathVariable("packageNo") String packageNo) {
        return queryService.genealogy(packageNo);
    }

    /**
     * 启动指挥大屏自动驾驶演练（仅内部虚拟渠道）。
     *
     * @param body 包含 scenarioCode、intervalMs、loop 的可选参数体。
     * @param request HTTP 请求对象，用于记录发起端 IP。
     *
     * @return 启动后的自动驾驶运行态快照。
     */
    @PostMapping("/autopilot/start")
    public Map<String, Object> startAutopilot(
        @RequestBody(required = false) Map<String, Object> body,
        HttpServletRequest request
    ) {
        String scenarioCode = body == null || body.get("scenarioCode") == null
            ? "FULL_LIFECYCLE"
            : String.valueOf(body.get("scenarioCode"));
        Long intervalMs = null;
        if (body != null && body.get("intervalMs") instanceof Number) {
            intervalMs = ((Number) body.get("intervalMs")).longValue();
        }
        Boolean loop = body != null && Boolean.TRUE.equals(body.get("loop"));
        String ip = request == null ? "local" : request.getRemoteAddr();
        return autopilotService.start(scenarioCode, intervalMs, loop, ip);
    }

    /**
     * 控制正在运行的自动驾驶演练（PAUSE / RESUME / STOP）。
     *
     * @param body 包含 action 字段的控制体。
     *
     * @return 更新后的运行态快照。
     */
    @PostMapping("/autopilot/control")
    public Map<String, Object> controlAutopilot(
        @RequestBody(required = false) Map<String, Object> body
    ) {
        String action = body == null || body.get("action") == null
            ? "STOP"
            : String.valueOf(body.get("action"));
        return autopilotService.control(action);
    }
}
