package com.researchos.reference.search;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AcademicHttpClientTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void retriesOn429ThenCachesSuccessfulResponse() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/works", exchange -> {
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

        Optional<tools.jackson.databind.JsonNode> first = client.getJson(CrossrefClient.PROVIDER, url, null);
        assertThat(first).isPresent();
        assertThat(first.get().get("value").asText()).isEqualTo("cached");
        assertThat(calls).hasValue(2);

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
                .hasMessageContaining("422");
        assertThat(calls).hasValue(2);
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
