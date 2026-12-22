package com.researchos.reference.download;

import org.springframework.stereotype.Component;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.Set;

/**
 * 防 SSRF 校验：只允许 http/https 公网地址，禁止回环、内网、链路本地、云元数据与保留地址。
 * 每次请求与每一次重定向目标都必须调用本校验。
 */
@Component
public class PdfUrlSafetyValidator {

    private static final Set<String> BLOCKED_HOSTS = Set.of(
            "localhost",
            "metadata",
            "metadata.google.internal",
            "instance-data",
            "169.254.169.254"
    );

    public void validate(String url) {
        if (url == null || url.isBlank()) {
            throw new UnsafeDownloadUrlException("下载地址为空");
        }
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException ex) {
            throw new UnsafeDownloadUrlException("下载地址格式不合法");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new UnsafeDownloadUrlException("仅允许 http/https 下载地址");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new UnsafeDownloadUrlException("下载地址缺少有效主机名");
        }
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        while (normalizedHost.endsWith(".")) {
            normalizedHost = normalizedHost.substring(0, normalizedHost.length() - 1);
        }
        if (normalizedHost.isEmpty() || BLOCKED_HOSTS.contains(normalizedHost)
                || normalizedHost.endsWith(".localhost")
                || normalizedHost.endsWith(".internal")) {
            throw new UnsafeDownloadUrlException("下载地址指向本机或内部主机，已拒绝");
        }

        InetAddress[] addresses;
        try {
            addresses = InetAddress.getAllByName(host);
        } catch (UnknownHostException ex) {
            throw new UnsafeDownloadUrlException("下载地址主机无法解析");
        }
        if (addresses.length == 0) {
            throw new UnsafeDownloadUrlException("下载地址主机无法解析");
        }
        for (InetAddress address : addresses) {
            if (!isPublicAddress(address)) {
                throw new UnsafeDownloadUrlException("下载地址指向内网、回环或保留地址，已拒绝");
            }
        }
    }

    boolean isPublicAddress(InetAddress address) {
        if (address == null) {
            return false;
        }
        if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = address.getAddress();
        if (address instanceof Inet4Address) {
            int first = bytes[0] & 0xFF;
            int second = bytes[1] & 0xFF;
            int third = bytes[2] & 0xFF;
            if (first == 0 || first == 10 || first == 127) {
                return false;
            }
            if (first == 169 && second == 254) {
                return false;
            }
            if (first == 172 && second >= 16 && second <= 31) {
                return false;
            }
            if (first == 192 && second == 168) {
                return false;
            }
            // 运营商级 NAT 100.64.0.0/10
            if (first == 100 && second >= 64 && second <= 127) {
                return false;
            }
            // 192.0.0.0/24、198.18.0.0/15 等保留/测试网段
            if (first == 192 && second == 0 && third == 0) {
                return false;
            }
            if (first == 198 && (second == 18 || second == 19)) {
                return false;
            }
            return first < 224;
        }
        if (address instanceof Inet6Address) {
            int first = bytes[0] & 0xFF;
            int second = bytes[1] & 0xFF;
            // fc00::/7 唯一本地地址
            if ((first & 0xFE) == 0xFC) {
                return false;
            }
            // fe80::/10 链路本地地址
            if (first == 0xFE && (second & 0xC0) == 0x80) {
                return false;
            }
            // ::ffff:a.b.c.d IPv4 映射地址：按 IPv4 规则再次检查
            boolean mapped = true;
            for (int i = 0; i < 10; i++) {
                if (bytes[i] != 0) {
                    mapped = false;
                    break;
                }
            }
            if (mapped && (bytes[10] & 0xFF) == 0xFF && (bytes[11] & 0xFF) == 0xFF) {
                int first4 = bytes[12] & 0xFF;
                int second4 = bytes[13] & 0xFF;
                int third4 = bytes[14] & 0xFF;
                if (first4 == 0 || first4 == 10 || first4 == 127) {
                    return false;
                }
                if (first4 == 169 && second4 == 254) {
                    return false;
                }
                if (first4 == 172 && second4 >= 16 && second4 <= 31) {
                    return false;
                }
                if (first4 == 192 && second4 == 168) {
                    return false;
                }
                if (first4 == 100 && second4 >= 64 && second4 <= 127) {
                    return false;
                }
                if (first4 == 192 && second4 == 0 && third4 == 0) {
                    return false;
                }
                return first4 < 224;
            }
            return true;
        }
        return false;
    }
}
