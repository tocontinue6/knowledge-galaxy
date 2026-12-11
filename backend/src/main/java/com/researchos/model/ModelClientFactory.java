package com.researchos.model;

import com.researchos.common.security.SecretCipher;
import com.researchos.observability.InstrumentedModelClient;
import com.researchos.observability.ModelCallLogService;
import org.springframework.stereotype.Component;

/**
 * 按模型档案构建调用客户端：
 * mock 或未配置密钥时返回离线实现，其余走 OpenAI 兼容端点。
 * 复用现有 BailianModelClient，不为 BYOK 另写一套 HTTP 逻辑；
 * 所有客户端统一包一层调用日志埋点。
 */
@Component
public class ModelClientFactory {

    private static final int DEFAULT_TIMEOUT_MS = 60_000;

    private final SecretCipher secretCipher;
    private final ModelCallLogService modelCallLogService;

    public ModelClientFactory(SecretCipher secretCipher, ModelCallLogService modelCallLogService) {
        this.secretCipher = secretCipher;
        this.modelCallLogService = modelCallLogService;
    }

    public ModelClient create(ModelProfile profile) {
        if (profile == null) {
            ModelProperties properties = new ModelProperties();
            properties.setProvider("mock");
            properties.setChatModel("mock");
            return new InstrumentedModelClient(new MockModelClient(), modelCallLogService,
                    properties, null);
        }
        if ("mock".equalsIgnoreCase(profile.getProvider())) {
            ModelProperties properties = new ModelProperties();
            properties.setProvider("mock");
            properties.setChatModel(profile.getModelName());
            return new InstrumentedModelClient(new MockModelClient(), modelCallLogService,
                    properties, profile.getId());
        }
        String apiKey = secretCipher.decrypt(profile.getApiKeyCipher());
        if (apiKey == null || apiKey.isBlank()) {
            ModelProperties properties = new ModelProperties();
            properties.setProvider("mock");
            properties.setChatModel(profile.getModelName());
            return new InstrumentedModelClient(new MockModelClient(), modelCallLogService,
                    properties, profile.getId());
        }
        ModelProperties properties = profileProperties(profile);
        properties.setApiKey(apiKey);
        return new InstrumentedModelClient(new BailianModelClient(properties), modelCallLogService,
                properties, profile.getId());
    }

    /**
     * 按档案构建向量客户端：档案声明了「用作向量来源」时优先使用，
     * 其余情况返回离线实现，避免未配置向量的供应商导致解析任务失败。
     */
    public EmbeddingClient createEmbedding(ModelProfile profile) {
        if (profile == null || "mock".equalsIgnoreCase(profile.getProvider())) {
            return new MockEmbeddingClient(new ModelProperties());
        }
        String apiKey = secretCipher.decrypt(profile.getApiKeyCipher());
        if (apiKey == null || apiKey.isBlank()) {
            return new MockEmbeddingClient(new ModelProperties());
        }
        ModelProperties properties = profileProperties(profile);
        properties.setApiKey(apiKey);
        properties.setEmbeddingModel(profile.getEmbeddingModelName());
        properties.setEmbeddingDim(profile.getEmbeddingDim() == null ? 1024 : profile.getEmbeddingDim());
        return new BailianEmbeddingClient(properties);
    }

    private ModelProperties profileProperties(ModelProfile profile) {
        ModelProperties properties = new ModelProperties();
        properties.setProvider(profile.getProvider());
        properties.setBaseUrl(profile.getBaseUrl());
        properties.setChatModel(profile.getModelName());
        properties.setTimeoutMs(DEFAULT_TIMEOUT_MS);
        // 档案保存了输出上限时覆盖平台默认值，避免长结构化输出被截断
        if (profile.getMaxTokens() != null && profile.getMaxTokens() > 0) {
            properties.setMaxTokens(profile.getMaxTokens());
        }
        return properties;
    }
}
