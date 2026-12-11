package com.researchos.common.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

/**
 * 跨域来源白名单，由环境变量 CORS_ALLOWED_ORIGINS（逗号分隔）配置。
 * 默认仅放行本机前端开发端口；部署时改成正式域名，无需改代码。
 */
@Component
public class CorsOrigins {

    private static final List<String> DEFAULT_PATTERNS =
            List.of("http://localhost:5173", "http://127.0.0.1:5173");

    private final List<String> patterns;

    public CorsOrigins(@Value("${app.security.allowed-origins:}") String configured) {
        List<String> parsed = configured == null ? List.of()
                : Arrays.stream(configured.split(","))
                        .map(String::trim)
                        .filter(item -> !item.isEmpty())
                        .toList();
        this.patterns = parsed.isEmpty() ? DEFAULT_PATTERNS : parsed;
    }

    public List<String> patterns() {
        return patterns;
    }
}
