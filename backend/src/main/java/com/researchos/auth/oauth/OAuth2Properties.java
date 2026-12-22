package com.researchos.auth.oauth;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Google / GitHub OAuth2 登录配置。端点地址均可覆盖，便于使用本地 Mock 做协议自检。
 * 缺少 client-id/client-secret 不阻塞启动，仅对应登录入口返回可读提示。
 */
@Component
@ConfigurationProperties(prefix = "app.oauth2")
public class OAuth2Properties {

    private int stateTtlSeconds = 600;
    private int httpTimeoutMs = 15000;
    private String frontendBaseUrl = "http://localhost:5173";
    private Provider google = new Provider();
    private Provider github = new Provider();

    public int getStateTtlSeconds() {
        return stateTtlSeconds;
    }

    public void setStateTtlSeconds(int stateTtlSeconds) {
        this.stateTtlSeconds = stateTtlSeconds;
    }

    public int getHttpTimeoutMs() {
        return httpTimeoutMs;
    }

    public void setHttpTimeoutMs(int httpTimeoutMs) {
        this.httpTimeoutMs = httpTimeoutMs;
    }

    public String getFrontendBaseUrl() {
        return frontendBaseUrl;
    }

    public void setFrontendBaseUrl(String frontendBaseUrl) {
        this.frontendBaseUrl = frontendBaseUrl;
    }

    public Provider getGoogle() {
        return google;
    }

    public void setGoogle(Provider google) {
        this.google = google;
    }

    public Provider getGithub() {
        return github;
    }

    public void setGithub(Provider github) {
        this.github = github;
    }

    /** 单个 OAuth2 提供方配置 */
    public static class Provider {

        private String clientId = "";
        private String clientSecret = "";
        private String authorizeUrl = "";
        private String tokenUrl = "";
        private String userinfoUrl = "";
        private String emailsUrl = "";
        private String redirectUri = "";
        private String scope = "";

        public String getClientId() {
            return clientId;
        }

        public void setClientId(String clientId) {
            this.clientId = clientId;
        }

        public String getClientSecret() {
            return clientSecret;
        }

        public void setClientSecret(String clientSecret) {
            this.clientSecret = clientSecret;
        }

        public String getAuthorizeUrl() {
            return authorizeUrl;
        }

        public void setAuthorizeUrl(String authorizeUrl) {
            this.authorizeUrl = authorizeUrl;
        }

        public String getTokenUrl() {
            return tokenUrl;
        }

        public void setTokenUrl(String tokenUrl) {
            this.tokenUrl = tokenUrl;
        }

        public String getUserinfoUrl() {
            return userinfoUrl;
        }

        public void setUserinfoUrl(String userinfoUrl) {
            this.userinfoUrl = userinfoUrl;
        }

        public String getEmailsUrl() {
            return emailsUrl;
        }

        public void setEmailsUrl(String emailsUrl) {
            this.emailsUrl = emailsUrl;
        }

        public String getRedirectUri() {
            return redirectUri;
        }

        public void setRedirectUri(String redirectUri) {
            this.redirectUri = redirectUri;
        }

        public String getScope() {
            return scope;
        }

        public void setScope(String scope) {
            this.scope = scope;
        }

        /** 登录所需配置是否完整 */
        public boolean isConfigured() {
            return notBlank(clientId) && notBlank(clientSecret) && notBlank(authorizeUrl)
                    && notBlank(tokenUrl) && notBlank(userinfoUrl) && notBlank(redirectUri);
        }

        private static boolean notBlank(String value) {
            return value != null && !value.isBlank();
        }
    }
}
