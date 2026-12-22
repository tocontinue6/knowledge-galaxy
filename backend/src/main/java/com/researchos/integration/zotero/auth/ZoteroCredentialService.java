package com.researchos.integration.zotero.auth;

import com.researchos.common.security.SecretCipher;
import com.researchos.common.util.JsonUtils;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Zotero 凭证加解密：复用 AES-256-GCM 的 SecretCipher，
 * OAuth 访问令牌（token + tokenSecret）或手动 API Key 以 JSON 密文保存，接口永不回显明文。
 */
@Component
public class ZoteroCredentialService {

    private final SecretCipher secretCipher;

    public ZoteroCredentialService(SecretCipher secretCipher) {
        this.secretCipher = secretCipher;
    }

    public byte[] encryptOAuth(String token, String tokenSecret) {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("token", token);
        payload.put("secret", tokenSecret);
        return secretCipher.encrypt(JsonUtils.toJson(payload));
    }

    public byte[] encryptApiKey(String apiKey) {
        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("apiKey", apiKey);
        return secretCipher.encrypt(JsonUtils.toJson(payload));
    }

    /** 解密为键值对：OAUTH1 含 token/secret，API_KEY 含 apiKey；密文缺失返回空 Map */
    public Map<String, String> decrypt(byte[] encrypted) {
        if (encrypted == null || encrypted.length == 0) {
            return Map.of();
        }
        String plain = secretCipher.decrypt(encrypted);
        Object parsed = JsonUtils.fromJson(plain, Object.class);
        if (!(parsed instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, String> result = new LinkedHashMap<>();
        map.forEach((key, value) -> {
            if (key != null && value != null) {
                result.put(String.valueOf(key), String.valueOf(value));
            }
        });
        return result;
    }
}
