package com.researchos.common.util;

import org.slf4j.MDC;

import java.util.UUID;

/**
 * 请求链路 ID：写入 MDC 便于日志检索，同时回填响应体与响应头。
 */
public final class TraceIdHolder {

    private static final String MDC_KEY = "traceId";
    private static final ThreadLocal<String> HOLDER = new ThreadLocal<>();

    private TraceIdHolder() {
    }

    public static String get() {
        return HOLDER.get();
    }

    public static String ensure() {
        String current = HOLDER.get();
        if (current == null || current.isEmpty()) {
            current = generate();
            set(current);
        }
        return current;
    }

    public static void set(String traceId) {
        HOLDER.set(traceId);
        MDC.put(MDC_KEY, traceId);
    }

    public static void clear() {
        HOLDER.remove();
        MDC.remove(MDC_KEY);
    }

    private static String generate() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }
}
