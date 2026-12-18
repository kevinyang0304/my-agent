package com.myagent.api.filter;

import com.myagent.common.ApiResponse;
import com.myagent.common.BizException;
import com.myagent.common.ErrorCode;
import com.myagent.common.JsonUtils;
import com.myagent.core.port.out.TokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * 令牌鉴权过滤器。白名单之外的接口一律要求 Bearer 令牌，校验通过后把 userId 写入请求属性与 MDC。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AuthFilter extends OncePerRequestFilter {

    public static final String USER_ID_ATTRIBUTE = "userId";

    private static final Set<String> WHITELIST = Set.of(
            "/api/auth/login",
            "/actuator/health",
            "/actuator/health/liveness",
            "/actuator/health/readiness");

    private final TokenService tokenService;

    public AuthFilter(TokenService tokenService) {
        this.tokenService = tokenService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        if (WHITELIST.contains(path) || "OPTIONS".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            writeUnauthorized(response, "缺少访问令牌");
            return;
        }

        try {
            String userId = tokenService.verify(header.substring(7).trim());
            request.setAttribute(USER_ID_ATTRIBUTE, userId);
            MDC.put("userId", userId);
            filterChain.doFilter(request, response);
        } catch (BizException e) {
            writeUnauthorized(response, e.getMessage());
        } finally {
            MDC.remove("userId");
        }
    }

    private void writeUnauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(JsonUtils.toJson(ApiResponse.error(ErrorCode.UNAUTHORIZED, message)));
    }
}
