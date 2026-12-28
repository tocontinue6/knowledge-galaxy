package com.researchos.retrieval.embedding;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.model.EmbeddingClient;
import com.researchos.model.ModelClientFactory;
import com.researchos.model.ModelProfile;
import com.researchos.model.PlatformEmbeddingGuardClient;
import com.researchos.model.PlatformIpQuotaService;
import com.researchos.model.PlatformModelAccessService;
import com.researchos.model.mapper.ModelProfileMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 按用户解析向量来源：该用户标记了「用作向量来源」的档案时使用该档案；
 * 否则仅白名单演示账号可回退平台默认向量实现（并受按 IP 日额度限制），
 * 其他账号返回 null 由调用方降级为关键词检索/跳过向量生成，避免使用服务端平台 Embedding Key。
 */
@Component
public class EmbeddingClientResolver {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingClientResolver.class);

    private final ModelProfileMapper profileMapper;
    private final ModelClientFactory clientFactory;
    private final EmbeddingClient defaultClient;
    private final PlatformModelAccessService accessService;
    private final PlatformIpQuotaService quotaService;

    public EmbeddingClientResolver(ModelProfileMapper profileMapper, ModelClientFactory clientFactory,
                                   EmbeddingClient defaultClient, PlatformModelAccessService accessService,
                                   PlatformIpQuotaService quotaService) {
        this.profileMapper = profileMapper;
        this.clientFactory = clientFactory;
        this.defaultClient = defaultClient;
        this.accessService = accessService;
        this.quotaService = quotaService;
    }

    public EmbeddingClient resolve(Long userId) {
        if (userId == null) {
            return accessService.isAllowed(null) ? defaultClient : null;
        }
        try {
            ModelProfile row = profileMapper.selectOne(new LambdaQueryWrapper<ModelProfile>()
                    .eq(ModelProfile::getUserId, userId)
                    .eq(ModelProfile::getUseForEmbedding, 1)
                    .eq(ModelProfile::getStatus, "ACTIVE")
                    .eq(ModelProfile::getDeleted, 0L)
                    .last("LIMIT 1"));
            if (row != null) {
                return clientFactory.createEmbedding(row);
            }
        } catch (RuntimeException ex) {
            log.warn("向量档案解析失败，尝试平台默认向量：{}", ex.getMessage());
        }
        if (!accessService.isAllowed(userId)) {
            return null;
        }
        return new PlatformEmbeddingGuardClient(defaultClient, quotaService);
    }
}
