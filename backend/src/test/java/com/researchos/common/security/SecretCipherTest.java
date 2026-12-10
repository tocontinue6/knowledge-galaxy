package com.researchos.common.security;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * BYOK 密钥加解密单元测试：往返一致、掩码只露末四位、空主密钥启动失败、密文被篡改可感知。
 */
class SecretCipherTest {

    private static final String MASTER_KEY = Base64.getEncoder().encodeToString(new byte[32]);

    @Test
    void encryptAndDecryptShouldRoundTrip() {
        SecretCipher cipher = new SecretCipher(MASTER_KEY);
        byte[] encrypted = cipher.encrypt("sk-test-123456");
        assertThat(encrypted).isNotEmpty();
        assertThat(cipher.decrypt(encrypted)).isEqualTo("sk-test-123456");
    }

    @Test
    void encryptShouldProduceDifferentCipherForSameInput() {
        SecretCipher cipher = new SecretCipher(MASTER_KEY);
        byte[] first = cipher.encrypt("sk-test-123456");
        byte[] second = cipher.encrypt("sk-test-123456");
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void maskShouldOnlyExposeLastFour() {
        SecretCipher cipher = new SecretCipher(MASTER_KEY);
        assertThat(cipher.mask("sk-test-123456")).isEqualTo("****3456");
        assertThat(cipher.mask("abc")).isEqualTo("****");
        assertThat(cipher.mask(null)).isNull();
    }

    @Test
    void blankMasterKeyShouldFailFast() {
        assertThatThrownBy(() -> new SecretCipher(" "))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_SECRET_KEY");
    }

    @Test
    void tamperedCipherShouldFail() {
        SecretCipher cipher = new SecretCipher(MASTER_KEY);
        byte[] encrypted = cipher.encrypt("sk-test-123456");
        encrypted[encrypted.length - 1] = (byte) (encrypted[encrypted.length - 1] ^ 0xFF);
        assertThatThrownBy(() -> cipher.decrypt(encrypted))
                .isInstanceOf(IllegalStateException.class);
    }
}
