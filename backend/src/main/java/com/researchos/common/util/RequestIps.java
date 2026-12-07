package com.researchos.common.util;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 客户端 IP 解析：优先 X-Forwarded-For 首段，其次 remoteAddr。
 * 限流与审计共用同一规则，避免两处口径不一致。
 */
public final class RequestIps {

    private RequestIps() {
    }

    public static String of(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
