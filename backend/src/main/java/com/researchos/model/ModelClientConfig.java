package com.researchos.model;

import com.researchos.observability.InstrumentedModelClient;
import com.researchos.observability.ModelCallLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 模型装配策略：
 * 1) provider 非 mock 且 Key 非空 -> 真实调用（bailian / deepseek 等 OpenAI 兼容端点）；
 * 2) 其余情况（含 provider 非 mock 但 Key 为空）-> 回退 Mock 并告警。
 * 这样半填的 .env.local 不会导致应用启动失败，符合"无 Key 时用 mock"的约定。
 */
@Configuration
public class ModelClientConfig {

    private static final Logger log = LoggerFactory.getLogger(ModelClientConfig.class);

    @Bean
    public ModelClient modelClient(ModelProperties properties, ModelCallLogService modelCallLogService,
                                   PlatformModelAccessService accessService,
                                   PlatformIpQuotaService quotaService) {
        String provider = properties.getProvider() == null ? "mock" : properties.getProvider().trim();
        boolean real = !"mock".equalsIgnoreCase(provider);
        boolean hasKey = properties.getApiKey() != null && !properties.getApiKey().isBlank();
        ModelClient delegate;
        if (real && hasKey) {
            log.info("模型接入：{}，chatModel={}", provider, properties.getChatModel());
            delegate = new BailianModelClient(properties);
        } else {
            if (real) {
                log.warn("MODEL_PROVIDER={} 但 MODEL_API_KEY 为空，已回退到离线 Mock 模型", provider);
            } else {
                log.info("模型接入：mock（离线模式）");
            }
            delegate = new MockModelClient();
        }
        // 统一包装调用日志：平台模型 modelProfileId 为空；外层再包访问控制与按 IP 日额度守卫
        ModelClient instrumented = new InstrumentedModelClient(delegate, modelCallLogService, properties, null);
        return new PlatformModelGuardClient(instrumented, accessService, quotaService, properties);
    }

    /**
     * 向量模型：仅百炼提供 OpenAI 兼容的 Embedding 接口；
     * DeepSeek 等只提供对话的供应商继续使用离线向量，避免解析任务在向量环节失败。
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
        log.info("向量接入：离线实现（当前供应商不提供 Embedding 接口）");
        return new MockEmbeddingClient(properties);
    }
}
