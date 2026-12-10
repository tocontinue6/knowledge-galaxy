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
}
