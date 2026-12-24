package com.researchos.reference.search;

import com.researchos.reference.search.AcademicModels.AcademicWork;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAlexClientTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void passesContactEmailAndApiKeyWithoutHardcoding() throws Exception {
        AtomicReference<String> rawQuery = new AtomicReference<>();
        AtomicReference<String> userAgent = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/works/", exchange -> {
            rawQuery.set(exchange.getRequestURI().getRawQuery());
            userAgent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
            respond(exchange, 200, "{\"id\":\"https://openalex.org/W1\","
                    + "\"doi\":\"https://doi.org/10.1000/abc\",\"title\":\"Test Work\",\"publication_year\":2023}");
        });
        server.start();

        AcademicSearchProperties properties = propertiesFor(server.getAddress().getPort());
        properties.setContactEmail("test@example.com");
        properties.setOpenalexApiKey("secret-key-123");
        OpenAlexClient client = new OpenAlexClient(properties, new AcademicHttpClient(properties));

        Optional<AcademicWork> result = client.findByDoi("10.1000/abc");

        assertThat(result).isPresent();
        assertThat(result.get().getExternalId()).isEqualTo("W1");
        assertThat(rawQuery.get()).contains("mailto=test%40example.com");
        assertThat(rawQuery.get()).contains("api_key=secret-key-123");
        assertThat(userAgent.get()).contains("(mailto:test@example.com)");
    }

    private AcademicSearchProperties propertiesFor(int port) {
        AcademicSearchProperties properties = new AcademicSearchProperties();
        properties.setOpenalexBaseUrl("http://127.0.0.1:" + port);
        properties.setConnectTimeoutMs(2000);
        properties.setRequestTimeoutMs(5000);
        properties.setOpenalexMinIntervalMs(0);
        properties.setRetryJitterMs(0);
        return properties;
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
