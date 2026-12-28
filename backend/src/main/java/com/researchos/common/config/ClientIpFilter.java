package com.researchos.common.config;

import com.researchos.common.util.ClientIpContext;
import com.researchos.common.util.RequestIps;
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
 * 请求入口写入客户端 IP，供平台 API 按 IP 日额度统计使用；请求结束立即清理。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class ClientIpFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        ClientIpContext.set(RequestIps.of(request));
        try {
            filterChain.doFilter(request, response);
        } finally {
            ClientIpContext.clear();
        }
    }
}
