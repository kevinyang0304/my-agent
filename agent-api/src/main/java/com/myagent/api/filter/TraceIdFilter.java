package com.myagent.api.filter;

import com.myagent.common.Ids;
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

/**
 * 链路标识过滤器。traceId 贯穿日志、工具审计与 SSE 错误信息，便于问题定位。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    public static final String TRACE_ID_HEADER = "X-Trace-Id";
    public static final String MDC_TRACE_ID = "traceId";

    /**
     * 为每个请求建立 traceId，写入 MDC 与响应头，让前后端日志能按同一标识串联。
     * <p><b>注意：</b>traceId 直接采信客户端传入的 X-Trace-Id，未做长度与字符校验，网关上游传脏值时会污染日志；
     * 这里顺序是最高优先级，必须早于 AuthFilter 执行，否则 AuthFilter 写入的 userId 会被 MDC.clear() 一并清掉；
     * finally 用 MDC.clear() 而非只删 traceId，是为了把同线程上其它残留键也清干净，防止线程复用串号；
     * 虚拟线程虽不复用，但 Tomcat 线程与异步回调仍可能复用同一 MDC 上下文，清理不能省。
     *
     * @param request     当前 HTTP 请求，可携带上游传入的 X-Trace-Id
     * @param response    当前 HTTP 响应，回写最终使用的 traceId
     * @param filterChain 过滤器链
     * @throws ServletException 后续过滤器抛出时原样向上传递
     * @throws IOException      后续过滤器 IO 失败时抛出
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String traceId = request.getHeader(TRACE_ID_HEADER);
        if (traceId == null || traceId.isBlank()) {
            traceId = Ids.newId();
        }
        MDC.put(MDC_TRACE_ID, traceId);
        response.setHeader(TRACE_ID_HEADER, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.clear();
        }
    }
}
