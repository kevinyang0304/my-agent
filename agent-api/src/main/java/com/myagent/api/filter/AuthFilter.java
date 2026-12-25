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

    /**
     * 注入令牌服务。
     * <p><b>注意：</b>依赖的是 core 的出站端口 TokenService，具体签名算法由 infrastructure 实现，过滤器不感知；
     * 不要把 TokenService 换成具体的 JWT 工具类，否则接口层会反向依赖基础设施模块。
     *
     * @param tokenService 令牌校验服务，校验失败抛 BizException
     */
    public AuthFilter(TokenService tokenService) {
        this.tokenService = tokenService;
    }

    /**
     * 校验 Bearer 令牌，通过后把 userId 写入请求属性再放行。
     * <p><b>注意：</b>白名单路径与 OPTIONS 预检必须直接放行，否则浏览器的跨域预检拿不到 CORS 响应头而直接失败；
     * 鉴权失败只写响应后 return，绝不能再调用 filterChain.doFilter，否则请求会带着空身份继续进入业务层；
     * 中断链意味着后续 TraceIdFilter 之前建立的上下文仍要靠 MDC 清理兜底，因此这里的 finally 只移除 userId 键，
     * 不能改成 MDC.clear()，否则会把 traceId 一起清掉导致日志断链。
     *
     * @param request     当前 HTTP 请求，从中读取 Authorization 头
     * @param response    当前 HTTP 响应，鉴权失败时写入 401 JSON
     * @param filterChain 过滤器链，仅鉴权通过才继续
     * @throws ServletException 后续过滤器抛出时原样向上传递
     * @throws IOException      写错误响应或后续过滤器 IO 失败时抛出
     */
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

    /**
     * 输出统一的 401 JSON 响应，供前端识别为登录态失效。
     * <p><b>注意：</b>必须显式写 charset=UTF-8，只写 application/json 时中文提示在部分客户端会乱码；
     * 提示文案来自触发异常的 message，因此不要把令牌原文、解析细节、过期时间等写进去，
     * 避免被用来探测令牌结构与有效期。
     *
     * @param response 当前 HTTP 响应
     * @param message  返回给调用方的提示文案，会原样进入响应体
     * @throws IOException 写响应体失败时抛出
     */
    private void writeUnauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(JsonUtils.toJson(ApiResponse.error(ErrorCode.UNAUTHORIZED, message)));
    }
}
