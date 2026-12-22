package com.researchos.integration.zotero.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Zotero 集成配置：OAuth 1.0a 凭证、回调地址、Web API 基址与导入限制。
 * 缺少 client-key/secret 不阻塞启动，仅登录与连接入口返回可读提示。
 */
@Component
@ConfigurationProperties(prefix = "app.zotero")
public class ZoteroProperties {

    private String clientKey = "";
    private String clientSecret = "";
    private String oauthCallbackUrl = "http://localhost:8080/api/v1/zotero/oauth/callback";
    private String oauthBaseUrl = "https://www.zotero.org";
    private String apiBaseUrl = "https://api.zotero.org";
    private String frontendBaseUrl = "http://localhost:5173";
    private boolean devApiKeyEnabled = false;
    private int oauthStateTtlSeconds = 600;
    private int httpTimeoutMs = 15000;
    private int importBatchSize = 25;
    private int maxPdfSizeMb = 50;

    public String getClientKey() {
        return clientKey;
    }

    public void setClientKey(String clientKey) {
        this.clientKey = clientKey;
    }

    public String getClientSecret() {
        return clientSecret;
    }

    public void setClientSecret(String clientSecret) {
        this.clientSecret = clientSecret;
    }

    public String getOauthCallbackUrl() {
        return oauthCallbackUrl;
    }

    public void setOauthCallbackUrl(String oauthCallbackUrl) {
        this.oauthCallbackUrl = oauthCallbackUrl;
    }

    public String getOauthBaseUrl() {
        return oauthBaseUrl;
    }

    public void setOauthBaseUrl(String oauthBaseUrl) {
        this.oauthBaseUrl = oauthBaseUrl;
    }

    public String getApiBaseUrl() {
        return apiBaseUrl;
    }

    public void setApiBaseUrl(String apiBaseUrl) {
        this.apiBaseUrl = apiBaseUrl;
    }

    public String getFrontendBaseUrl() {
        return frontendBaseUrl;
    }

    public void setFrontendBaseUrl(String frontendBaseUrl) {
        this.frontendBaseUrl = frontendBaseUrl;
    }

    public boolean isDevApiKeyEnabled() {
        return devApiKeyEnabled;
    }

    public void setDevApiKeyEnabled(boolean devApiKeyEnabled) {
        this.devApiKeyEnabled = devApiKeyEnabled;
    }

    public int getOauthStateTtlSeconds() {
        return oauthStateTtlSeconds;
    }

    public void setOauthStateTtlSeconds(int oauthStateTtlSeconds) {
        this.oauthStateTtlSeconds = oauthStateTtlSeconds;
    }

    public int getHttpTimeoutMs() {
        return httpTimeoutMs;
    }

    public void setHttpTimeoutMs(int httpTimeoutMs) {
        this.httpTimeoutMs = httpTimeoutMs;
    }

    public int getImportBatchSize() {
        return importBatchSize;
    }

    public void setImportBatchSize(int importBatchSize) {
        this.importBatchSize = importBatchSize;
    }

    public int getMaxPdfSizeMb() {
        return maxPdfSizeMb;
    }

    public void setMaxPdfSizeMb(int maxPdfSizeMb) {
        this.maxPdfSizeMb = maxPdfSizeMb;
    }

    /** OAuth 应用凭证是否已配置 */
    public boolean oauthConfigured() {
        return clientKey != null && !clientKey.isBlank()
                && clientSecret != null && !clientSecret.isBlank();
    }
}
