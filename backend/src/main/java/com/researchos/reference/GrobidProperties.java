package com.researchos.reference;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * GROBID 服务配置。默认连接本机独立容器（deploy/grobid/docker-compose.yml）。
 * 参数全部支持环境变量覆盖，不包含任何密钥。
 */
@Component
@ConfigurationProperties(prefix = "app.grobid")
public class GrobidProperties {

    /** GROBID 服务地址，例如 http://127.0.0.1:8070 */
    private String baseUrl = "http://127.0.0.1:8070";
    /** 建立连接超时（毫秒） */
    private int connectTimeoutMs = 5000;
    /** 单次提取请求超时（毫秒） */
    private int requestTimeoutMs = 120000;
    /** 最大尝试次数，包含首次调用；仅对网络错误与 5xx 重试 */
    private int maxAttempts = 2;

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public int getRequestTimeoutMs() {
        return requestTimeoutMs;
    }

    public void setRequestTimeoutMs(int requestTimeoutMs) {
        this.requestTimeoutMs = requestTimeoutMs;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }
}
