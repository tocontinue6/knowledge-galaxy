package com.researchos.model;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 模型装配策略：
 * 1) provider=bailian 且 Key 非空 -> 真实调用；
 * 2) 其余情况（含 provider=bailian 但 Key 为空）-> 回退 Mock 并告警。
 * 这样半填的 .env.local 不会导致应用启动失败，符合"无 Key 时用 mock"的约定。
 */
@Configuration
public class ModelClientConfig {

    private static final Logger log = LoggerFactory.getLogger(ModelClientConfig.class);

    @Bean
    public ModelClient modelClient(ModelProperties properties) {
        boolean bailian = "bailian".equalsIgnoreCase(properties.getProvider());
        boolean hasKey = properties.getApiKey() != null && !properties.getApiKey().isBlank();
        if (bailian && hasKey) {
            log.info("模型接入：bailian，chatModel={}", properties.getChatModel());
            return new BailianModelClient(properties);
        }
        if (bailian) {
            log.warn("MODEL_PROVIDER=bailian 但 MODEL_API_KEY 为空，已回退到离线 Mock 模型");
        } else {
            log.info("模型接入：mock（离线模式）");
        }
        return new MockModelClient();
    }

    /**
     * 向量模型：与对话模型同一套降级策略，Key 缺失时回退离线实现，保证检索链路可用。
     */
    @Bean
    public EmbeddingClient embeddingClient(ModelProperties properties) {
        boolean bailian = "bailian".equalsIgnoreCase(properties.getProvider());
        boolean hasKey = properties.getApiKey() != null && !properties.getApiKey().isBlank();
        if (bailian && hasKey) {
            log.info("向量接入：bailian，embeddingModel={} dim={}", properties.getEmbeddingModel(),
                    properties.getEmbeddingDim());
            return new BailianEmbeddingClient(properties);
        }
        return new MockEmbeddingClient(properties);
    }
}
