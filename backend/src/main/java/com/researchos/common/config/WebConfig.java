package com.researchos.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 跨域配置：白名单由 CORS_ALLOWED_ORIGINS 控制，与 SecurityConfig 共用同一份来源。
 * allowCredentials(true) 不能与 allowedOrigins("*") 组合，这里用 allowedOriginPatterns。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final CorsOrigins corsOrigins;

    public WebConfig(CorsOrigins corsOrigins) {
        this.corsOrigins = corsOrigins;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns(corsOrigins.patterns().toArray(new String[0]))
                .allowedMethods("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS")
                .allowedHeaders("*")
                .exposedHeaders("X-Trace-Id")
                .allowCredentials(true)
                .maxAge(3600);
    }
}
