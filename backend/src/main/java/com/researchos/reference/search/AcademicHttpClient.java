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
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 学术检索共享 HTTP 组件：
 * - 按数据源统一频率控制（最小请求间隔 + 429 期间的数据源级冷却）；
 * - 有限重试（网络错误、超时、408、429、5xx；404 视为无结果不重试，其余 4xx 直接失败）；
 * - 429 优先遵循 Retry-After，否则使用可配置指数退避与随机抖动；
 * - 内存 TTL 缓存（成功 JSON 响应，按 provider + URL 缓存）；
 * - 连接/请求超时与可选 HTTP 代理。
 * 单个数据源异常抛出带分类的 ProviderException，由检索编排层捕获并降级，不中断整体流程。
 */
@Component
public class AcademicHttpClient {

    private static final Logger log = LoggerFactory.getLogger(AcademicHttpClient.class);
    private static final int MAX_CONFIGURED_ATTEMPTS = 10;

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
        int maxAttempts = Math.min(Math.max(properties.getMaxAttempts(), 1), MAX_CONFIGURED_ATTEMPTS);
        long maxSingleWaitMs = Math.max(properties.getRetryMaxWaitMs(), 0L);
        long maxTotalWaitMs = Math.max(properties.getRetryMaxTotalWaitMs(), 0L);
        long totalWaitedMs = 0L;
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
                        throw new ProviderException(provider, FailureType.INVALID_RESPONSE, status,
                                provider + " 返回内容不是有效 JSON");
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
                ProviderException failure = new ProviderException(provider, failureTypeForStatus(status), status,
                        status == 429 ? provider + " 限流：返回 HTTP 429" : provider + " 返回 HTTP " + status);
                if (!retryable) {
                    throw failure;
                }
                lastFailure = failure;
                if (attempt >= maxAttempts) {
                    throw failure;
                }
                Long retryAfterMs = status == 429 ? retryAfterMs(response) : null;
                long waitMs;
                if (retryAfterMs != null) {
                    if (retryAfterMs > maxSingleWaitMs) {
                        throw new ProviderException(provider, failure.getFailureType(), status,
                                failure.getMessage() + "，Retry-After 需等待 " + retryAfterMs
                                        + "ms，超过单次最大等待时间 " + maxSingleWaitMs + "ms");
                    }
                    // 429 不立即连续发送请求：即使 Retry-After 为 0 或很小，也至少等待基础退避时间
                    long min429WaitMs = Math.min(Math.max(properties.getRetryBaseWaitMs(), 1L), maxSingleWaitMs);
                    waitMs = Math.max(retryAfterMs, min429WaitMs);
                } else {
                    waitMs = withJitter(exponentialWaitMs(attempt));
                }
                if (totalWaitedMs + waitMs > maxTotalWaitMs) {
                    throw new ProviderException(provider, failure.getFailureType(), status,
                            failure.getMessage() + "，重试等待超过累计等待上限 " + maxTotalWaitMs + "ms");
                }
                if (status == 429) {
                    // 数据源级冷却：同一数据源的其他并发请求也需要等待，避免同时重试继续触发 429
                    limiter.cooldown(waitMs);
                } else {
                    sleep(waitMs);
                }
                totalWaitedMs += waitMs;
                log.warn("{} 返回 HTTP {}，{}ms 后第 {} 次重试", provider, status, waitMs, attempt + 1);
            } catch (IOException ex) {
                ProviderException failure = new ProviderException(provider, FailureType.NETWORK_ERROR, 0,
                        provider + " 网络或超时错误：" + ex.getClass().getSimpleName(), ex);
                lastFailure = failure;
                if (attempt >= maxAttempts) {
                    throw failure;
                }
                long waitMs = withJitter(exponentialWaitMs(attempt));
                if (totalWaitedMs + waitMs > maxTotalWaitMs) {
                    throw new ProviderException(provider, FailureType.NETWORK_ERROR, 0,
                            failure.getMessage() + "，重试等待超过累计等待上限 " + maxTotalWaitMs + "ms", ex);
                }
                log.warn("{} 请求异常（{}），{}ms 后第 {} 次重试", provider, ex.getClass().getSimpleName(),
                        waitMs, attempt + 1);
                sleep(waitMs);
                totalWaitedMs += waitMs;
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new ProviderException(provider, FailureType.INTERRUPTED, 0, provider + " 请求被中断", ex);
            }
        }
        throw lastFailure == null
                ? new ProviderException(provider, FailureType.UNKNOWN, 0, provider + " 请求失败")
                : lastFailure;
    }

    private FailureType failureTypeForStatus(int status) {
        if (status == 429) {
            return FailureType.RATE_LIMIT;
        }
        if (status == 408) {
            return FailureType.NETWORK_ERROR;
        }
        if (status >= 500) {
            return FailureType.SERVER_ERROR;
        }
        return FailureType.CLIENT_ERROR;
    }

    /** 解析 Retry-After（秒数或 HTTP 日期）；无法解析时返回 null，改用指数退避。 */
    private Long retryAfterMs(HttpResponse<String> response) {
        String raw = response.headers().firstValue("Retry-After").orElse(null);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        try {
            long seconds = Long.parseLong(value);
            if (seconds <= 0) {
                return 0L;
            }
            try {
                return Math.multiplyExact(seconds, 1000L);
            } catch (ArithmeticException ex) {
                return Long.MAX_VALUE;
            }
        } catch (NumberFormatException ignored) {
            // 非数字时尝试 HTTP 日期格式
        }
        try {
            ZonedDateTime retryAt = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME);
            return Math.max(retryAt.toInstant().toEpochMilli() - System.currentTimeMillis(), 0L);
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }

    private long exponentialWaitMs(int attempt) {
        long base = Math.max(properties.getRetryBaseWaitMs(), 0L);
        long max = Math.max(properties.getRetryMaxWaitMs(), 0L);
        if (base == 0L || max == 0L) {
            return 0L;
        }
        int shift = Math.min(Math.max(attempt - 1, 0), 20);
        long value;
        try {
            value = Math.multiplyExact(base, 1L << shift);
        } catch (ArithmeticException ex) {
            value = Long.MAX_VALUE;
        }
        return Math.min(value, max);
    }

    private long withJitter(long waitMs) {
        long jitter = Math.max(properties.getRetryJitterMs(), 0L);
        long max = Math.max(properties.getRetryMaxWaitMs(), waitMs);
        if (jitter == 0L || waitMs <= 0L) {
            return waitMs;
        }
        long extra = ThreadLocalRandom.current().nextLong(jitter + 1);
        return Math.min(waitMs + extra, max);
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
        if (millis <= 0L) {
            return;
        }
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

        private synchronized void cooldown(long millis) {
            if (millis <= 0L) {
                return;
            }
            long until = System.currentTimeMillis() + millis;
            if (until > nextAllowedAt) {
                nextAllowedAt = until;
            }
        }
    }

    /** 数据源调用失败分类。 */
    public enum FailureType {
        RATE_LIMIT,
        NETWORK_ERROR,
        SERVER_ERROR,
        CLIENT_ERROR,
        INVALID_RESPONSE,
        INTERRUPTED,
        UNKNOWN
    }

    /** 数据源调用失败（不含敏感凭据与完整响应体，保留原始异常便于排查）。 */
    public static class ProviderException extends RuntimeException {
        private final String provider;
        private final FailureType failureType;
        private final int statusCode;

        public ProviderException(String message) {
            this(null, FailureType.UNKNOWN, 0, message, null);
        }

        public ProviderException(String provider, FailureType failureType, int statusCode, String message) {
            this(provider, failureType, statusCode, message, null);
        }

        public ProviderException(String provider, FailureType failureType, int statusCode, String message,
                                 Throwable cause) {
            super(message, cause);
            this.provider = provider;
            this.failureType = failureType;
            this.statusCode = statusCode;
        }

        public String getProvider() {
            return provider;
        }

        public FailureType getFailureType() {
            return failureType;
        }

        public int getStatusCode() {
            return statusCode;
        }
    }
}
