package com.researchos.retrieval.vector;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 向量检索配置。provider=local 使用数据库内向量扫描；provider=qdrant 使用外部向量库，
 * Qdrant 不可用时自动回退到本地实现，保证检索可用性。
 */
@Component
@ConfigurationProperties(prefix = "app.vector")
public class VectorProperties {

    private String provider = "local";
    private String qdrantUrl = "http://127.0.0.1:6333";
    private String collection = "paper_chunks";
    private int dimension = 1024;
    private int timeoutMs = 3000;
    private int maxScanChunks = 50000;

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getQdrantUrl() {
        return qdrantUrl;
    }

    public void setQdrantUrl(String qdrantUrl) {
        this.qdrantUrl = qdrantUrl;
    }

    public String getCollection() {
        return collection;
    }

    public void setCollection(String collection) {
        this.collection = collection;
    }

    public int getDimension() {
        return dimension;
    }

    public void setDimension(int dimension) {
        this.dimension = dimension;
    }

    public int getTimeoutMs() {
        return timeoutMs;
    }

    public void setTimeoutMs(int timeoutMs) {
        this.timeoutMs = timeoutMs;
    }

    public int getMaxScanChunks() {
        return maxScanChunks;
    }

    public void setMaxScanChunks(int maxScanChunks) {
        this.maxScanChunks = maxScanChunks;
    }
}
