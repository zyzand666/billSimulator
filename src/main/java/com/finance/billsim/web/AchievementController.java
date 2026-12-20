package com.finance.billsim.web;

import com.finance.billsim.service.AchievementService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 工位成就档案接口。
 *
 * <p><b>职责契约：</b>HTTP 边界：本类只从请求来源解析客户端 IP、绑定徽章同步请求并调用成就服务，
 * 不直接访问数据库，也不接受请求体中的 IP 或用户标识。
 * <p><b>结构说明：</b>对外动作包括 `load`、`sync` 和 `reset`；返回 `clientIp` 与徽章标识到解锁时间的映射。
 * <p><b>关键不变量：</b>工位标识只取 `request.getRemoteAddr()` 并归一化 IPv4 映射地址，
 * 不信任客户端提交的 `X-Forwarded-For`；当前部署为浏览器直连，不经过反向代理。
 */
@RestController
@RequestMapping("/api/achievements")
public class AchievementController {
    private static final String UNKNOWN_CLIENT_IP = "0.0.0.0";

    private final AchievementService achievementService;

    /**
     * 构造 `AchievementController` 并保存成就服务。
     *
     * <p>实现要点：只保存业务服务，不执行数据库或网络副作用。
     *
     * @param achievementService 成就档案服务。
     */
    public AchievementController(AchievementService achievementService) {
        this.achievementService = achievementService;
    }

    /**
     * 查询当前工位已保存的成就。
     *
     * <p>实现要点：按请求来源 IP 读取成就档案；未生成档案时返回空徽章映射和当前 IP。
     *
     * @param request 当前 HTTP 请求，用于获取客户端地址。
     * @return 含 `clientIp` 和 `badges` 的结果。
     */
    @GetMapping
    public Map<String, Object> load(HttpServletRequest request) {
        return achievementService.load(clientIp(request));
    }

    /**
     * 查询工位成就 Top 5 排行榜及当前工位排名（按点亮卡片数降序，同数按更早达成排序）。
     *
     * @param request 当前 HTTP 请求，用于识别当前工位 IP。
     * @return 含 `clientIp`、`totalRanked`、`inTop`、`top`、`myRank` 的排行榜结果。
     */
    @GetMapping("/leaderboard")
    public Map<String, Object> leaderboard(HttpServletRequest request) {
        return achievementService.leaderboard(clientIp(request), 5);
    }

    /**
     * 合并当前工位本地徽章和服务端徽章。
     *
     * <p>实现要点：请求体只读取 `badges` 映射，徽章标识和数量由服务层校验；IP 始终取请求来源地址，
     * 请求体中的任何 `clientIp` 字段都会被忽略。
     *
     * @param body 可选的同步请求体，包含 `badges` 映射。
     * @param request 当前 HTTP 请求，用于获取客户端地址。
     * @return 合并后的完整成就结果。
     */
    @PostMapping("/sync")
    public Map<String, Object> sync(
        @RequestBody(required = false) Map<String, Object> body,
        HttpServletRequest request
    ) {
        return achievementService.sync(
            clientIp(request),
            stringMap(body, "badges"),
            stringMap(body, "contexts"),
            progressMap(body)
        );
    }

    /**
     * 清空当前工位的成就收集进度。
     *
     * <p>实现要点：只按请求来源 IP 删除徽章明细，不影响其他工位；档案保留以便重新收集。
     *
     * @param request 当前 HTTP 请求，用于获取客户端地址。
     * @return 清空后的空徽章结果。
     */
    @PostMapping("/reset")
    public Map<String, Object> reset(HttpServletRequest request) {
        return achievementService.reset(clientIp(request));
    }

    /**
     * 从请求体提取字符串映射（用于 `badges` 与 `contexts`）。
     */
    private Map<String, String> stringMap(Map<String, Object> body, String field) {
        if (body == null) {
            return Collections.emptyMap();
        }
        Object raw = body.get(field);
        if (!(raw instanceof Map)) {
            return Collections.emptyMap();
        }
        Map<String, String> result = new LinkedHashMap<String, String>();
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) raw).entrySet()) {
            if (entry.getKey() != null && entry.getValue() instanceof String) {
                result.put(String.valueOf(entry.getKey()), (String) entry.getValue());
            }
        }
        return result;
    }

    /**
     * 从请求体提取多步进度映射（`progress`: badgeId -> 字符串步骤列表）。
     */
    private Map<String, List<String>> progressMap(Map<String, Object> body) {
        if (body == null) {
            return Collections.emptyMap();
        }
        Object raw = body.get("progress");
        if (!(raw instanceof Map)) {
            return Collections.emptyMap();
        }
        Map<String, List<String>> result = new LinkedHashMap<String, List<String>>();
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) raw).entrySet()) {
            if (entry.getKey() == null || !(entry.getValue() instanceof Collection)) {
                continue;
            }
            List<String> items = new ArrayList<String>();
            for (Object item : (Collection<?>) entry.getValue()) {
                if (item instanceof String) {
                    items.add((String) item);
                }
            }
            result.put(String.valueOf(entry.getKey()), items);
        }
        return result;
    }

    /**
     * 解析并归一化请求来源 IP。
     *
     * <p>实现要点：直接读取 `remoteAddr`，把 IPv4 映射 IPv6 地址还原为 IPv4，把本机 IPv6 环回
     * 统一为 `127.0.0.1`，并去除 IPv6 作用域后缀；不读取可伪造的转发头。
     *
     * @param request 当前 HTTP 请求。
     * @return 归一化后的工位 IP。
     */
    private String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        if (remote == null || remote.trim().isEmpty()) {
            return UNKNOWN_CLIENT_IP;
        }
        String ip = remote.trim();
        if (ip.startsWith("::ffff:")) {
            ip = ip.substring("::ffff:".length());
        }
        if ("::1".equals(ip) || "0:0:0:0:0:0:0:1".equals(ip)) {
            return "127.0.0.1";
        }
        int scope = ip.indexOf('%');
        if (scope > 0) {
            ip = ip.substring(0, scope);
        }
        return ip.isEmpty() ? UNKNOWN_CLIENT_IP : ip;
    }
}
