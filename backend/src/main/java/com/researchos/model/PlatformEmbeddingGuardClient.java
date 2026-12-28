package com.researchos.model;

import java.util.List;

/**
 * 平台向量模型守卫：仅允许白名单账号使用平台 Embedding Key，并按客户端 IP 累计每日额度。
 * 非白名单账号由解析层直接返回 null，不创建本对象。
 */
public class PlatformEmbeddingGuardClient implements EmbeddingClient {

    private final EmbeddingClient delegate;
    private final PlatformIpQuotaService quotaService;

    public PlatformEmbeddingGuardClient(EmbeddingClient delegate, PlatformIpQuotaService quotaService) {
        this.delegate = delegate;
        this.quotaService = quotaService;
    }

    @Override
    public float[] embed(String text) {
        quotaService.requireWithinQuota("EMBEDDING");
        float[] vector = delegate.embed(text);
        quotaService.recordEmbeddingCost(delegate.modelName(), text == null ? 0 : text.length());
        return vector;
    }

    @Override
    public List<float[]> embedBatch(List<String> texts) {
        quotaService.requireWithinQuota("EMBEDDING");
        List<float[]> vectors = delegate.embedBatch(texts);
        int chars = 0;
        if (texts != null) {
            for (String text : texts) {
                if (text != null) {
                    chars += text.length();
                }
            }
        }
        quotaService.recordEmbeddingCost(delegate.modelName(), chars);
        return vectors;
    }

    @Override
    public int dimension() {
        return delegate.dimension();
    }

    @Override
    public String modelName() {
        return delegate.modelName();
    }
}
