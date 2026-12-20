package com.finance.billsim.web;

import com.finance.billsim.service.DevLaneContext;
import java.io.IOException;
import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 捕获每个入站 HTTP 请求的 TCP 来源 IP，供同渠道下行血缘自动染色使用。
 *
 * <p>与成就墙保持一致：仅读取 {@code request.getRemoteAddr()} 并归一化，不要求业务系统附加任何自定义请求头；
 * 仅对管理端/页面 API（{@code /api/**}）解析可选的 {@code X-Sim-Downlink-Route-Mode} 请求头，
 * 用于支持同事在网页主动发起业务时按浏览器维度一键切换为「统一默认渠道」，且完全不影响外部系统直连 {@code /exchange/inbound}。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class DevLaneRequestFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        String uri = request.getRequestURI();
        String routeMode = DevLaneContext.ROUTE_MODE_AUTO;
        if (uri != null && uri.startsWith("/api/")) {
            routeMode = DevLaneContext.normalizeRouteMode(
                request.getHeader(DevLaneContext.HEADER_DOWNLINK_ROUTE_MODE)
            );
        }
        DevLaneContext.set(request.getRemoteAddr(), null, routeMode);
        try {
            filterChain.doFilter(request, response);
        } finally {
            DevLaneContext.clear();
        }
    }
}
