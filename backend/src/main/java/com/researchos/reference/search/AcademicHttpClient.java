package com.researchos.reference.search;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 学术检索共享 HTTP 组件：
 * - 按数据源限流（最小请求间隔）；
 * - 有限重试（网络错误、超时、429、5xx；404 视为无结果不重试，其余 4xx 直接失败）；
 * - 内存 TTL 缓存（成功 JSON 响应，按 provider + URL 缓存）；
 * - 连接/请求超时与可选 HTTP 代理。
 * 单个数据源异常抛出 ProviderException，由检索编排层捕获并降级，不中断整体流程。
 */
@Component
public class AcademicHttpClient {

    private static final Logger log = LoggerFactory.getLogger(AcademicHttpClient.class);
    private static final long MAX_RETRY_WAIT_MS = 5000;

    private final AcademicSearchProperties properties;
    private final HttpClient httpClient;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final ConcurrentHashMap<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, RateLimiter> limiters = new ConcurrentHashMap<>();

    public AcademicHttpClient(AcademicSearchProperties properties) {
        this.properties = properties;
        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(properties.getConnectTimeoutMs(), 1000)));
        String proxy = properties.getProxy() == null ? "" : properties.getProxy().trim();
        if (!proxy.isEmpty()) {
            try {
                URI proxyUri = proxy.contains("://") ? URI.create(proxy) : URI.create("http://" + proxy);
                int port = proxyUri.getPort() > 0 ? proxyUri.getPort() : 80;
                if (proxyUri.getHost() != null && !proxyUri.getHost().isBlank()) {
                    builder.proxy(ProxySelector.of(new InetSocketAddress(proxyUri.getHost(), port)));
                    log.info("学术检索启用 HTTP 代理 host={} port={}", proxyUri.getHost(), port);
                }
            } catch (RuntimeException ex) {
                log.warn("学术检索代理配置无效，已回退直连：{}", ex.getMessage());
            }
        }
        this.httpClient = builder.build();
    }

    /**
     * GET JSON；404 返回 Optional.empty()；成功响应写入缓存。
     *
     * @param provider 数据源标识（用于限流与缓存键）
     * @param url      完整请求地址
     * @param headers  额外请求头（如 x-api-key）
     */
    public Optional<JsonNode> getJson(String provider, String url, Map<String, String> headers) {
        String cacheKey = provider + "|" + url;
        CacheEntry cached = cache.get(cacheKey);
        if (cached != null && cached.expiresAt > System.currentTimeMillis()) {
            return Optional.of(cached.body);
        }
        if (cached != null) {
            cache.remove(cacheKey);
        }

        RateLimiter limiter = limiters.computeIfAbsent(provider, key -> new RateLimiter(minIntervalFor(provider)));
        int maxAttempts = Math.max(1, Math.min(properties.getMaxAttempts(), 3));
        ProviderException lastFailure = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            limiter.acquire();
            try {
                HttpRequest.Builder requestBuilder = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofMillis(Math.max(properties.getRequestTimeoutMs(), 1000)))
                        .header("Accept", "application/json")
                        .header("User-Agent", userAgent())
                        .GET();
                if (headers != null) {
                    headers.forEach((name, value) -> {
                        if (value != null && !value.isBlank()) {
                            requestBuilder.header(name, value);
                        }
                    });
                }
                HttpResponse<String> response = httpClient.send(requestBuilder.build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                if (status == 200) {
                    JsonNode node;
                    try {
                        node = jsonMapper.readTree(response.body());
                    } catch (RuntimeException ex) {
                        throw new ProviderException(provider + " 返回内容不是有效 JSON");
                    }
                    if (node == null || node.isNull()) {
                        return Optional.empty();
                    }
                    putCache(cacheKey, node);
                    return Optional.of(node);
                }
                if (status == 404) {
                    return Optional.empty();
                }
                boolean retryable = status == 429 || status == 408 || status >= 500;
                ProviderException failure = new ProviderException(
                        provider + " 返回 HTTP " + status);
                if (!retryable) {
                    throw failure;
                }
                lastFailure = failure;
                if (attempt < maxAttempts) {
                    long waitMs = retryWaitMs(provider, status, response, attempt);
                    log.warn("{} 返回 HTTP {}，{}ms 后第 {} 次重试", provider, status, waitMs, attempt + 1);
                    sleep(waitMs);
                }
            } catch (IOException ex) {
                lastFailure = new ProviderException(provider + " 网络或超时错误：" + ex.getClass().getSimpleName());
                if (attempt < maxAttempts) {
                    long waitMs = Math.min(500L * attempt, MAX_RETRY_WAIT_MS);
                    log.warn("{} 请求异常（{}），{}ms 后重试", provider, ex.getClass().getSimpleName(), waitMs);
                    sleep(waitMs);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new ProviderException(provider + " 请求被中断");
            }
        }
        throw lastFailure == null ? new ProviderException(provider + " 请求失败") : lastFailure;
    }

    private long retryWaitMs(String provider, int status, HttpResponse<String> response, int attempt) {
        if (status == 429) {
            String retryAfter = response.headers().firstValue("Retry-After").orElse(null);
            if (retryAfter != null) {
                try {
                    long seconds = Long.parseLong(retryAfter.trim());
                    return Math.min(Math.max(seconds * 1000L, 500L), MAX_RETRY_WAIT_MS);
                } catch (NumberFormatException ignored) {
                    // 非数字 Retry-After（日期格式）按默认退避
                }
            }
        }
        return Math.min(600L * attempt, MAX_RETRY_WAIT_MS);
    }

    private void putCache(String key, JsonNode node) {
        int maxSize = Math.max(properties.getCacheMaxSize(), 100);
        long now = System.currentTimeMillis();
        if (cache.size() >= maxSize) {
            cache.entrySet().removeIf(entry -> entry.getValue().expiresAt <= now);
            if (cache.size() >= maxSize) {
                cache.clear();
            }
        }
        long ttlMs = Math.max(properties.getCacheTtlMinutes(), 1) * 60_000L;
        cache.put(key, new CacheEntry(node, now + ttlMs));
    }

    private long minIntervalFor(String provider) {
        return switch (provider == null ? "" : provider) {
            case CrossrefClient.PROVIDER -> properties.getCrossrefMinIntervalMs();
            case OpenAlexClient.PROVIDER -> properties.getOpenalexMinIntervalMs();
            case SemanticScholarClient.PROVIDER -> properties.getSemanticScholarMinIntervalMs();
            case UnpaywallClient.PROVIDER -> properties.getUnpaywallMinIntervalMs();
            default -> 200L;
        };
    }

    private String userAgent() {
        String email = properties.getContactEmail();
        return "ResearchOs/1.0" + (email == null || email.isBlank() ? "" : " (mailto:" + email.trim() + ")");
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ProviderException("请求重试被中断");
        }
    }

    private record CacheEntry(JsonNode body, long expiresAt) {
    }

    private static final class RateLimiter {
        private final long intervalMs;
        private long nextAllowedAt = 0L;

        private RateLimiter(long intervalMs) {
            this.intervalMs = Math.max(0L, intervalMs);
        }

        private synchronized void acquire() {
            long now = System.currentTimeMillis();
            if (now < nextAllowedAt) {
                try {
                    Thread.sleep(nextAllowedAt - now);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new ProviderException("请求限流等待被中断");
                }
            }
            nextAllowedAt = Math.max(System.currentTimeMillis(), nextAllowedAt) + intervalMs;
        }
    }

    /** 数据源调用失败（不含敏感凭据与完整响应体）。 */
    public static class ProviderException extends RuntimeException {
        public ProviderException(String message) {
            super(message);
        }
    }
}
