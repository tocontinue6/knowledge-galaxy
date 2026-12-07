package com.researchos.common.aspect;

import com.researchos.common.result.Result;
import com.researchos.common.util.TraceIdHolder;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * @WebLog 的实现：只记录可安全落盘的摘要字段。
 */
@Aspect
@Component
public class WebLogAspect {

    private static final Logger log = LoggerFactory.getLogger(WebLogAspect.class);

    @Around("@annotation(webLog)")
    public Object around(ProceedingJoinPoint joinPoint, WebLog webLog) throws Throwable {
        long start = System.currentTimeMillis();
        String uri = "";
        String method = "";
        String ip = "";
        ServletRequestAttributes attributes =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            HttpServletRequest request = attributes.getRequest();
            uri = request.getRequestURI();
            method = request.getMethod();
            ip = resolveIp(request);
        }
        try {
            Object result = joinPoint.proceed();
            log.info("请求完成 traceId={} {} {} ip={} cost={}ms code={}", TraceIdHolder.get(), method, uri, ip,
                    System.currentTimeMillis() - start, codeOf(result));
            return result;
        } catch (Throwable ex) {
            log.warn("请求失败 traceId={} {} {} ip={} cost={}ms error={}", TraceIdHolder.get(), method, uri, ip,
                    System.currentTimeMillis() - start, ex.getMessage());
            throw ex;
        }
    }

    private Object codeOf(Object result) {
        if (result instanceof Result<?> r) {
            return r.getCode();
        }
        return "n/a";
    }

    private String resolveIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
