package com.researchos.reference.grobid;

import com.researchos.common.exception.BusinessException;
import com.researchos.reference.GrobidProperties;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GrobidClientTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendsMultipartFieldsAndRetriesOnServerError(@TempDir Path tempDir) throws Exception {
        Path pdf = tempDir.resolve("sample.pdf");
        Files.writeString(pdf, "%PDF-1.4 test content");
        AtomicInteger attempts = new AtomicInteger();
        List<String> capturedBodies = new ArrayList<>();
        List<String> capturedPaths = new ArrayList<>();

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/processFulltextDocument", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1);
            capturedBodies.add(body);
            capturedPaths.add(exchange.getRequestURI().getPath());
            int attempt = attempts.incrementAndGet();
            if (attempt == 1) {
                respond(exchange, 503, "busy");
            } else {
                respond(exchange, 200, "<TEI xmlns=\"http://www.tei-c.org/ns/1.0\"/>");
            }
        });
        server.start();

        GrobidProperties properties = propertiesFor(server.getAddress().getPort());
        GrobidClient client = new GrobidClient(properties);
        String result = client.processFulltextDocument(pdf);

        assertThat(result).contains("<TEI");
        assertThat(attempts).hasValue(2);
        assertThat(capturedPaths).containsOnly("/api/processFulltextDocument");
        String body = capturedBodies.get(1);
        assertThat(body).contains("name=\"includeRawCitations\"");
        assertThat(body).contains("\r\n\r\n1\r\n");
        assertThat(body).contains("name=\"consolidateHeader\"");
        assertThat(body).contains("\r\n\r\n0\r\n");
        assertThat(body).contains("name=\"input\"; filename=\"input.pdf\"");
        assertThat(body).contains("Content-Type: application/pdf");
        assertThat(body).contains("%PDF-1.4 test content");
    }

    @Test
    void doesNotRetryOnClientErrorAndThrowsBusinessException(@TempDir Path tempDir) throws Exception {
        Path pdf = tempDir.resolve("sample.pdf");
        Files.writeString(pdf, "%PDF-1.4 test content");
        AtomicInteger attempts = new AtomicInteger();

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/processFulltextDocument", exchange -> {
            attempts.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            respond(exchange, 400, "bad request");
        });
        server.start();

        GrobidClient client = new GrobidClient(propertiesFor(server.getAddress().getPort()));
        assertThatThrownBy(() -> client.processFulltextDocument(pdf))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("GROBID");
        assertThat(attempts).hasValue(1);
    }

    @Test
    void nonTeiSuccessBodyFailsWithoutRetry(@TempDir Path tempDir) throws Exception {
        Path pdf = tempDir.resolve("sample.pdf");
        Files.writeString(pdf, "%PDF-1.4 test content");
        AtomicInteger attempts = new AtomicInteger();

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/processFulltextDocument", exchange -> {
            attempts.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            respond(exchange, 200, "<html>login</html>");
        });
        server.start();

        GrobidClient client = new GrobidClient(propertiesFor(server.getAddress().getPort()));
        assertThatThrownBy(() -> client.processFulltextDocument(pdf))
                .isInstanceOf(BusinessException.class);
        assertThat(attempts).hasValue(1);
    }

    private GrobidProperties propertiesFor(int port) {
        GrobidProperties properties = new GrobidProperties();
        properties.setBaseUrl("http://127.0.0.1:" + port);
        properties.setConnectTimeoutMs(2000);
        properties.setRequestTimeoutMs(5000);
        properties.setMaxAttempts(2);
        return properties;
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/xml; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
