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
    /** 单个请求最大尝试次数（含首次请求）；保留 ACADEMIC_MAX_ATTEMPTS 环境变量兼容 */
    private int maxAttempts = 4;
    /** 指数退避的基础等待时间（毫秒） */
    private long retryBaseWaitMs = 1000;
    /** 单次重试最大等待时间（毫秒）；Retry-After 超过该值时直接返回限流错误 */
    private long retryMaxWaitMs = 30000;
    /** 单个请求累计最大等待时间（毫秒），避免长时间阻塞任务 */
    private long retryMaxTotalWaitMs = 60000;
    /** 退避随机抖动上限（毫秒），用于打散并发重试 */
    private long retryJitterMs = 250;

    /** 响应缓存有效期（分钟）与最大条数 */
    private int cacheTtlMinutes = 1440;
    private int cacheMaxSize = 2000;

    /** 批量检索并发线程数 */
    private int concurrency = 4;

    /** 各数据源最小请求间隔（毫秒），用于统一频率控制 */
    private long crossrefMinIntervalMs = 200;
    private long openalexMinIntervalMs = 250;
    private long semanticScholarMinIntervalMs = 1100;
    private long unpaywallMinIntervalMs = 200;

    /** 知识节点关联评分权重（百分比，服务层按总权重归一化）：相同具体知识实体 */
    private int knowledgeWeightSameEntity = 35;
    /** 同一知识体系成员 */
    private int knowledgeWeightFamily = 20;
    /** 方法版本、改进或变体 */
    private int knowledgeWeightVariant = 25;
    /** 相同研究问题 */
    private int knowledgeWeightProblem = 10;
    /** 技术路线比较价值 */
    private int knowledgeWeightRouteValue = 10;
    /** 推荐等级阈值：高度相关 */
    private int knowledgeRecommendHigh = 80;
    /** 推荐等级阈值：具有明确知识关联 */
    private int knowledgeRecommendMedium = 60;
    /** 推荐等级阈值：存在一定研究关联（低于该值不进入默认推荐列表） */
    private int knowledgeRecommendSupplement = 40;
    /** 单次知识节点检索最多使用的锚点数量 */
    private int knowledgeMaxAnchors = 6;
    /** 单次知识节点检索最多生成的查询数 */
    private int knowledgeMaxQueries = 10;
    /** 每个查询每个数据源返回候选数量 */
    private int knowledgePerQuery = 10;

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

    public long getRetryBaseWaitMs() {
        return retryBaseWaitMs;
    }

    public void setRetryBaseWaitMs(long retryBaseWaitMs) {
        this.retryBaseWaitMs = retryBaseWaitMs;
    }

    public long getRetryMaxWaitMs() {
        return retryMaxWaitMs;
    }

    public void setRetryMaxWaitMs(long retryMaxWaitMs) {
        this.retryMaxWaitMs = retryMaxWaitMs;
    }

    public long getRetryMaxTotalWaitMs() {
        return retryMaxTotalWaitMs;
    }

    public void setRetryMaxTotalWaitMs(long retryMaxTotalWaitMs) {
        this.retryMaxTotalWaitMs = retryMaxTotalWaitMs;
    }

    public long getRetryJitterMs() {
        return retryJitterMs;
    }

    public void setRetryJitterMs(long retryJitterMs) {
        this.retryJitterMs = retryJitterMs;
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

    public int getKnowledgeWeightSameEntity() {
        return knowledgeWeightSameEntity;
    }

    public void setKnowledgeWeightSameEntity(int knowledgeWeightSameEntity) {
        this.knowledgeWeightSameEntity = knowledgeWeightSameEntity;
    }

    public int getKnowledgeWeightFamily() {
        return knowledgeWeightFamily;
    }

    public void setKnowledgeWeightFamily(int knowledgeWeightFamily) {
        this.knowledgeWeightFamily = knowledgeWeightFamily;
    }

    public int getKnowledgeWeightVariant() {
        return knowledgeWeightVariant;
    }

    public void setKnowledgeWeightVariant(int knowledgeWeightVariant) {
        this.knowledgeWeightVariant = knowledgeWeightVariant;
    }

    public int getKnowledgeWeightProblem() {
        return knowledgeWeightProblem;
    }

    public void setKnowledgeWeightProblem(int knowledgeWeightProblem) {
        this.knowledgeWeightProblem = knowledgeWeightProblem;
    }

    public int getKnowledgeWeightRouteValue() {
        return knowledgeWeightRouteValue;
    }

    public void setKnowledgeWeightRouteValue(int knowledgeWeightRouteValue) {
        this.knowledgeWeightRouteValue = knowledgeWeightRouteValue;
    }

    public int getKnowledgeRecommendHigh() {
        return knowledgeRecommendHigh;
    }

    public void setKnowledgeRecommendHigh(int knowledgeRecommendHigh) {
        this.knowledgeRecommendHigh = knowledgeRecommendHigh;
    }

    public int getKnowledgeRecommendMedium() {
        return knowledgeRecommendMedium;
    }

    public void setKnowledgeRecommendMedium(int knowledgeRecommendMedium) {
        this.knowledgeRecommendMedium = knowledgeRecommendMedium;
    }

    public int getKnowledgeRecommendSupplement() {
        return knowledgeRecommendSupplement;
    }

    public void setKnowledgeRecommendSupplement(int knowledgeRecommendSupplement) {
        this.knowledgeRecommendSupplement = knowledgeRecommendSupplement;
    }

    public int getKnowledgeMaxAnchors() {
        return knowledgeMaxAnchors;
    }

    public void setKnowledgeMaxAnchors(int knowledgeMaxAnchors) {
        this.knowledgeMaxAnchors = knowledgeMaxAnchors;
    }

    public int getKnowledgeMaxQueries() {
        return knowledgeMaxQueries;
    }

    public void setKnowledgeMaxQueries(int knowledgeMaxQueries) {
        this.knowledgeMaxQueries = knowledgeMaxQueries;
    }

    public int getKnowledgePerQuery() {
        return knowledgePerQuery;
    }

    public void setKnowledgePerQuery(int knowledgePerQuery) {
        this.knowledgePerQuery = knowledgePerQuery;
    }
}
