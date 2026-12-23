package com.researchos.reference.search;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 学术检索（Crossref / OpenAlex / Semantic Scholar / Unpaywall）配置。
 * 所有地址、邮箱、Key、代理与限流参数均支持环境变量覆盖；Key 不写入代码、不暴露给前端。
 */
@Component
@ConfigurationProperties(prefix = "app.reference-search")
public class AcademicSearchProperties {

    /** 联系邮箱：用于 Crossref 礼貌池 mailto；未配置时不带 mailto */
    private String contactEmail = "";
    /** Unpaywall 要求提供真实可联系邮箱；为空时跳过 Unpaywall 并在结果中给出警告 */
    private String unpaywallEmail = "";

    private String crossrefBaseUrl = "https://api.crossref.org";
    private String openalexBaseUrl = "https://api.openalex.org";
    private String semanticScholarBaseUrl = "https://api.semanticscholar.org/graph/v1";
    private String unpaywallBaseUrl = "https://api.unpaywall.org/v2";

    /** 可选 HTTP 代理（如 http://127.0.0.1:7890），为空则直连；用于本机网络无法直连数据源的场景 */
    private String proxy = "";
    /** 可选 OpenAlex API Key（礼貌池/更高限额） */
    private String openalexApiKey = "";
    /** 可选 Semantic Scholar API Key（x-api-key，提高限额） */
    private String semanticScholarApiKey = "";
    /** 可选 NASA ADS API Token（用于 ADS 条码检索，未配置时跳过 ADS 导入） */
    private String adsToken = "";

    private int connectTimeoutMs = 5000;
    private int requestTimeoutMs = 15000;
    private int maxAttempts = 2;

    /** 响应缓存有效期（分钟）与最大条数 */
    private int cacheTtlMinutes = 1440;
    private int cacheMaxSize = 2000;

    /** 批量检索并发线程数 */
    private int concurrency = 4;

    /** 各数据源最小请求间隔（毫秒），用于限流 */
    private long crossrefMinIntervalMs = 200;
    private long openalexMinIntervalMs = 100;
    private long semanticScholarMinIntervalMs = 1100;
    private long unpaywallMinIntervalMs = 200;

    public String getContactEmail() {
        return contactEmail;
    }

    public void setContactEmail(String contactEmail) {
        this.contactEmail = contactEmail;
    }

    public String getUnpaywallEmail() {
        return unpaywallEmail;
    }

    public void setUnpaywallEmail(String unpaywallEmail) {
        this.unpaywallEmail = unpaywallEmail;
    }

    public String getCrossrefBaseUrl() {
        return crossrefBaseUrl;
    }

    public void setCrossrefBaseUrl(String crossrefBaseUrl) {
        this.crossrefBaseUrl = crossrefBaseUrl;
    }

    public String getOpenalexBaseUrl() {
        return openalexBaseUrl;
    }

    public void setOpenalexBaseUrl(String openalexBaseUrl) {
        this.openalexBaseUrl = openalexBaseUrl;
    }

    public String getSemanticScholarBaseUrl() {
        return semanticScholarBaseUrl;
    }

    public void setSemanticScholarBaseUrl(String semanticScholarBaseUrl) {
        this.semanticScholarBaseUrl = semanticScholarBaseUrl;
    }

    public String getUnpaywallBaseUrl() {
        return unpaywallBaseUrl;
    }

    public void setUnpaywallBaseUrl(String unpaywallBaseUrl) {
        this.unpaywallBaseUrl = unpaywallBaseUrl;
    }

    public String getProxy() {
        return proxy;
    }

    public void setProxy(String proxy) {
        this.proxy = proxy;
    }

    public String getOpenalexApiKey() {
        return openalexApiKey;
    }

    public void setOpenalexApiKey(String openalexApiKey) {
        this.openalexApiKey = openalexApiKey;
    }

    public String getSemanticScholarApiKey() {
        return semanticScholarApiKey;
    }

    public void setSemanticScholarApiKey(String semanticScholarApiKey) {
        this.semanticScholarApiKey = semanticScholarApiKey;
    }

    public String getAdsToken() {
        return adsToken;
    }

    public void setAdsToken(String adsToken) {
        this.adsToken = adsToken;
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

    public int getCacheTtlMinutes() {
        return cacheTtlMinutes;
    }

    public void setCacheTtlMinutes(int cacheTtlMinutes) {
        this.cacheTtlMinutes = cacheTtlMinutes;
    }

    public int getCacheMaxSize() {
        return cacheMaxSize;
    }

    public void setCacheMaxSize(int cacheMaxSize) {
        this.cacheMaxSize = cacheMaxSize;
    }

    public int getConcurrency() {
        return concurrency;
    }

    public void setConcurrency(int concurrency) {
        this.concurrency = concurrency;
    }

    public long getCrossrefMinIntervalMs() {
        return crossrefMinIntervalMs;
    }

    public void setCrossrefMinIntervalMs(long crossrefMinIntervalMs) {
        this.crossrefMinIntervalMs = crossrefMinIntervalMs;
    }

    public long getOpenalexMinIntervalMs() {
        return openalexMinIntervalMs;
    }

    public void setOpenalexMinIntervalMs(long openalexMinIntervalMs) {
        this.openalexMinIntervalMs = openalexMinIntervalMs;
    }

    public long getSemanticScholarMinIntervalMs() {
        return semanticScholarMinIntervalMs;
    }

    public void setSemanticScholarMinIntervalMs(long semanticScholarMinIntervalMs) {
        this.semanticScholarMinIntervalMs = semanticScholarMinIntervalMs;
    }

    public long getUnpaywallMinIntervalMs() {
        return unpaywallMinIntervalMs;
    }

    public void setUnpaywallMinIntervalMs(long unpaywallMinIntervalMs) {
        this.unpaywallMinIntervalMs = unpaywallMinIntervalMs;
    }
}
