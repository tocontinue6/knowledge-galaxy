package com.researchos.reference.download;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 引用论文 PDF 下载配置（阶段 6）。
 * 安全约束：只允许公网 http/https、逐跳检查重定向、限制大小与超时；网络错误有限重试。
 */
@Component
@ConfigurationProperties(prefix = "app.reference-download")
public class ReferenceDownloadProperties {

    private int connectTimeoutMs = 5000;
    private int requestTimeoutMs = 45000;
    private int maxSizeMb = 50;
    private int maxRedirects = 5;
    /** 单个来源最大尝试次数（含首次），仅对网络错误/5xx/429 重试 */
    private int maxAttempts = 2;
    private long retryBackoffMs = 300L;
    /** 可选 HTTP 代理（本机访问受限网络时使用），默认沿用学术检索代理配置 */
    private String proxy = "";
    private String userAgent = "ResearchOS/1.0 (reference-pdf-fetcher)";
    /** 后台批量下载任务轮询间隔 */
    private long pollIntervalMs = 2000L;
    /** 单篇失败条目人工重试次数上限 */
    private int batchMaxItemRetries = 3;
    /** 服务启动时是否自动将历史核心论文 PDF 归位到核心论文文件夹根目录 */
    private boolean coreFolderBackfillEnabled = true;
    /** 服务启动时是否为历史引用论文 PDF 自动回填文献解析任务 */
    private boolean parseBackfillEnabled = true;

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

    public int getMaxSizeMb() {
        return maxSizeMb;
    }

    public void setMaxSizeMb(int maxSizeMb) {
        this.maxSizeMb = maxSizeMb;
    }

    public int getMaxRedirects() {
        return maxRedirects;
    }

    public void setMaxRedirects(int maxRedirects) {
        this.maxRedirects = maxRedirects;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public long getRetryBackoffMs() {
        return retryBackoffMs;
    }

    public void setRetryBackoffMs(long retryBackoffMs) {
        this.retryBackoffMs = retryBackoffMs;
    }

    public String getProxy() {
        return proxy;
    }

    public void setProxy(String proxy) {
        this.proxy = proxy;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    public long getPollIntervalMs() {
        return pollIntervalMs;
    }

    public void setPollIntervalMs(long pollIntervalMs) {
        this.pollIntervalMs = pollIntervalMs;
    }

    public int getBatchMaxItemRetries() {
        return batchMaxItemRetries;
    }

    public void setBatchMaxItemRetries(int batchMaxItemRetries) {
        this.batchMaxItemRetries = batchMaxItemRetries;
    }

    public boolean isCoreFolderBackfillEnabled() {
        return coreFolderBackfillEnabled;
    }

    public void setCoreFolderBackfillEnabled(boolean coreFolderBackfillEnabled) {
        this.coreFolderBackfillEnabled = coreFolderBackfillEnabled;
    }

    public boolean isParseBackfillEnabled() {
        return parseBackfillEnabled;
    }

    public void setParseBackfillEnabled(boolean parseBackfillEnabled) {
        this.parseBackfillEnabled = parseBackfillEnabled;
    }
}
