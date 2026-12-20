package com.finance.billsim.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import javax.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 双模 AI 接入运行时开关与访问口令策略服务。
 *
 * <p>运行时配置持久化在 {@code sim_runtime_parameter} 中（键名：{@code ai.mcp.enabled}、
 * {@code ai.mcp.token}），修改后立即全局生效且不写入属性文件；口令为空表示内网免密模式，
 * 配置后强制校验 {@code Authorization: Bearer <token>}、{@code X-CPES-AI-Token} 或 {@code ?token=}。
 */
@Service
public class AiAccessPolicyService {
    public static final String PARAM_ENABLED = "ai.mcp.enabled";
    public static final String PARAM_TOKEN = "ai.mcp.token";

    private final RuntimeParameterStore parameterStore;

    /**
     * 构造 AI 接入策略服务。
     *
     * @param parameterStore 运行时数据库参数存储。
     */
    public AiAccessPolicyService(RuntimeParameterStore parameterStore) {
        this.parameterStore = parameterStore;
    }

    /**
     * 判断双模 AI 接入层当前是否处于开启状态（默认开启）。
     *
     * @return 开启返回 {@code true}，显式关闭返回 {@code false}。
     */
    public boolean isEnabled() {
        String raw = parameterStore.find(PARAM_ENABLED);
        if (raw == null || raw.trim().isEmpty()) {
            return true;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return !"false".equals(normalized) && !"0".equals(normalized) && !"off".equals(normalized);
    }

    /**
     * 读取当前生效的访问口令；未配置时返回空字符串。
     *
     * @return 去除首尾空白后的口令文本，未配置时为空字符串。
     */
    public String currentToken() {
        String raw = parameterStore.find(PARAM_TOKEN);
        return raw == null ? "" : raw.trim();
    }

    /**
     * 更新运行时总开关与可选访问口令。
     *
     * <p>若 {@code clearToken} 为 {@code true} 则删除口令恢复内网免密；否则当 {@code token} 非空时更新口令，
     * 传入 {@code null} 时保持现有口令不变。
     *
     * @param enabled 可选总开关值，为 {@code null} 时不修改。
     * @param token 可选新口令文本，为 {@code null} 时不修改；空串等价于清空。
     * @param clearToken 是否显式清空口令恢复免密模式。
     * @return 更新后的脱敏配置快照。
     */
    public Map<String, Object> updateConfig(Boolean enabled, String token, boolean clearToken) {
        if (enabled != null) {
            parameterStore.put(PARAM_ENABLED, enabled ? "true" : "false");
        }
        if (clearToken) {
            parameterStore.put(PARAM_TOKEN, null);
        } else if (token != null) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                parameterStore.put(PARAM_TOKEN, null);
            } else {
                if (trimmed.length() > 128) {
                    throw new AiAccessException(
                        HttpStatus.BAD_REQUEST,
                        "AI_TOKEN_TOO_LONG",
                        "访问口令长度不能超过 128 个字符"
                    );
                }
                parameterStore.put(PARAM_TOKEN, trimmed);
            }
        }
        return configView();
    }

    /**
     * 返回供前端页面展示的脱敏配置快照（不回传明文口令，只返回配置状态与首尾掩码）。
     *
     * @return 包含 {@code enabled}、{@code tokenRequired} 与 {@code tokenPreview} 的映射。
     */
    public Map<String, Object> configView() {
        String token = currentToken();
        boolean tokenRequired = !token.isEmpty();
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("enabled", isEnabled());
        out.put("tokenRequired", tokenRequired);
        out.put("tokenPreview", tokenRequired ? maskToken(token) : "");
        return out;
    }

    /**
     * 对入站 MCP / REST / CLI 工具调用请求执行总开关与访问口令校验。
     *
     * @param request 当前 HTTP 请求，可为 {@code null}（单测内部直调场景）。
     * @throws AiAccessException 当总开关关闭（403）或口令校验失败（401）时抛出。
     */
    public void verifyRequestAccess(HttpServletRequest request) {
        if (!isEnabled()) {
            throw new AiAccessException(
                HttpStatus.FORBIDDEN,
                "AI_ACCESS_DISABLED",
                "AI 接入层（ai.mcp.enabled）已被管理员关闭，请在「测试工具 → AI 接入中心」重新开启"
            );
        }
        String expected = currentToken();
        if (expected.isEmpty()) {
            return;
        }
        String provided = extractToken(request);
        if (provided.isEmpty()) {
            throw new AiAccessException(
                HttpStatus.UNAUTHORIZED,
                "AI_TOKEN_REQUIRED",
                "当前环境已启用 AI 访问口令，请通过 Authorization: Bearer <token>、X-CPES-AI-Token 或 ?token= 提供口令"
            );
        }
        if (!constantTimeEquals(expected, provided)) {
            throw new AiAccessException(
                HttpStatus.UNAUTHORIZED,
                "AI_TOKEN_INVALID",
                "AI 访问口令校验未通过"
            );
        }
    }

    /**
     * 从 HTTP 请求提取调用方提供的口令（按 Bearer 请求头、专用请求头、查询参数顺序）。
     *
     * @param request 当前 HTTP 请求。
     * @return 提取到的口令文本；未提供时返回空字符串。
     */
    public String extractToken(HttpServletRequest request) {
        if (request == null) {
            return "";
        }
        String auth = request.getHeader("Authorization");
        if (auth != null) {
            String trimmed = auth.trim();
            if (trimmed.length() > 7 && "bearer ".equalsIgnoreCase(trimmed.substring(0, 7))) {
                return trimmed.substring(7).trim();
            }
        }
        String customHeader = request.getHeader("X-CPES-AI-Token");
        if (customHeader != null && !customHeader.trim().isEmpty()) {
            return customHeader.trim();
        }
        String queryToken = request.getParameter("token");
        return queryToken == null ? "" : queryToken.trim();
    }

    /**
     * 从请求对象解析客户端 IP（供审计留痕与默认工作站匹配）。
     *
     * @param request 当前 HTTP 请求。
     * @return 规范化后的客户端 IP，未知时返回 {@code "local"}。
     */
    public String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return "local";
        }
        String ip = DevLaneContext.normalizeIp(request.getRemoteAddr());
        return ip == null || ip.isEmpty() ? "local" : ip;
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        return MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.UTF_8),
            actual.getBytes(StandardCharsets.UTF_8)
        );
    }

    private static String maskToken(String token) {
        if (token.length() <= 4) {
            return "****";
        }
        return token.substring(0, 2) + "****" + token.substring(token.length() - 2);
    }
}
