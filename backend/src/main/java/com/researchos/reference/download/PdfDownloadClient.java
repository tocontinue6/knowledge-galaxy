package com.researchos.reference.download;

import com.researchos.common.util.JsonUtils;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.search.CandidateMatcher;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 单篇引用论文 PDF 获取客户端：
 * 1. 汇总候选来源：检索阶段保存的 OA 位置 + OpenAlex/Crossref 元数据补充；
 * 2. 按版本优先级（出版社正式版 > 仓储版 > 预印本）逐候选尝试；
 * 3. 每次跳转做 SSRF 校验，校验状态码、Content-Type、PDF 文件头与 PDFBox 结构；
 * 4. 网络错误/超时/429/5xx 有限重试，失败返回 §2.7 对应状态。
 */
@Component
public class PdfDownloadClient {

    private static final Logger log = LoggerFactory.getLogger(PdfDownloadClient.class);

    private static final String STATUS_NO_OPEN_ACCESS = "NO_OPEN_ACCESS";
    private static final String STATUS_SUBSCRIPTION_REQUIRED = "SUBSCRIPTION_REQUIRED";
    private static final String STATUS_DOWNLOAD_FAILED = "DOWNLOAD_FAILED";
    private static final String STATUS_INVALID_PDF = "INVALID_PDF";

    private static final String VERSION_PUBLISHER = "PUBLISHER";
    private static final String VERSION_REPOSITORY = "REPOSITORY";
    private static final String VERSION_PREPRINT = "PREPRINT";

    private static final byte[] PDF_MAGIC = {0x25, 0x50, 0x44, 0x46, 0x2D};
    private static final int MAX_HTML_SNIFF_BYTES = 8192;
    private static final List<String> LOGIN_MARKERS = List.of(
            "login", "sign in", "signin", "log in", "institutional access",
            "subscribe", "subscription", "paywall", "access denied", "登录", "机构订阅", "购买");

    private final ReferenceDownloadProperties properties;
    private final PdfUrlSafetyValidator validator;
    private final HttpClient httpClient;

    public PdfDownloadClient(ReferenceDownloadProperties properties, PdfUrlSafetyValidator validator) {
        this.properties = properties;
        this.validator = validator;
        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(1000, properties.getConnectTimeoutMs())))
                .followRedirects(HttpClient.Redirect.NEVER);
        ProxySelector proxySelector = resolveProxySelector(properties.getProxy());
        if (proxySelector != null) {
            builder.proxy(proxySelector);
        }
        this.httpClient = builder.build();
    }

    /**
     * 查找来源并下载校验；成功返回 PDF 字节与来源信息，失败抛出带状态枚举的 PdfDownloadException。
     */
    public ResolvedPdf download(ReferencePaper reference) {
        List<Candidate> candidates = new ArrayList<>();
        List<String> landingUrls = new ArrayList<>();
        collectStoredLocations(reference, candidates, landingUrls);
        String doi = CandidateMatcher.normalizeDoi(reference.getDoi());
        collectOpenAlexCandidates(reference, doi, candidates, landingUrls);
        if (doi != null) {
            collectCrossrefCandidates(doi, candidates, landingUrls);
        }
        List<Candidate> ordered = sortAndDedupe(candidates);
        if (ordered.isEmpty()) {
            if (!landingUrls.isEmpty() || hasText(reference.getLandingPageUrl())) {
                throw new PdfDownloadException(STATUS_NO_OPEN_ACCESS,
                        "未找到公开 PDF 全文，仅有详情页或落地页", false);
            }
            throw new PdfDownloadException(STATUS_NO_OPEN_ACCESS,
                    "未找到公开全文地址（可能为订阅文献且无仓储版本）", false);
        }

        PdfDownloadException preferredFailure = null;
        for (Candidate candidate : ordered) {
            try {
                PdfDownloadPayload payload = downloadCandidateWithRetry(candidate);
                log.info("引用论文 PDF 下载成功 referenceId={} source={} version={} url={}",
                        reference.getId(), candidate.source(), candidate.versionType(), candidate.url());
                return new ResolvedPdf(payload, candidate.source(), candidate.versionType(),
                        candidate.url(), payload.finalUrl());
            } catch (UnsafeDownloadUrlException ex) {
                PdfDownloadException failure = new PdfDownloadException(STATUS_DOWNLOAD_FAILED,
                        "来源地址不符合安全策略：" + ex.getMessage(), false, candidate.url());
                preferredFailure = preferFailure(preferredFailure, failure);
                log.warn("引用文献下载地址被安全检查拒绝 referenceId={} url={} reason={}",
                        reference.getId(), candidate.url(), ex.getMessage());
            } catch (PdfDownloadException ex) {
                PdfDownloadException failure = ex.getSourceUrl() == null
                        ? new PdfDownloadException(ex.getStatus(), ex.getMessage(), ex.isRetryable(),
                        candidate.url())
                        : ex;
                preferredFailure = preferFailure(preferredFailure, failure);
                log.warn("引用文献来源下载失败 referenceId={} source={} status={} reason={}",
                        reference.getId(), candidate.source(), ex.getStatus(), ex.getMessage());
            }
        }
        throw preferredFailure == null
                ? new PdfDownloadException(STATUS_NO_OPEN_ACCESS, "未找到可用公开 PDF 来源", false)
                : preferredFailure;
    }

    private PdfDownloadPayload downloadCandidateWithRetry(Candidate candidate) {
        int attempts = Math.max(1, Math.min(properties.getMaxAttempts(), 4));
        PdfDownloadException lastFailure = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                return downloadFollowingRedirects(candidate.url());
            } catch (PdfDownloadException ex) {
                lastFailure = ex;
                if (!ex.isRetryable() || attempt >= attempts) {
                    throw ex;
                }
                sleep(properties.getRetryBackoffMs() * attempt);
            }
        }
        throw lastFailure == null
                ? new PdfDownloadException(STATUS_DOWNLOAD_FAILED, "下载失败", false)
                : lastFailure;
    }

    private PdfDownloadPayload downloadFollowingRedirects(String initialUrl) {
        String currentUrl = initialUrl;
        int maxRedirects = Math.max(0, properties.getMaxRedirects());
        for (int redirect = 0; redirect <= maxRedirects; redirect++) {
            validator.validate(currentUrl);
            URI uri;
            try {
                uri = URI.create(currentUrl.trim());
            } catch (IllegalArgumentException ex) {
                throw new PdfDownloadException(STATUS_DOWNLOAD_FAILED, "下载地址格式不合法", false);
            }
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofMillis(Math.max(1000, properties.getRequestTimeoutMs())))
                    .header("User-Agent", properties.getUserAgent())
                    .header("Accept", "application/pdf,application/octet-stream;q=0.9,*/*;q=0.5")
                    .GET()
                    .build();
            HttpResponse<InputStream> response;
            try {
                response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new PdfDownloadException(STATUS_DOWNLOAD_FAILED, "下载被中断", true);
            } catch (IOException ex) {
                throw new PdfDownloadException(STATUS_DOWNLOAD_FAILED,
                        "网络请求失败：" + safeMessage(ex), true);
            }

            int status = response.statusCode();
            if (isRedirect(status)) {
                closeQuietly(response.body());
                if (redirect >= maxRedirects) {
                    throw new PdfDownloadException(STATUS_DOWNLOAD_FAILED, "重定向次数超过限制", false);
                }
                String location = response.headers().firstValue("Location").orElse(null);
                if (location == null || location.isBlank()) {
                    throw new PdfDownloadException(STATUS_DOWNLOAD_FAILED, "重定向响应缺少目标地址", false);
                }
                try {
                    currentUrl = uri.resolve(location.trim()).toString();
                } catch (IllegalArgumentException ex) {
                    throw new PdfDownloadException(STATUS_DOWNLOAD_FAILED, "重定向地址格式不合法", false);
                }
                // 每一跳重定向都在发请求前做安全检查
                validator.validate(currentUrl);
                continue;
            }

            if (status == 404 || status == 410) {
                closeQuietly(response.body());
                throw new PdfDownloadException(STATUS_DOWNLOAD_FAILED,
                        "来源链接已失效（HTTP " + status + "）", false);
            }
            if (status == 401 || status == 403) {
                closeQuietly(response.body());
                throw new PdfDownloadException(STATUS_SUBSCRIPTION_REQUIRED,
                        "来源需要登录或机构订阅（HTTP " + status + "）", false);
            }
            if (status == 429 || status >= 500) {
                closeQuietly(response.body());
                throw new PdfDownloadException(STATUS_DOWNLOAD_FAILED,
                        "来源暂不可用（HTTP " + status + "），可稍后重试", true);
            }
            if (status < 200 || status >= 300) {
                closeQuietly(response.body());
                throw new PdfDownloadException(STATUS_DOWNLOAD_FAILED,
                        "下载失败（HTTP " + status + "）", false);
            }

            String contentType = response.headers().firstValue("Content-Type").orElse("")
                    .toLowerCase(Locale.ROOT).split(";")[0].trim();
            long maxBytes = Math.max(1, properties.getMaxSizeMb()) * 1024L * 1024L;
            long contentLength = response.headers().firstValueAsLong("Content-Length").orElse(-1L);
            if (contentLength > maxBytes) {
                closeQuietly(response.body());
                throw new PdfDownloadException(STATUS_DOWNLOAD_FAILED,
                        "PDF 文件超过 " + properties.getMaxSizeMb() + "MB 大小限制", false);
            }
            byte[] bytes = readLimited(response.body(), maxBytes);
            if (bytes.length == 0) {
                throw new PdfDownloadException(STATUS_INVALID_PDF, "下载内容为空", false);
            }
            if (isHtml(contentType, bytes)) {
                throw new PdfDownloadException(resolveHtmlStatus(bytes),
                        resolveHtmlMessage(bytes), false);
            }
            if (!hasPdfMagic(bytes)) {
                throw new PdfDownloadException(STATUS_INVALID_PDF,
                        "下载内容不是有效 PDF（缺少 PDF 文件头）", false);
            }
            if (!isStructurallyValidPdf(bytes)) {
                throw new PdfDownloadException(STATUS_INVALID_PDF, "PDF 文件损坏或无法打开", false);
            }
            return new PdfDownloadPayload(bytes,
                    contentType.isBlank() ? "application/pdf" : contentType, currentUrl);
        }
        throw new PdfDownloadException(STATUS_DOWNLOAD_FAILED, "重定向次数超过限制", false);
    }

    private void collectStoredLocations(ReferencePaper reference, List<Candidate> candidates,
                                        List<String> landingUrls) {
        for (Map<String, Object> location : parseLocationList(reference.getOaLocations())) {
            String pdfUrl = text(location.get("pdfUrl"));
            if (pdfUrl == null) {
                pdfUrl = text(location.get("pdf_url"));
            }
            String landingPageUrl = text(location.get("landingPageUrl"));
            if (landingPageUrl == null) {
                landingPageUrl = text(location.get("landing_page_url"));
            }
            String version = text(location.get("version"));
            String hostType = text(location.get("hostType"));
            if (hostType == null) {
                hostType = text(location.get("host_type"));
            }
            String sourceName = text(location.get("sourceName"));
            if (sourceName == null) {
                sourceName = text(location.get("source_name"));
            }
            if (pdfUrl != null) {
                addCandidate(candidates, new Candidate(pdfUrl,
                        sourceLabel(sourceName, "OPENALEX"),
                        inferVersionType(version, hostType, sourceName, pdfUrl)));
            }
            if (landingPageUrl != null) {
                addLandingUrl(landingUrls, landingPageUrl);
            }
        }
        if (hasText(reference.getOaUrl())) {
            String oaUrl = reference.getOaUrl().trim();
            String version = inferVersionType(null, null, null, oaUrl);
            if (("gold".equalsIgnoreCase(reference.getOaStatus())
                    || "hybrid".equalsIgnoreCase(reference.getOaStatus()))) {
                version = VERSION_PUBLISHER;
            }
            addCandidate(candidates, new Candidate(oaUrl, "OA_URL", version));
        }
        if (hasText(reference.getLandingPageUrl())) {
            addLandingUrl(landingUrls, reference.getLandingPageUrl().trim());
        }
    }

    private void collectOpenAlexCandidates(ReferencePaper reference, String doi,
                                           List<Candidate> candidates, List<String> landingUrls) {
        String metadataUrl = null;
        if (doi != null) {
            metadataUrl = "https://api.openalex.org/works/https://doi.org/" + doi;
        } else if (hasText(reference.getOpenalexId())) {
            metadataUrl = "https://api.openalex.org/works/" + reference.getOpenalexId().trim();
        }
        if (metadataUrl == null) {
            return;
        }
        Map<String, Object> root = fetchMetadataJson(metadataUrl);
        if (root == null) {
            return;
        }
        addOpenAlexLocation(root.get("best_oa_location"), candidates, landingUrls);
        Object locations = root.get("locations");
        if (locations instanceof List<?> list) {
            for (Object element : list) {
                addOpenAlexLocation(element, candidates, landingUrls);
            }
        }
    }

    private void addOpenAlexLocation(Object raw, List<Candidate> candidates, List<String> landingUrls) {
        if (!(raw instanceof Map<?, ?> map)) {
            return;
        }
        String pdfUrl = text(map.get("pdf_url"));
        String landingUrl = text(map.get("landing_page_url"));
        String version = text(map.get("version"));
        String sourceName = null;
        String hostType = null;
        if (map.get("source") instanceof Map<?, ?> source) {
            sourceName = text(source.get("display_name"));
            hostType = text(source.get("type"));
        }
        if (pdfUrl != null) {
            addCandidate(candidates, new Candidate(pdfUrl,
                    sourceLabel(sourceName, "OPENALEX"),
                    inferVersionType(version, hostType, sourceName, pdfUrl)));
        }
        if (landingUrl != null) {
            addLandingUrl(landingUrls, landingUrl);
        }
    }

    private void collectCrossrefCandidates(String doi, List<Candidate> candidates, List<String> landingUrls) {
        Map<String, Object> root = fetchMetadataJson(
                "https://api.crossref.org/works/" + java.net.URLEncoder.encode(doi, StandardCharsets.UTF_8));
        if (root == null || !(root.get("message") instanceof Map<?, ?> message)) {
            return;
        }
        Object links = message.get("link");
        if (links instanceof List<?> list) {
            for (Object element : list) {
                if (!(element instanceof Map<?, ?> link)) {
                    continue;
                }
                String url = text(link.get("URL"));
                if (url == null) {
                    continue;
                }
                String contentType = text(link.get("content-type"));
                boolean pdfHint = (contentType != null && contentType.toLowerCase(Locale.ROOT).contains("pdf"))
                        || url.toLowerCase(Locale.ROOT).contains(".pdf");
                if (pdfHint) {
                    addCandidate(candidates, new Candidate(url, "CROSSREF", VERSION_PUBLISHER));
                }
            }
        }
        if (message.get("resource") instanceof Map<?, ?> resource
                && resource.get("primary") instanceof Map<?, ?> primary) {
            String primaryUrl = text(primary.get("URL"));
            if (primaryUrl != null) {
                addLandingUrl(landingUrls, primaryUrl);
            }
        }
    }

    private Map<String, Object> fetchMetadataJson(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(Math.min(15000, Math.max(3000, properties.getRequestTimeoutMs()))))
                    .header("User-Agent", properties.getUserAgent())
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return null;
            }
            Map<?, ?> parsed = JsonUtils.fromJson(response.body(), Map.class);
            if (parsed == null) {
                return null;
            }
            Map<String, Object> result = new LinkedHashMap<>();
            parsed.forEach((key, value) -> result.put(String.valueOf(key), value));
            return result;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        } catch (RuntimeException | IOException ex) {
            log.debug("获取全文元数据失败 url={} error={}", url, safeMessage(ex));
            return null;
        }
    }

    private List<Map<String, Object>> parseLocationList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<?> parsed = JsonUtils.fromJson(json, List.class);
            if (parsed == null) {
                return List.of();
            }
            List<Map<String, Object>> result = new ArrayList<>();
            for (Object element : parsed) {
                if (element instanceof Map<?, ?> map) {
                    Map<String, Object> item = new LinkedHashMap<>();
                    map.forEach((key, value) -> item.put(String.valueOf(key), value));
                    result.add(item);
                }
            }
            return result;
        } catch (RuntimeException ex) {
            return List.of();
        }
    }

    private List<Candidate> sortAndDedupe(List<Candidate> candidates) {
        Map<String, Candidate> deduped = new LinkedHashMap<>();
        for (Candidate candidate : candidates) {
            if (!hasText(candidate.url())) {
                continue;
            }
            String key = normalizeUrl(candidate.url());
            deduped.putIfAbsent(key, new Candidate(candidate.url().trim(),
                    candidate.source(), candidate.versionType()));
        }
        List<Candidate> result = new ArrayList<>(deduped.values());
        result.sort(Comparator.comparingInt(candidate -> versionRank(candidate.versionType())));
        return result;
    }

    private void addCandidate(List<Candidate> candidates, Candidate candidate) {
        if (candidate != null && hasText(candidate.url())) {
            candidates.add(candidate);
        }
    }

    private void addLandingUrl(List<String> landingUrls, String url) {
        if (hasText(url) && !landingUrls.contains(url.trim())) {
            landingUrls.add(url.trim());
        }
    }

    private PdfDownloadException preferFailure(PdfDownloadException current, PdfDownloadException next) {
        if (current == null) {
            return next;
        }
        return failureRank(next.getStatus()) >= failureRank(current.getStatus()) ? next : current;
    }

    private int failureRank(String status) {
        if (STATUS_INVALID_PDF.equals(status)) {
            return 4;
        }
        if (STATUS_SUBSCRIPTION_REQUIRED.equals(status)) {
            return 3;
        }
        if (STATUS_DOWNLOAD_FAILED.equals(status)) {
            return 2;
        }
        return 1;
    }

    private int versionRank(String versionType) {
        if (VERSION_PUBLISHER.equals(versionType)) {
            return 0;
        }
        if (VERSION_REPOSITORY.equals(versionType)) {
            return 1;
        }
        if (VERSION_PREPRINT.equals(versionType)) {
            return 2;
        }
        return 1;
    }

    private String inferVersionType(String version, String hostType, String sourceName, String url) {
        String versionLower = version == null ? "" : version.toLowerCase(Locale.ROOT);
        String hostLower = hostType == null ? "" : hostType.toLowerCase(Locale.ROOT);
        String sourceLower = sourceName == null ? "" : sourceName.toLowerCase(Locale.ROOT);
        String urlLower = url == null ? "" : url.toLowerCase(Locale.ROOT);
        if (versionLower.contains("preprint") || sourceLower.contains("arxiv")
                || sourceLower.contains("biorxiv") || sourceLower.contains("medrxiv")
                || sourceLower.contains("chemrxiv") || urlLower.contains("arxiv.org")
                || urlLower.contains("biorxiv.org") || urlLower.contains("medrxiv.org")
                || urlLower.contains("chemrxiv")) {
            return VERSION_PREPRINT;
        }
        if (versionLower.contains("published") || versionLower.contains("versionofrecord")
                || versionLower.contains("version_of_record") || versionLower.contains("vor")
                || hostLower.contains("publisher")) {
            return VERSION_PUBLISHER;
        }
        if (versionLower.contains("accepted") || versionLower.contains("submitted")
                || versionLower.contains("postprint") || hostLower.contains("repository")) {
            return VERSION_REPOSITORY;
        }
        if (urlLower.contains("doi.org/10.") || urlLower.contains("pubs.") || urlLower.contains("ieee")
                || urlLower.contains("springer") || urlLower.contains("elsevier")
                || urlLower.contains("wiley") || urlLower.contains("mdpi")
                || urlLower.contains("hindawi") || urlLower.contains("sciencedirect")) {
            return VERSION_PUBLISHER;
        }
        return VERSION_REPOSITORY;
    }

    private String sourceLabel(String sourceName, String fallback) {
        if (!hasText(sourceName)) {
            return fallback;
        }
        String lower = sourceName.toLowerCase(Locale.ROOT);
        if (lower.contains("arxiv")) {
            return "ARXIV";
        }
        if (lower.contains("biorxiv")) {
            return "BIORXIV";
        }
        if (lower.contains("medrxiv")) {
            return "MEDRXIV";
        }
        if (lower.contains("chemrxiv")) {
            return "CHEMRXIV";
        }
        if (lower.contains("computer vision") || lower.contains("cvf")) {
            return "CVF";
        }
        if (lower.contains("ieee")) {
            return "IEEE";
        }
        if (lower.contains("springer")) {
            return "SPRINGER";
        }
        if (lower.contains("elsevier") || lower.contains("sciencedirect")) {
            return "ELSEVIER";
        }
        if (lower.contains("wiley")) {
            return "WILEY";
        }
        if (lower.contains("mdpi")) {
            return "MDPI";
        }
        if (lower.contains("hindawi")) {
            return "HINDAWI";
        }
        if (lower.contains("pubmed") || lower.contains("pmc")
                || lower.contains("national library of medicine")) {
            return "PMC";
        }
        if (lower.contains("repository")) {
            return "REPOSITORY";
        }
        if (lower.contains("publisher")) {
            return "PUBLISHER";
        }
        String cleaned = sourceName.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_]", "_");
        if (cleaned.length() > 40) {
            cleaned = cleaned.substring(0, 40);
        }
        return cleaned.isEmpty() ? fallback : cleaned;
    }

    private boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private byte[] readLimited(InputStream inputStream, long maxBytes) {
        try (InputStream in = inputStream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            long total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new PdfDownloadException(STATUS_DOWNLOAD_FAILED,
                            "PDF 文件超过 " + properties.getMaxSizeMb() + "MB 大小限制", false);
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (IOException ex) {
            throw new PdfDownloadException(STATUS_DOWNLOAD_FAILED,
                    "读取下载内容失败：" + safeMessage(ex), true);
        }
    }

    private boolean hasPdfMagic(byte[] bytes) {
        if (bytes.length < PDF_MAGIC.length) {
            return false;
        }
        for (int index = 0; index < PDF_MAGIC.length; index++) {
            if (bytes[index] != PDF_MAGIC[index]) {
                return false;
            }
        }
        return true;
    }

    private boolean isStructurallyValidPdf(byte[] bytes) {
        try (PDDocument document = Loader.loadPDF(bytes)) {
            if (document.getNumberOfPages() <= 0) {
                return false;
            }
            document.getPage(0).getMediaBox();
            return true;
        } catch (IOException | RuntimeException ex) {
            log.debug("PDF 结构校验失败：{}", safeMessage(ex));
            return false;
        }
    }

    private boolean isHtml(String contentType, byte[] bytes) {
        if ("text/html".equals(contentType) || "application/xhtml+xml".equals(contentType)) {
            return true;
        }
        int length = Math.min(bytes.length, 512);
        String head = new String(bytes, 0, length, StandardCharsets.UTF_8)
                .trim().toLowerCase(Locale.ROOT);
        return head.startsWith("<!doctype html") || head.startsWith("<html") || head.startsWith("<?xml");
    }

    private String resolveHtmlStatus(byte[] bytes) {
        int length = Math.min(bytes.length, MAX_HTML_SNIFF_BYTES);
        String html = new String(bytes, 0, length, StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        for (String marker : LOGIN_MARKERS) {
            if (html.contains(marker)) {
                return STATUS_SUBSCRIPTION_REQUIRED;
            }
        }
        return STATUS_INVALID_PDF;
    }

    private String resolveHtmlMessage(byte[] bytes) {
        return STATUS_SUBSCRIPTION_REQUIRED.equals(resolveHtmlStatus(bytes))
                ? "来源返回 HTML 登录或订阅页面，无法直接获取 PDF"
                : "来源返回 HTML 页面而非 PDF 文件";
    }

    private ProxySelector resolveProxySelector(String proxy) {
        if (proxy == null || proxy.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(proxy.trim().contains("://") ? proxy.trim() : "http://" + proxy.trim());
            if (uri.getHost() == null || uri.getPort() <= 0) {
                return null;
            }
            return ProxySelector.of(new InetSocketAddress(uri.getHost(), uri.getPort()));
        } catch (RuntimeException ex) {
            log.warn("引用论文下载代理配置无效，已忽略：{}", proxy);
            return null;
        }
    }

    private void closeQuietly(InputStream stream) {
        if (stream == null) {
            return;
        }
        try {
            stream.close();
        } catch (IOException ignored) {
            // 忽略关闭异常
        }
    }

    private void sleep(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private String normalizeUrl(String url) {
        int hash = url.indexOf('#');
        return (hash >= 0 ? url.substring(0, hash) : url).trim();
    }

    private String text(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String safeMessage(Throwable throwable) {
        String message = throwable == null ? null : throwable.getMessage();
        return message == null || message.isBlank() ? "未知错误" : message;
    }

    public record Candidate(String url, String source, String versionType) {
    }

    public record ResolvedPdf(PdfDownloadPayload payload, String fileSource, String versionType,
                              String sourceUrl, String finalUrl) {
    }
}
