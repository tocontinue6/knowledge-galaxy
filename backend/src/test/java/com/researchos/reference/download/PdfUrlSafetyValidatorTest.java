package com.researchos.reference.download;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfUrlSafetyValidatorTest {

    private final PdfUrlSafetyValidator validator = new PdfUrlSafetyValidator();

    @Test
    void blocksNonHttpSchemesAndInternalHosts() {
        assertThatThrownBy(() -> validator.validate(null))
                .isInstanceOf(UnsafeDownloadUrlException.class);
        assertThatThrownBy(() -> validator.validate("ftp://example.com/paper.pdf"))
                .isInstanceOf(UnsafeDownloadUrlException.class)
                .hasMessageContaining("http/https");
        assertThatThrownBy(() -> validator.validate("file:///etc/passwd"))
                .isInstanceOf(UnsafeDownloadUrlException.class);
        assertThatThrownBy(() -> validator.validate("http://localhost/paper.pdf"))
                .isInstanceOf(UnsafeDownloadUrlException.class);
        assertThatThrownBy(() -> validator.validate("http://127.0.0.1/paper.pdf"))
                .isInstanceOf(UnsafeDownloadUrlException.class)
                .hasMessageContaining("内网");
        assertThatThrownBy(() -> validator.validate("http://169.254.169.254/latest/meta-data/"))
                .isInstanceOf(UnsafeDownloadUrlException.class);
        assertThatThrownBy(() -> validator.validate("http://[::1]/paper.pdf"))
                .isInstanceOf(UnsafeDownloadUrlException.class);
        assertThatThrownBy(() -> validator.validate("http://10.0.0.8/paper.pdf"))
                .isInstanceOf(UnsafeDownloadUrlException.class);
    }

    @Test
    void distinguishesPublicAndPrivateAddresses() throws Exception {
        assertThat(validator.isPublicAddress(InetAddress.getByName("8.8.8.8"))).isTrue();
        assertThat(validator.isPublicAddress(InetAddress.getByName("1.1.1.1"))).isTrue();
        assertThat(validator.isPublicAddress(InetAddress.getByName("127.0.0.1"))).isFalse();
        assertThat(validator.isPublicAddress(InetAddress.getByName("10.1.2.3"))).isFalse();
        assertThat(validator.isPublicAddress(InetAddress.getByName("172.16.0.1"))).isFalse();
        assertThat(validator.isPublicAddress(InetAddress.getByName("172.31.255.1"))).isFalse();
        assertThat(validator.isPublicAddress(InetAddress.getByName("192.168.1.1"))).isFalse();
        assertThat(validator.isPublicAddress(InetAddress.getByName("169.254.169.254"))).isFalse();
        assertThat(validator.isPublicAddress(InetAddress.getByName("100.64.0.1"))).isFalse();
        assertThat(validator.isPublicAddress(InetAddress.getByName("0.0.0.0"))).isFalse();
        assertThat(validator.isPublicAddress(InetAddress.getByName("::1"))).isFalse();
        assertThat(validator.isPublicAddress(InetAddress.getByName("fc00::1"))).isFalse();
        assertThat(validator.isPublicAddress(InetAddress.getByName("fe80::1"))).isFalse();
        assertThat(validator.isPublicAddress(InetAddress.getByName("2606:4700:4700::1111"))).isTrue();
    }
}
