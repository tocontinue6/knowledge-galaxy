package com.researchos.common.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 用户自带密钥（BYOK）的对称加密工具。
 * 使用 AES-256-GCM，密文结构为 IV(12) + 密文 + 认证标签；主密钥来自环境变量 APP_SECRET_KEY。
 * 生产环境应配置 32 字节 Base64；非 32 字节时回退为 SHA-256 派生并告警，保证本地演示可用。
 */
@Component
public class SecretCipher {

    private static final Logger log = LoggerFactory.getLogger(SecretCipher.class);
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    public SecretCipher(@Value("${app.security.secret-key:}") String configured) {
        if (configured == null || configured.isBlank()) {
            throw new IllegalStateException(
                    "缺少 APP_SECRET_KEY：请在 .env.local 或环境变量中配置 32 字节 Base64 主密钥");
        }
        byte[] material = decode(configured.trim());
        if (material.length != 32) {
            log.warn("APP_SECRET_KEY 不是 32 字节 Base64，已改用 SHA-256 派生密钥；生产环境请配置 32 字节 Base64");
            material = sha256(configured.trim());
        }
        this.key = new SecretKeySpec(material, "AES");
    }

    public byte[] encrypt(String plain) {
        if (plain == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
        } catch (Exception ex) {
            throw new IllegalStateException("密钥加密失败", ex);
        }
    }

    public String decrypt(byte[] payload) {
        if (payload == null || payload.length <= IV_LENGTH) {
            return null;
        }
        try {
            ByteBuffer buffer = ByteBuffer.wrap(payload);
            byte[] iv = new byte[IV_LENGTH];
            buffer.get(iv);
            byte[] encrypted = new byte[buffer.remaining()];
            buffer.get(encrypted);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("密钥解密失败，请重新保存该模型档案的 API Key", ex);
        }
    }

    /** 生成只用于展示的末四位掩码，不暴露完整密钥。 */
    public String mask(String plain) {
        if (plain == null || plain.isBlank()) {
            return null;
        }
        String trimmed = plain.trim();
        if (trimmed.length() <= 4) {
            return "****";
        }
        return "****" + trimmed.substring(trimmed.length() - 4);
    }

    private byte[] decode(String value) {
        try {
            return Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException ex) {
            return new byte[0];
        }
    }

    private byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new IllegalStateException("无法派生加密密钥", ex);
        }
    }
}
