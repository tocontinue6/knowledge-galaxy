package com.researchos.reference.grobid;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.reference.GrobidProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;

/**
 * GROBID 全文本解析 HTTP 客户端。
 *
 * 注意：GROBID 0.9.x 的 includeRawCitations / consolidateHeader / consolidateCitations
 * 必须作为 multipart 表单字段传递，不能放在 URL 查询参数中，否则会被静默忽略。
 * 只调用 POST /api/processFulltextDocument，以同时获得参考文献与正文引用上下文。
 */
@Component
public class GrobidClient {

    private static final Logger log = LoggerFactory.getLogger(GrobidClient.class);
    private static final String PROCESS_FULLTEXT_PATH = "/api/processFulltextDocument";
    private static final String BOUNDARY_PREFIX = "----ResearchOsGrobidBoundary";
    private static final int MAX_PDF_BYTES = 60 * 1024 * 1024;

    private final GrobidProperties properties;
    private final HttpClient httpClient;

    public GrobidClient(GrobidProperties properties) {
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(properties.getConnectTimeoutMs(), 1000)))
                .build();
    }

    /**
     * 调用 GROBID 处理完整 PDF，返回原始 TEI XML。失败时抛出业务异常。
     */
    public String processFulltextDocument(Path pdfPath) {
        if (pdfPath == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "缺少 PDF 文件");
        }
        byte[] pdfBytes;
        try {
            if (!Files.isRegularFile(pdfPath)) {
                throw new BusinessException(ResultCode.NOT_FOUND, "文献原文件不存在");
            }
            long size = Files.size(pdfPath);
            if (size <= 0) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "文献原文件为空");
            }
            if (size > MAX_PDF_BYTES) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "文献文件过大，无法提取参考文献");
            }
            pdfBytes = Files.readAllBytes(pdfPath);
        } catch (IOException ex) {
            log.error("读取待提取 PDF 失败 file={}", pdfPath.getFileName(), ex);
            throw new BusinessException(ResultCode.FILE_PROCESS_FAILED, "读取文献原文件失败");
        }
        return callGrobid(pdfBytes);
    }

    private String callGrobid(byte[] pdfBytes) {
        String baseUrl = normalizedBaseUrl();
        URI uri = URI.create(baseUrl + PROCESS_FULLTEXT_PATH);
        int maxAttempts = Math.max(1, Math.min(properties.getMaxAttempts(), 3));
        RuntimeException lastError = null;

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                String tei = callOnce(uri, pdfBytes);
                if (attempt > 1) {
                    log.info("GROBID 第 {} 次尝试成功 baseUrl={}", attempt, baseUrl);
                }
                return tei;
            } catch (RuntimeException ex) {
                lastError = ex;
                if (attempt >= maxAttempts || !isRetryable(ex)) {
                    break;
                }
                long backoffMs = 500L * attempt;
                log.warn("GROBID 调用失败，{}ms 后重试：{}", backoffMs, ex.getMessage());
                sleep(backoffMs);
            }
        }
        String detail = lastError == null ? "未知错误" : lastError.getMessage();
        log.error("GROBID 参考文献提取失败 baseUrl={} error={}", baseUrl, detail);
        throw new BusinessException(ResultCode.FILE_PROCESS_FAILED,
                "参考文献提取服务调用失败，请确认 GROBID 服务可用");
    }

    private String callOnce(URI uri, byte[] pdfBytes) {
        String boundary = BOUNDARY_PREFIX + UUID.randomUUID().toString().replace("-", "");
        byte[] multipartBody = buildMultipartBody(boundary, pdfBytes);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(uri)
                .timeout(Duration.ofMillis(Math.max(properties.getRequestTimeoutMs(), 1000)))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .header("Accept", "application/xml, text/xml")
                .POST(HttpRequest.BodyPublishers.ofByteArray(multipartBody))
                .build();
        try {
            long start = System.currentTimeMillis();
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            long elapsed = System.currentTimeMillis() - start;
            int status = response.statusCode();
            String body = response.body();
            if (status != 200) {
                throw new GrobidHttpException(status,
                        "GROBID 返回 HTTP " + status + "，响应长度 " + (body == null ? 0 : body.length()));
            }
            if (body == null || body.isBlank() || !body.contains("<TEI")) {
                throw new GrobidHttpException(status, "GROBID 返回内容不是有效的 TEI XML");
            }
            log.info("GROBID 提取完成 elapsedMs={} responseBytes={}", elapsed, body.getBytes(StandardCharsets.UTF_8).length);
            return body;
        } catch (IOException ex) {
            throw new GrobidTransportException("GROBID 网络或超时错误：" + ex.getClass().getSimpleName()
                    + (ex.getMessage() == null ? "" : " " + ex.getMessage()), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new GrobidTransportException("GROBID 调用被中断", ex);
        }
    }

    /** 手写 multipart/form-data，保证字段名与 GROBID 0.9.x 的 @FormDataParam 对应。 */
    private byte[] buildMultipartBody(String boundary, byte[] pdfBytes) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(pdfBytes.length + 1024);
        java.nio.charset.Charset ascii = StandardCharsets.ISO_8859_1;
        writePart(out, ascii, boundary, "includeRawCitations", "1");
        writePart(out, ascii, boundary, "consolidateHeader", "0");
        writePart(out, ascii, boundary, "consolidateCitations", "0");

        String fileHead = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"input\"; filename=\"input.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n";
        out.writeBytes(fileHead.getBytes(ascii));
        out.writeBytes(pdfBytes);
        out.writeBytes("\r\n".getBytes(ascii));
        out.writeBytes(("--" + boundary + "--\r\n").getBytes(ascii));
        return out.toByteArray();
    }

    private void writePart(java.io.ByteArrayOutputStream out, java.nio.charset.Charset charset,
                           String boundary, String name, String value) {
        String part = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"" + name + "\"\r\n"
                + "Content-Type: text/plain; charset=utf-8\r\n\r\n"
                + value + "\r\n";
        out.writeBytes(part.getBytes(charset));
    }

    private String normalizedBaseUrl() {
        String base = properties.getBaseUrl() == null ? "" : properties.getBaseUrl().trim();
        if (base.isEmpty()) {
            base = "http://127.0.0.1:8070";
        }
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base;
    }

    private boolean isRetryable(RuntimeException ex) {
        if (ex instanceof GrobidTransportException) {
            return true;
        }
        if (ex instanceof GrobidHttpException http) {
            return http.status >= 500;
        }
        return false;
    }

    private void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ResultCode.FILE_PROCESS_FAILED, "参考文献提取被中断");
        }
    }

    private static final class GrobidTransportException extends RuntimeException {
        private GrobidTransportException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private static final class GrobidHttpException extends RuntimeException {
        private final int status;

        private GrobidHttpException(int status, String message) {
            super(message);
            this.status = status;
        }
    }
}
