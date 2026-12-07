package com.researchos.common.web;

import com.researchos.common.util.TraceIdHolder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 为每个请求生成 traceId：写入 MDC、回填响应头，请求结束后清理线程变量。
 * 优先级最高，确保异常处理器也能拿到 traceId。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Trace-Id";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String incoming = request.getHeader(HEADER);
        TraceIdHolder.set(incoming == null || incoming.isBlank() ? TraceIdHolder.ensure() : incoming.trim());
        try {
            response.setHeader(HEADER, TraceIdHolder.get());
            chain.doFilter(request, response);
        } finally {
            TraceIdHolder.clear();
        }
    }
}
