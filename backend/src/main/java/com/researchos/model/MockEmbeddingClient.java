package com.researchos.model;

import java.util.Random;

/**
 * 离线向量实现：生成稳定可复现的伪向量（按文本哈希播种），仅用于打通链路与测试。
 * 由 ModelClientConfig 统一装配，不在此处加条件注解。
 */
public class MockEmbeddingClient implements EmbeddingClient {

    private final ModelProperties properties;

    public MockEmbeddingClient(ModelProperties properties) {
        this.properties = properties;
    }

    @Override
    public float[] embed(String text) {
        int dim = properties.getEmbeddingDim();
        float[] vector = new float[dim];
        Random random = new Random(text == null ? 0 : text.hashCode());
        double norm = 0.0;
        for (int i = 0; i < dim; i++) {
            vector[i] = (float) (random.nextGaussian());
            norm += vector[i] * vector[i];
        }
        double sqrt = Math.sqrt(norm);
        if (sqrt > 0) {
            for (int i = 0; i < dim; i++) {
                vector[i] = (float) (vector[i] / sqrt);
            }
        }
        return vector;
    }

    @Override
    public int dimension() {
        return properties.getEmbeddingDim();
    }
}
