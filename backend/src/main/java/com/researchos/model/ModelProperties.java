package com.researchos.model;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 模型配置。当前统一走阿里云百炼的 OpenAI 兼容端点，一个 Key 同时服务 LLM 与 Embedding。
 * provider=mock 时使用离线实现，保证无 Key、无网络也能跑通全流程。
 */
@Component
@ConfigurationProperties(prefix = "app.model")
public class ModelProperties {

    private String provider = "mock";
    private String baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1";
    private String apiKey = "";
    private String chatModel = "deepseek-v4.1-flash";
    private String embeddingModel = "text-embedding-v4";
    private int embeddingDim = 1024;
    private int timeoutMs = 60000;
    /** 平台默认模型的每千输入 token 价格（微分），仅用于用量预估展示 */
    private long inputPriceMicros = 0;
    /** 平台默认模型的每千输出 token 价格（微分），仅用于用量预估展示 */
    private long outputPriceMicros = 0;
    /** 平台向量模型每千输入 token 价格（微分，默认 0.5 元/百万 = 500） */
    private long embeddingInputPriceMicros = 500;
    /** 允许使用平台 API Key 的账号邮箱，逗号分隔；默认仅演示账号 */
    private String platformAllowedEmails = "demo@research.local";
    /** 平台 API Key 单 IP 每日消费上限（微元，默认 1 元 = 1000000；0 表示不限制） */
    private long platformIpDailyLimitMicros = 1_000_000L;
    /** 单次输出上限：结构化摘要与多文献比较输出较长，避免 JSON 被截断 */
    private int maxTokens = 16384;
    /**
     * 百炼思考模式开关。科研结构化任务要求直接输出 JSON，
     * 开启后推理 token 会占用 max_tokens，容易导致 content 为空、任务降级。
     */
    private boolean enableThinking = false;

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getChatModel() {
        return chatModel;
    }

    public void setChatModel(String chatModel) {
        this.chatModel = chatModel;
    }

    public String getEmbeddingModel() {
        return embeddingModel;
    }

    public void setEmbeddingModel(String embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    public int getEmbeddingDim() {
        return embeddingDim;
    }

    public void setEmbeddingDim(int embeddingDim) {
        this.embeddingDim = embeddingDim;
    }

    public int getTimeoutMs() {
        return timeoutMs;
    }

    public void setTimeoutMs(int timeoutMs) {
        this.timeoutMs = timeoutMs;
    }

    public long getInputPriceMicros() {
        return inputPriceMicros;
    }

    public void setInputPriceMicros(long inputPriceMicros) {
        this.inputPriceMicros = inputPriceMicros;
    }

    public long getOutputPriceMicros() {
        return outputPriceMicros;
    }

    public void setOutputPriceMicros(long outputPriceMicros) {
        this.outputPriceMicros = outputPriceMicros;
    }

    public int getMaxTokens() {
        return maxTokens;
    }

    public void setMaxTokens(int maxTokens) {
        this.maxTokens = maxTokens;
    }

    public boolean isEnableThinking() {
        return enableThinking;
    }

    public void setEnableThinking(boolean enableThinking) {
        this.enableThinking = enableThinking;
    }

    public long getEmbeddingInputPriceMicros() {
        return embeddingInputPriceMicros;
    }

    public void setEmbeddingInputPriceMicros(long embeddingInputPriceMicros) {
        this.embeddingInputPriceMicros = embeddingInputPriceMicros;
    }

    public String getPlatformAllowedEmails() {
        return platformAllowedEmails;
    }

    public void setPlatformAllowedEmails(String platformAllowedEmails) {
        this.platformAllowedEmails = platformAllowedEmails;
    }

    public long getPlatformIpDailyLimitMicros() {
        return platformIpDailyLimitMicros;
    }

    public void setPlatformIpDailyLimitMicros(long platformIpDailyLimitMicros) {
        this.platformIpDailyLimitMicros = platformIpDailyLimitMicros;
    }
}
