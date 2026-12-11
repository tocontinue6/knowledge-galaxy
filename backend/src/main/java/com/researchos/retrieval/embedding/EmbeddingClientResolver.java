package com.researchos.retrieval.embedding;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.model.EmbeddingClient;
import com.researchos.model.ModelClientFactory;
import com.researchos.model.ModelProfile;
import com.researchos.model.mapper.ModelProfileMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 按用户解析向量来源：该用户标记了「用作向量来源」的档案时使用该档案，
 * 否则回退平台默认向量实现。查询与建库必须使用同一来源，否则相似度不可比。
 */
@Component
public class EmbeddingClientResolver {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingClientResolver.class);

    private final ModelProfileMapper profileMapper;
    private final ModelClientFactory clientFactory;
    private final EmbeddingClient defaultClient;

    public EmbeddingClientResolver(ModelProfileMapper profileMapper, ModelClientFactory clientFactory,
                                   EmbeddingClient defaultClient) {
        this.profileMapper = profileMapper;
        this.clientFactory = clientFactory;
        this.defaultClient = defaultClient;
    }

    public EmbeddingClient resolve(Long userId) {
        if (userId == null) {
            return defaultClient;
        }
        try {
            ModelProfile row = profileMapper.selectOne(new LambdaQueryWrapper<ModelProfile>()
                    .eq(ModelProfile::getUserId, userId)
                    .eq(ModelProfile::getUseForEmbedding, 1)
                    .eq(ModelProfile::getStatus, "ACTIVE")
                    .eq(ModelProfile::getDeleted, 0L)
                    .last("LIMIT 1"));
            if (row == null) {
                return defaultClient;
            }
            return clientFactory.createEmbedding(row);
        } catch (RuntimeException ex) {
            log.warn("向量档案解析失败，回退平台默认向量：{}", ex.getMessage());
            return defaultClient;
        }
    }
}
