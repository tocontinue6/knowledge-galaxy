package com.researchos.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 向量化抽象。失败时应由调用方降级为纯关键词检索，而不是让整条链路报错。
 */
public interface EmbeddingClient {

    float[] embed(String text);

    int dimension();

    /**
     * 批量向量化。默认逐条调用，真实实现可覆盖为单次批量请求。
     */
    default List<float[]> embedBatch(List<String> texts) {
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (String text : texts) {
            vectors.add(embed(text));
        }
        return vectors;
    }

    /**
     * 落库用的模型标识，便于识别向量来源与触发重建。
     */
    default String modelName() {
        return "mock";
    }
}
