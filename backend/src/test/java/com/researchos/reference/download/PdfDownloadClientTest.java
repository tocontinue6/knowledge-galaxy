package com.researchos.reference.download;

import com.researchos.reference.ReferencePaper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfDownloadClientTest {

    private HttpServer server;
    private String baseUrl;
    private final List<String> hits = Collections.synchronizedList(new ArrayList<>());
    private final AtomicInteger flakyCount = new AtomicInteger();

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] validPdf = validPdf();
        byte[] oversized = new byte[1024 * 1024 + 100];
        byte[] prefix = "%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(prefix, 0, oversized, 0, prefix.length);
        context("/published.pdf", 200, "application/pdf", validPdf);
        context("/repository.pdf", 200, "application/pdf", validPdf);
        context("/preprint.pdf", 200, "application/pdf", validPdf);
        context("/publisher-403", 403, "text/html",
                "<html>Access denied</html>".getBytes(StandardCharsets.UTF_8));
        context("/missing.pdf", 404, "text/plain", "not found".getBytes(StandardCharsets.UTF_8));
        context("/login", 200, "text/html",
                "<!doctype html><html><body>Please sign in with institutional access</body></html>"
                        .getBytes(StandardCharsets.UTF_8));
        context("/broken.pdf", 200, "application/pdf",
                "%PDF-1.4\nthis is not a valid pdf".getBytes(StandardCharsets.UTF_8));
        context("/large.pdf", 200, "application/pdf", oversized);
        server.createContext("/flaky", exchange -> {
            hits.add(exchange.getRequestURI().getPath());
            if (flakyCount.incrementAndGet() == 1) {
                respond(exchange, 503, "text/plain", "busy".getBytes(StandardCharsets.UTF_8));
            } else {
                respond(exchange, 200, "application/pdf", validPdf);
            }
        });
        server.createContext("/redirect-bad", exchange -> {
            hits.add(exchange.getRequestURI().getPath());
            exchange.getResponseHeaders().add("Location", baseUrl + "/secret");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        context("/secret", 200, "application/pdf", validPdf);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private void context(String path, int status, String contentType, byte[] body) {
        server.createContext(path, exchange -> {
            hits.add(exchange.getRequestURI().getPath());
            respond(exchange, status, contentType, body);
        });
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void downloadsPublisherVersionSuccessfully() {
        ReferencePaper reference = reference(baseUrl + "/published.pdf", null);
        reference.setOaStatus("gold");

        PdfDownloadClient.ResolvedPdf resolved = permissiveClient(properties()).download(reference);

        assertThat(resolved.versionType()).isEqualTo("PUBLISHER");
        assertThat(resolved.fileSource()).isEqualTo("OA_URL");
        assertThat(resolved.payload().contentType()).isEqualTo("application/pdf");
        assertThat(new String(resolved.payload().content(), 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        assertThat(hits).contains("/published.pdf");
    }

    @Test
    void fallsBackFromPublisherToRepositoryVersion() {
        String locations = "["
                + "{\"pdfUrl\":\"" + baseUrl + "/publisher-403\",\"version\":\"publishedVersion\","
                + "\"sourceName\":\"Publisher\",\"hostType\":\"publisher\"},"
                + "{\"pdfUrl\":\"" + baseUrl + "/repository.pdf\",\"version\":\"acceptedVersion\","
                + "\"sourceName\":\"Repository\",\"hostType\":\"repository\"}"
                + "]";
        ReferencePaper reference = reference(null, locations);

        PdfDownloadClient.ResolvedPdf resolved = permissiveClient(properties()).download(reference);

        assertThat(resolved.versionType()).isEqualTo("REPOSITORY");
        assertThat(resolved.fileSource()).isEqualTo("REPOSITORY");
        assertThat(hits).containsExactly("/publisher-403", "/repository.pdf");
    }

    @Test
    void downloadsPreprintWhenOnlyPreprintExists() {
        String locations = "[{\"pdfUrl\":\"" + baseUrl + "/preprint.pdf\","
                + "\"version\":\"preprint\",\"sourceName\":\"arXiv\"}]";
        ReferencePaper reference = reference(null, locations);

        PdfDownloadClient.ResolvedPdf resolved = permissiveClient(properties()).download(reference);

        assertThat(resolved.versionType()).isEqualTo("PREPRINT");
        assertThat(resolved.fileSource()).isEqualTo("ARXIV");
    }

    @Test
    void landingPageOnlyReturnsNoOpenAccess() {
        ReferencePaper reference = reference(null, null);
        reference.setLandingPageUrl(baseUrl + "/landing");
        hits.clear();

        assertThatThrownBy(() -> permissiveClient(properties()).download(reference))
                .isInstanceOf(PdfDownloadException.class)
                .satisfies(ex -> {
                    PdfDownloadException failure = (PdfDownloadException) ex;
                    assertThat(failure.getStatus()).isEqualTo("NO_OPEN_ACCESS");
                    assertThat(failure.getMessage()).contains("详情页");
                });
        assertThat(hits).isEmpty();
    }

    @Test
    void expiredLinkReturnsDownloadFailed() {
        ReferencePaper reference = reference(baseUrl + "/missing.pdf", null);

        assertThatThrownBy(() -> permissiveClient(properties()).download(reference))
                .isInstanceOf(PdfDownloadException.class)
                .satisfies(ex -> {
                    PdfDownloadException failure = (PdfDownloadException) ex;
                    assertThat(failure.getStatus()).isEqualTo("DOWNLOAD_FAILED");
                    assertThat(failure.getMessage()).contains("失效");
                });
    }

    @Test
    void htmlLoginPageReturnsSubscriptionRequired() {
        ReferencePaper reference = reference(baseUrl + "/login", null);

        assertThatThrownBy(() -> permissiveClient(properties()).download(reference))
                .isInstanceOf(PdfDownloadException.class)
                .satisfies(ex -> {
                    PdfDownloadException failure = (PdfDownloadException) ex;
                    assertThat(failure.getStatus()).isEqualTo("SUBSCRIPTION_REQUIRED");
                    assertThat(failure.getMessage()).contains("登录");
                });
    }

    @Test
    void brokenPdfReturnsInvalidPdf() {
        ReferencePaper reference = reference(baseUrl + "/broken.pdf", null);

        assertThatThrownBy(() -> permissiveClient(properties()).download(reference))
                .isInstanceOf(PdfDownloadException.class)
                .satisfies(ex -> {
                    PdfDownloadException failure = (PdfDownloadException) ex;
                    assertThat(failure.getStatus()).isEqualTo("INVALID_PDF");
                });
    }

    @Test
    void redirectTargetIsValidatedBeforeFollowing() {
        ReferenceDownloadProperties properties = properties();
        PdfUrlSafetyValidator validator = new PdfUrlSafetyValidator() {
            @Override
            public void validate(String url) {
                if (url.contains("/secret")) {
                    throw new UnsafeDownloadUrlException("重定向目标为内网地址");
                }
            }
        };
        ReferencePaper reference = reference(baseUrl + "/redirect-bad", null);

        assertThatThrownBy(() -> new PdfDownloadClient(properties, validator).download(reference))
                .isInstanceOf(PdfDownloadException.class)
                .satisfies(ex -> {
                    PdfDownloadException failure = (PdfDownloadException) ex;
                    assertThat(failure.getStatus()).isEqualTo("DOWNLOAD_FAILED");
                    assertThat(failure.getMessage()).contains("安全策略");
                });
        assertThat(hits).contains("/redirect-bad").doesNotContain("/secret");
    }

    @Test
    void retriesTransientServerErrorWithinLimit() {
        ReferenceDownloadProperties properties = properties();
        properties.setMaxAttempts(2);
        properties.setRetryBackoffMs(0);
        ReferencePaper reference = reference(baseUrl + "/flaky", null);

        PdfDownloadClient.ResolvedPdf resolved = permissiveClient(properties).download(reference);

        assertThat(resolved.payload().content().length).isGreaterThan(10);
        assertThat(hits.stream().filter("/flaky"::equals).count()).isEqualTo(2);
        assertThat(flakyCount.get()).isEqualTo(2);
    }

    @Test
    void rejectsOversizedPdf() {
        ReferenceDownloadProperties properties = properties();
        properties.setMaxSizeMb(1);
        ReferencePaper reference = reference(baseUrl + "/large.pdf", null);

        assertThatThrownBy(() -> permissiveClient(properties).download(reference))
                .isInstanceOf(PdfDownloadException.class)
                .satisfies(ex -> {
                    PdfDownloadException failure = (PdfDownloadException) ex;
                    assertThat(failure.getStatus()).isEqualTo("DOWNLOAD_FAILED");
                    assertThat(failure.getMessage()).contains("大小限制");
                });
    }

    private PdfDownloadClient permissiveClient(ReferenceDownloadProperties properties) {
        PdfUrlSafetyValidator permissive = new PdfUrlSafetyValidator() {
            @Override
            public void validate(String url) {
                // 单元测试使用 127.0.0.1 本地服务器，跳过 SSRF 校验
            }
        };
        return new PdfDownloadClient(properties, permissive);
    }

    private ReferenceDownloadProperties properties() {
        ReferenceDownloadProperties properties = new ReferenceDownloadProperties();
        properties.setMaxAttempts(1);
        properties.setRetryBackoffMs(0);
        properties.setMaxRedirects(3);
        properties.setMaxSizeMb(5);
        properties.setRequestTimeoutMs(3000);
        properties.setConnectTimeoutMs(2000);
        return properties;
    }

    private ReferencePaper reference(String oaUrl, String locations) {
        ReferencePaper reference = new ReferencePaper();
        reference.setId(1L);
        reference.setReferenceIndex(1);
        reference.setTitle("Test Reference");
        reference.setOaUrl(oaUrl);
        reference.setOaLocations(locations);
        return reference;
    }

    private byte[] validPdf() {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            document.addPage(new PDPage());
            document.save(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private static void respond(HttpExchange exchange, int status, String contentType, byte[] body)
            throws IOException {
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
        exchange.close();
    }
}
