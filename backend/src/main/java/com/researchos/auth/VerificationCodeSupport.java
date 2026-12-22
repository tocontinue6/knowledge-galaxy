package com.researchos.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * 邮箱验证码通用工具：邮箱规范化、6 位数字生成与 SHA-256(email:code) 散列。
 * 找回密码与邮箱验证码登录共用，避免散列口径不一致。
 */
final class VerificationCodeSupport {

    private static final SecureRandom RANDOM = new SecureRandom();

    private VerificationCodeSupport() {
    }

    static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase();
    }

    static String generateCode() {
        return String.format("%06d", RANDOM.nextInt(1_000_000));
    }

    static String hash(String email, String code) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((email + ":" + code).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (Exception ex) {
            throw new IllegalStateException("验证码散列失败", ex);
        }
    }
}
