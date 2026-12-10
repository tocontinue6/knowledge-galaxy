package com.researchos.model;

import com.researchos.common.security.SecretCipher;
import org.springframework.stereotype.Component;

/**
 * 按模型档案构建调用客户端：
 * mock 或未配置密钥时返回离线实现，其余走 OpenAI 兼容端点。
 * 复用现有 BailianModelClient，不为 BYOK 另写一套 HTTP 逻辑。
 */
@Component
public class ModelClientFactory {

    private static final int DEFAULT_TIMEOUT_MS = 60_000;

    private final SecretCipher secretCipher;

    public ModelClientFactory(SecretCipher secretCipher) {
        this.secretCipher = secretCipher;
    }

    public ModelClient create(ModelProfile profile) {
        if (profile == null || "mock".equalsIgnoreCase(profile.getProvider())) {
            return new MockModelClient();
        }
        String apiKey = secretCipher.decrypt(profile.getApiKeyCipher());
        if (apiKey == null || apiKey.isBlank()) {
            return new MockModelClient();
        }
        ModelProperties properties = new ModelProperties();
        properties.setProvider(profile.getProvider());
        properties.setBaseUrl(profile.getBaseUrl());
        properties.setApiKey(apiKey);
        properties.setChatModel(profile.getModelName());
        properties.setTimeoutMs(DEFAULT_TIMEOUT_MS);
        return new BailianModelClient(properties);
    }
}
