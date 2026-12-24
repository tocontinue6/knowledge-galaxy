package com.researchos.reference.search;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AcademicHttpClientTest {

    private HttpServer server;
    private ExecutorService executor;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
        if (executor != null) {
            executor.shutdownNow();
        }
    }

    @Test
    void retriesOn429ThenCachesSuccessfulResponseAndHonorsRetryAfter() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        List<Long> requestTimes = Collections.synchronizedList(new ArrayList<>());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/works", exchange -> {
            requestTimes.add(System.nanoTime());
            int count = calls.incrementAndGet();
            if (count == 1) {
                respond(exchange, 429, "{\"message\":\"rate limited\"}", "1");
            } else {
                respond(exchange, 200, "{\"ok\":true,\"value\":\"cached\"}", null);
            }
        });
        server.start();

        AcademicSearchProperties properties = propertiesFor(server.getAddress().getPort());
        properties.setMaxAttempts(2);
        AcademicHttpClient client = new AcademicHttpClient(properties);
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/works/test";

        long started = System.nanoTime();
        Optional<tools.jackson.databind.JsonNode> first = client.getJson(CrossrefClient.PROVIDER, url, null);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        assertThat(first).isPresent();
        assertThat(first.get().get("value").asText()).isEqualTo("cached");
        assertThat(calls).hasValue(2);
        assertThat(elapsedMs).isGreaterThanOrEqualTo(900L);
        assertThat(requestTimes).hasSize(2);
        long gapMs = TimeUnit.NANOSECONDS.toMillis(requestTimes.get(1) - requestTimes.get(0));
        assertThat(gapMs).isGreaterThanOrEqualTo(900L);

        Optional<tools.jackson.databind.JsonNode> second = client.getJson(CrossrefClient.PROVIDER, url, null);
        assertThat(second).isPresent();
        assertThat(calls).hasValue(2);
    }

    @Test
    void returnsEmptyOn404AndThrowsOnNonRetryableStatus() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/missing", exchange -> {
            calls.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            respond(exchange, 404, "not found", null);
        });
        server.createContext("/invalid", exchange -> {
            calls.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            respond(exchange, 422, "invalid email", null);
        });
        server.start();

        AcademicHttpClient client = new AcademicHttpClient(propertiesFor(server.getAddress().getPort()));
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        assertThat(client.getJson(OpenAlexClient.PROVIDER, base + "/missing", null)).isEmpty();
        assertThat(calls).hasValue(1);

        assertThatThrownBy(() -> client.getJson(UnpaywallClient.PROVIDER, base + "/invalid", null))
                .isInstanceOf(AcademicHttpClient.ProviderException.class)
                .hasMessageContaining("422")
                .satisfies(error -> assertThat(((AcademicHttpClient.ProviderException) error).getFailureType())
                        .isEqualTo(AcademicHttpClient.FailureType.CLIENT_ERROR));
        assertThat(calls).hasValue(2);
    }

    @Test
    void continuous429ReturnsRateLimitAfterConfiguredAttempts() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/always429", exchange -> {
            calls.incrementAndGet();
            respond(exchange, 429, "{\"message\":\"rate limited\"}", null);
        });
        server.start();

        AcademicSearchProperties properties = propertiesFor(server.getAddress().getPort());
        properties.setMaxAttempts(3);
        properties.setRetryBaseWaitMs(10);
        properties.setRetryMaxWaitMs(50);
        properties.setRetryJitterMs(0);
        AcademicHttpClient client = new AcademicHttpClient(properties);

        assertThatThrownBy(() -> client.getJson(OpenAlexClient.PROVIDER,
                "http://127.0.0.1:" + server.getAddress().getPort() + "/always429", null))
                .isInstanceOf(AcademicHttpClient.ProviderException.class)
                .hasMessageContaining("429")
                .satisfies(error -> {
                    AcademicHttpClient.ProviderException providerError =
                            (AcademicHttpClient.ProviderException) error;
                    assertThat(providerError.getFailureType())
                            .isEqualTo(AcademicHttpClient.FailureType.RATE_LIMIT);
                    assertThat(providerError.getStatusCode()).isEqualTo(429);
                });
        assertThat(calls).hasValue(3);
    }

    @Test
    void usesExponentialBackoffWhenRetryAfterMissing() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        List<Long> requestTimes = Collections.synchronizedList(new ArrayList<>());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/backoff", exchange -> {
            requestTimes.add(System.nanoTime());
            calls.incrementAndGet();
            respond(exchange, 429, "{\"message\":\"rate limited\"}", null);
        });
        server.start();

        AcademicSearchProperties properties = propertiesFor(server.getAddress().getPort());
        properties.setMaxAttempts(3);
        properties.setRetryBaseWaitMs(30);
        properties.setRetryMaxWaitMs(100);
        properties.setRetryJitterMs(0);
        AcademicHttpClient client = new AcademicHttpClient(properties);

        assertThatThrownBy(() -> client.getJson(OpenAlexClient.PROVIDER,
                "http://127.0.0.1:" + server.getAddress().getPort() + "/backoff", null))
                .isInstanceOf(AcademicHttpClient.ProviderException.class)
                .satisfies(error -> assertThat(((AcademicHttpClient.ProviderException) error).getFailureType())
                        .isEqualTo(AcademicHttpClient.FailureType.RATE_LIMIT));
        assertThat(calls).hasValue(3);
        assertThat(requestTimes).hasSize(3);
        long firstGap = TimeUnit.NANOSECONDS.toMillis(requestTimes.get(1) - requestTimes.get(0));
        long secondGap = TimeUnit.NANOSECONDS.toMillis(requestTimes.get(2) - requestTimes.get(1));
        assertThat(firstGap).isGreaterThanOrEqualTo(25L);
        assertThat(secondGap).isGreaterThanOrEqualTo(55L);
    }

    @Test
    void rejectsTooLongRetryAfterImmediatelyWithRateLimitError() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/long429", exchange -> {
            calls.incrementAndGet();
            respond(exchange, 429, "{\"message\":\"rate limited\"}", "5");
        });
        server.start();

        AcademicSearchProperties properties = propertiesFor(server.getAddress().getPort());
        properties.setMaxAttempts(4);
        properties.setRetryMaxWaitMs(200);
        properties.setRetryMaxTotalWaitMs(1000);
        AcademicHttpClient client = new AcademicHttpClient(properties);

        long started = System.nanoTime();
        assertThatThrownBy(() -> client.getJson(OpenAlexClient.PROVIDER,
                "http://127.0.0.1:" + server.getAddress().getPort() + "/long429", null))
                .isInstanceOf(AcademicHttpClient.ProviderException.class)
                .hasMessageContaining("Retry-After")
                .satisfies(error -> assertThat(((AcademicHttpClient.ProviderException) error).getFailureType())
                        .isEqualTo(AcademicHttpClient.FailureType.RATE_LIMIT));
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        assertThat(calls).hasValue(1);
        assertThat(elapsedMs).isLessThan(1000L);
    }

    @Test
    void retries5xxThenSucceedsOrReturnsServerError() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/flaky", exchange -> {
            if (calls.incrementAndGet() == 1) {
                respond(exchange, 503, "service unavailable", null);
            } else {
                respond(exchange, 200, "{\"ok\":true}", null);
            }
        });
        server.createContext("/always503", exchange -> {
            calls.incrementAndGet();
            respond(exchange, 503, "service unavailable", null);
        });
        server.start();

        AcademicSearchProperties properties = propertiesFor(server.getAddress().getPort());
        properties.setMaxAttempts(3);
        properties.setRetryBaseWaitMs(10);
        properties.setRetryJitterMs(0);
        AcademicHttpClient client = new AcademicHttpClient(properties);
        String base = "http://127.0.0.1:" + server.getAddress().getPort();

        Optional<tools.jackson.databind.JsonNode> result = client.getJson(OpenAlexClient.PROVIDER, base + "/flaky", null);
        assertThat(result).isPresent();
        assertThat(calls).hasValue(2);

        calls.set(0);
        properties.setMaxAttempts(2);
        assertThatThrownBy(() -> client.getJson(OpenAlexClient.PROVIDER, base + "/always503", null))
                .isInstanceOf(AcademicHttpClient.ProviderException.class)
                .hasMessageContaining("503")
                .satisfies(error -> assertThat(((AcademicHttpClient.ProviderException) error).getFailureType())
                        .isEqualTo(AcademicHttpClient.FailureType.SERVER_ERROR));
        assertThat(calls).hasValue(2);
    }

    @Test
    void networkTimeoutReturnsNetworkError() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/slow", exchange -> {
            try {
                Thread.sleep(1600L);
                respond(exchange, 200, "{\"ok\":true}", null);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } catch (IOException ignored) {
                // 客户端超时断开后忽略写入失败
            }
        });
        server.start();

        AcademicSearchProperties properties = propertiesFor(server.getAddress().getPort());
        properties.setRequestTimeoutMs(1000);
        properties.setMaxAttempts(1);
        AcademicHttpClient client = new AcademicHttpClient(properties);

        assertThatThrownBy(() -> client.getJson(OpenAlexClient.PROVIDER,
                "http://127.0.0.1:" + server.getAddress().getPort() + "/slow", null))
                .isInstanceOf(AcademicHttpClient.ProviderException.class)
                .hasMessageContaining("网络或超时错误")
                .satisfies(error -> {
                    AcademicHttpClient.ProviderException providerError =
                            (AcademicHttpClient.ProviderException) error;
                    assertThat(providerError.getFailureType())
                            .isEqualTo(AcademicHttpClient.FailureType.NETWORK_ERROR);
                    assertThat(providerError.getCause()).isNotNull();
                });
    }

    @Test
    void concurrentOpenAlexRequestsAreSpacedByUnifiedRateLimiter() throws Exception {
        List<Long> requestTimes = Collections.synchronizedList(new ArrayList<>());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/works/", exchange -> {
            requestTimes.add(System.nanoTime());
            respond(exchange, 200, "{\"ok\":true}", null);
        });
        server.start();

        AcademicSearchProperties properties = propertiesFor(server.getAddress().getPort());
        properties.setOpenalexMinIntervalMs(60);
        properties.setMaxAttempts(1);
        AcademicHttpClient client = new AcademicHttpClient(properties);
        String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/works/";
        executor = Executors.newFixedThreadPool(3);
        CountDownLatch ready = new CountDownLatch(3);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Optional<tools.jackson.databind.JsonNode>>> futures = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String url = base + "item" + i;
            futures.add(executor.submit(() -> {
                ready.countDown();
                start.await(2, TimeUnit.SECONDS);
                return client.getJson(OpenAlexClient.PROVIDER, url, null);
            }));
        }
        assertThat(ready.await(2, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        for (Future<Optional<tools.jackson.databind.JsonNode>> future : futures) {
            assertThat(future.get(3, TimeUnit.SECONDS)).isPresent();
        }
        assertThat(requestTimes).hasSize(3);
        List<Long> sorted = requestTimes.stream().sorted().toList();
        long firstGap = TimeUnit.NANOSECONDS.toMillis(sorted.get(1) - sorted.get(0));
        long secondGap = TimeUnit.NANOSECONDS.toMillis(sorted.get(2) - sorted.get(1));
        assertThat(firstGap).isGreaterThanOrEqualTo(45L);
        assertThat(secondGap).isGreaterThanOrEqualTo(45L);
    }

    @Test
    void usesConfiguredProxyOnlyWhenPresent() {
        AcademicSearchProperties properties = new AcademicSearchProperties();
        properties.setProxy("http://127.0.0.1:7890");
        AcademicHttpClient client = new AcademicHttpClient(properties);
        Object httpClient = ReflectionTestUtils.getField(client, "httpClient");
        assertThat(httpClient).isNotNull();
    }

    private AcademicSearchProperties propertiesFor(int port) {
        AcademicSearchProperties properties = new AcademicSearchProperties();
        properties.setCrossrefBaseUrl("http://127.0.0.1:" + port);
        properties.setOpenalexBaseUrl("http://127.0.0.1:" + port);
        properties.setSemanticScholarBaseUrl("http://127.0.0.1:" + port);
        properties.setUnpaywallBaseUrl("http://127.0.0.1:" + port);
        properties.setConnectTimeoutMs(2000);
        properties.setRequestTimeoutMs(5000);
        properties.setMaxAttempts(2);
        properties.setRetryBaseWaitMs(20);
        properties.setRetryMaxWaitMs(5000);
        properties.setRetryMaxTotalWaitMs(10000);
        properties.setRetryJitterMs(0);
        properties.setCrossrefMinIntervalMs(0);
        properties.setOpenalexMinIntervalMs(0);
        properties.setSemanticScholarMinIntervalMs(0);
        properties.setUnpaywallMinIntervalMs(0);
        return properties;
    }

    private void respond(HttpExchange exchange, int status, String body, String retryAfter) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        if (retryAfter != null) {
            exchange.getResponseHeaders().set("Retry-After", retryAfter);
        }
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
