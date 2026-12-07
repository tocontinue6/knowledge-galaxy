package com.researchos.auth;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * 认证配置。jwtSecret 必须由环境变量 JWT_SECRET 提供，长度不低于 32 字节。
 */
@Component
@ConfigurationProperties(prefix = "app.auth")
public class AuthProperties {

    private String jwtSecret = "";
    private int accessTtlMinutes = 30;
    private int refreshTtlDays = 7;

    @PostConstruct
    public void validate() {
        int length = jwtSecret.getBytes(StandardCharsets.UTF_8).length;
        if (length < 32) {
            throw new IllegalStateException(
                    "JWT_SECRET 未配置或长度不足 32 字节，请在 .env.local 或环境变量中设置");
        }
    }

    public String getJwtSecret() {
        return jwtSecret;
    }

    public void setJwtSecret(String jwtSecret) {
        this.jwtSecret = jwtSecret;
    }

    public int getAccessTtlMinutes() {
        return accessTtlMinutes;
    }

    public void setAccessTtlMinutes(int accessTtlMinutes) {
        this.accessTtlMinutes = accessTtlMinutes;
    }

    public int getRefreshTtlDays() {
        return refreshTtlDays;
    }

    public void setRefreshTtlDays(int refreshTtlDays) {
        this.refreshTtlDays = refreshTtlDays;
    }
}
