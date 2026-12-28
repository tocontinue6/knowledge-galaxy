package com.researchos.integration.zotero.client;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.integration.zotero.config.ZoteroProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Zotero Web API v3 与 OAuth 1.0a 底层客户端：
 * 只负责 HTTP 请求、OAuth HMAC-SHA1 签名、响应解析与错误映射；
 * 不记录凭证、Authorization 头与完整响应体。
 */
@Component
public class ZoteroWebApiClient {

    private static final Logger log = LoggerFactory.getLogger(ZoteroWebApiClient.class);
    private static final String API_VERSION = "3";

    private final ZoteroProperties properties;
    private final HttpClient httpClient;

    public ZoteroWebApiClient(ZoteroProperties properties) {
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getHttpTimeoutMs()))
                .build();
    }

    /** 申请临时请求令牌（OAuth 1.0a Request Token） */
    public RequestToken requestToken(String callbackUrl) {
        ensureOAuthConfigured();
        String baseUrl = trimTrailingSlash(properties.getOauthBaseUrl()) + "/oauth/request";
        // 每次重试重新生成 OAuth nonce/timestamp 与签名，避免复用被服务端拒绝
        HttpResponse<String> response = sendWithRetry("requestToken", () -> {
            Map<String, String> params = baseOAuthParams();
            params.put("oauth_callback", callbackUrl);
            String header = authorizationHeader("POST", baseUrl, params, "");
            return HttpRequest.newBuilder(URI.create(baseUrl))
                    .header("Authorization", header)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.noBody());
        });
        Map<String, String> form = parseForm(response.body());
        String token = form.get("oauth_token");
        String secret = form.get("oauth_token_secret");
        if (token == null || token.isBlank() || secret == null || secret.isBlank()) {
            throw new BusinessException(ResultCode.ZOTERO_AUTH_FAILED, "Zotero 授权初始化失败，请稍后重试");
        }
        return new RequestToken(token, secret, form.getOrDefault("oauth_callback_confirmed", "true"));
    }

    /** 用临时凭证与验证码交换访问令牌（OAuth 1.0a Access Token） */
    public AccessToken exchangeAccessToken(String requestToken, String requestSecret, String verifier) {
        ensureOAuthConfigured();
        String baseUrl = trimTrailingSlash(properties.getOauthBaseUrl()) + "/oauth/access";
        HttpResponse<String> response = sendWithRetry("exchangeAccessToken", () -> {
            Map<String, String> params = baseOAuthParams();
            params.put("oauth_token", requestToken);
            params.put("oauth_verifier", verifier);
            String header = authorizationHeader("POST", baseUrl, params, requestSecret);
            return HttpRequest.newBuilder(URI.create(baseUrl))
                    .header("Authorization", header)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.noBody());
        });
        Map<String, String> form = parseForm(response.body());
        String token = form.get("oauth_token");
        String secret = form.get("oauth_token_secret");
        if (token == null || token.isBlank() || secret == null || secret.isBlank()) {
            throw new BusinessException(ResultCode.ZOTERO_AUTH_FAILED, "Zotero 授权凭证交换失败，请重新授权");
        }
        return new AccessToken(token, secret, form.get("userID"), form.get("username"));
    }

    /** 使用 API Key（OAuth 访问令牌的 tokenSecret 即 API Key）查询当前凭证对应的 Zotero 用户信息 */
    public ZoteroKeyInfo fetchCurrentKeyByApiKey(String apiKey) {
        String baseUrl = trimTrailingSlash(properties.getApiBaseUrl()) + "/keys/current";
        HttpResponse<String> response = sendWithRetry("fetchCurrentKeyByApiKey", () ->
                HttpRequest.newBuilder(URI.create(baseUrl))
                        .header("Zotero-API-Key", apiKey)
                        .header("Zotero-API-Version", API_VERSION)
                        .header("Accept", "application/json")
                        .GET());
        return parseKeyInfo(response.body());
    }

    private void ensureOAuthConfigured() {
        if (!properties.oauthConfigured()) {
            throw new BusinessException(ResultCode.ZOTERO_AUTH_FAILED,
                    "Zotero OAuth 应用凭证未配置，请先在服务端配置 ZOTERO_CLIENT_KEY 与 ZOTERO_CLIENT_SECRET");
        }
    }

    private Map<String, String> baseOAuthParams() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("oauth_consumer_key", properties.getClientKey());
        params.put("oauth_nonce", UUID.randomUUID().toString().replace("-", ""));
        params.put("oauth_signature_method", "HMAC-SHA1");
        params.put("oauth_timestamp", String.valueOf(Instant.now().getEpochSecond()));
        params.put("oauth_version", "1.0");
        return params;
    }

    /** 生成 OAuth 1.0a Authorization 头（HMAC-SHA1 签名） */
    private String authorizationHeader(String method, String baseUrl, Map<String, String> oauthParams,
                                       String tokenSecret) {
        String signature = sign(method, baseUrl, oauthParams, tokenSecret);
        StringBuilder header = new StringBuilder("OAuth ");
        boolean first = true;
        for (Map.Entry<String, String> entry : oauthParams.entrySet()) {
            if (!first) {
                header.append(", ");
            }
            first = false;
            header.append(percentEncode(entry.getKey())).append("=\"")
                    .append(percentEncode(entry.getValue())).append('"');
        }
        header.append(", oauth_signature=\"").append(percentEncode(signature)).append('"');
        return header.toString();
    }

    private String sign(String method, String baseUrl, Map<String, String> oauthParams, String tokenSecret) {
        TreeMap<String, String> sorted = new TreeMap<>(oauthParams);
        StringBuilder normalized = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            if (!first) {
                normalized.append('&');
            }
            first = false;
            normalized.append(percentEncode(entry.getKey())).append('=')
                    .append(percentEncode(entry.getValue()));
        }
        String baseString = method.toUpperCase() + "&" + percentEncode(baseUrl) + "&"
                + percentEncode(normalized.toString());
        String signingKey = percentEncode(properties.getClientSecret()) + "&"
                + percentEncode(tokenSecret == null ? "" : tokenSecret);
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(signingKey.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            return Base64.getEncoder().encodeToString(mac.doFinal(baseString.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new BusinessException(ResultCode.ZOTERO_API_ERROR, "Zotero 请求签名失败");
        }
    }

    /** RFC 3986 百分号编码：只保留字母数字与 - . _ ~ */
    private static String percentEncode(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder encoded = new StringBuilder();
        for (byte raw : value.getBytes(StandardCharsets.UTF_8)) {
            int code = raw & 0xFF;
            char ch = (char) code;
            if ((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9')
                    || ch == '-' || ch == '.' || ch == '_' || ch == '~') {
                encoded.append(ch);
            } else {
                encoded.append('%').append(String.format("%02X", code));
            }
        }
        return encoded.toString();
    }

    /**
     * OAuth 与凭证查询请求：阿里云北京到 Zotero CloudFront 偶发超时/连接中断，
     * 单次超时改为总预算内最多 3 次尝试（每次超时按配置折半），且每次重建请求以便重新建立连接。
     */
    private HttpResponse<String> sendWithRetry(String action, Supplier<HttpRequest.Builder> requestSupplier) {
        int maxAttempts = 3;
        long perAttemptTimeoutMs = Math.max(3000L, properties.getHttpTimeoutMs() / 2L);
        for (int attempt = 1; ; attempt++) {
            HttpRequest request = requestSupplier.get()
                    .timeout(Duration.ofMillis(perAttemptTimeoutMs))
                    .build();
            try {
                HttpResponse<String> response = httpClient.send(request,
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    return response;
                }
                log.warn("Zotero API 调用失败 action={} status={}", action, status);
                if (status == 401 || status == 403) {
                    throw new BusinessException(ResultCode.ZOTERO_AUTH_FAILED, "Zotero 授权无效或已失效，请重新授权");
                }
                if (status == 429) {
                    throw new BusinessException(ResultCode.ZOTERO_RATE_LIMITED, "Zotero 服务限流，请稍后重试");
                }
                if (status == 404) {
                    throw new BusinessException(ResultCode.NOT_FOUND, "Zotero 资源不存在");
                }
                throw new BusinessException(ResultCode.ZOTERO_API_ERROR, "Zotero 服务暂时不可用（" + status + "）");
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new BusinessException(ResultCode.ZOTERO_API_ERROR, "Zotero 请求被中断，请稍后重试");
            } catch (IOException ex) {
                if (attempt < maxAttempts) {
                    log.warn("Zotero API 网络异常，准备重试 action={} cause={} attempt={}",
                            action, ex.getClass().getSimpleName(), attempt);
                    sleepQuietly(400L * attempt);
                    continue;
                }
                log.warn("Zotero API 网络异常 action={} cause={} attempts={}",
                        action, ex.getClass().getSimpleName(), attempt);
                throw new BusinessException(ResultCode.ZOTERO_API_ERROR, "无法连接 Zotero 服务，请检查网络后重试");
            }
        }
    }

    private static Map<String, String> parseForm(String body) {
        Map<String, String> form = new LinkedHashMap<>();
        if (body == null || body.isBlank()) {
            return form;
        }
        for (String pair : body.trim().split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int idx = pair.indexOf('=');
            String key = idx >= 0 ? pair.substring(0, idx) : pair;
            String value = idx >= 0 ? pair.substring(idx + 1) : "";
            form.put(URLDecoder.decode(key, StandardCharsets.UTF_8),
                    URLDecoder.decode(value, StandardCharsets.UTF_8));
        }
        return form;
    }

    private static ZoteroKeyInfo parseKeyInfo(String body) {
        Object parsed = JsonUtils.fromJson(body, Object.class);
        if (!(parsed instanceof Map<?, ?> map)) {
            throw new BusinessException(ResultCode.ZOTERO_API_ERROR, "Zotero 用户信息解析失败");
        }
        Object userIdRaw = map.get("userID");
        String userId = userIdRaw == null ? "" : String.valueOf(userIdRaw);
        if (userId.isBlank()) {
            throw new BusinessException(ResultCode.ZOTERO_API_ERROR, "Zotero 用户信息缺少用户标识");
        }
        Object usernameRaw = map.get("username");
        String username = usernameRaw == null ? null : String.valueOf(usernameRaw);
        boolean libraryRead = false;
        boolean libraryWrite = false;
        boolean files = false;
        Object accessObj = map.get("access");
        if (accessObj instanceof Map<?, ?> access) {
            Object userObj = access.get("user");
            if (userObj instanceof Map<?, ?> user) {
                libraryRead = Boolean.TRUE.equals(user.get("library"));
                libraryWrite = Boolean.TRUE.equals(user.get("write"));
                files = Boolean.TRUE.equals(user.get("files"));
            }
        }
        List<String> scopes = new ArrayList<>();
        if (libraryRead) {
            scopes.add("library:read");
        }
        if (libraryWrite) {
            scopes.add("library:write");
        }
        if (files) {
            scopes.add("files");
        }
        if (scopes.isEmpty()) {
            scopes.add("library:read");
        }
        return new ZoteroKeyInfo(userId, username, libraryRead, libraryWrite, files,
                String.join(",", scopes));
    }

    private static String trimTrailingSlash(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    /**
     * 通用 Web API GET 请求：支持 OAuth 1.0a 与 API Key 两种凭证，
     * 429/5xx/网络异常最多重试 3 次（尊重 Retry-After），401/403 不重试。
     * query 参数参与 OAuth 签名，URL 中使用 RFC3986 编码。
     */
    public ApiResponse get(ZoteroCredential credential, String path, Map<String, String> query) {
        return get(credential, path, query, Map.of());
    }

    /** 通用 GET，支持附加请求头（如增量同步的 If-Modified-Since-Version） */
    public ApiResponse get(ZoteroCredential credential, String path, Map<String, String> query,
                           Map<String, String> extraHeaders) {
        if (credential == null || credential.type() == null) {
            throw new BusinessException(ResultCode.ZOTERO_NOT_CONNECTED, "Zotero 连接凭证无效，请重新授权");
        }
        String baseUrl = trimTrailingSlash(properties.getApiBaseUrl()) + path;
        Map<String, String> safeQuery = new LinkedHashMap<>();
        if (query != null) {
            query.forEach((key, value) -> {
                if (key != null && value != null) {
                    safeQuery.put(key, value);
                }
            });
        }
        Map<String, String> safeHeaders = extraHeaders == null ? Map.of() : extraHeaders;
        int maxAttempts = 3;
        for (int attempt = 1; ; attempt++) {
            HttpRequest request = buildApiGetRequest(credential, baseUrl, safeQuery, safeHeaders);
            try {
                HttpResponse<String> response = httpClient.send(request,
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    int total = parseIntHeader(response, "Total-Results", -1);
                    Long version = parseLongHeader(response, "Last-Modified-Version");
                    return new ApiResponse(response.body(), total, version);
                }
                // 增量同步携带 If-Modified-Since-Version，库内无变更时 Zotero 返回 304：
                // 这不是错误，按空变更集合与库版本头返回，保留原有游标。
                if (status == 304) {
                    Long version = parseLongHeader(response, "Last-Modified-Version");
                    return new ApiResponse("[]", 0, version);
                }
                if ((status == 429 || status >= 500) && attempt < maxAttempts) {
                    log.warn("Zotero API 暂时失败，准备重试 action=get path={} status={} attempt={}",
                            path, status, attempt);
                    sleepBackoff(response, attempt);
                    continue;
                }
                log.warn("Zotero API 调用失败 action=get path={} status={}", path, status);
                throw mapApiError(status);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new BusinessException(ResultCode.ZOTERO_API_ERROR, "Zotero 请求被中断，请稍后重试");
            } catch (IOException ex) {
                if (attempt < maxAttempts) {
                    sleepBackoff(null, attempt);
                    continue;
                }
                log.warn("Zotero API 网络异常 action=get path={} cause={}", path, ex.getClass().getSimpleName());
                throw new BusinessException(ResultCode.ZOTERO_API_ERROR, "无法连接 Zotero 服务，请检查网络后重试");
            }
        }
    }

    private HttpRequest buildApiGetRequest(ZoteroCredential credential, String baseUrl,
                                           Map<String, String> query, Map<String, String> extraHeaders) {
        String url = baseUrl;
        if (!query.isEmpty()) {
            String queryString = query.entrySet().stream()
                    .map(entry -> percentEncode(entry.getKey()) + "=" + percentEncode(entry.getValue()))
                    .collect(Collectors.joining("&"));
            url = baseUrl + "?" + queryString;
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(properties.getHttpTimeoutMs()))
                .header("Zotero-API-Version", API_VERSION)
                .header("Accept", "application/json")
                .GET();
        if (extraHeaders != null) {
            extraHeaders.forEach((key, value) -> {
                if (key != null && !key.isBlank() && value != null) {
                    builder.header(key, value);
                }
            });
        }
        // Zotero Web API v3 不要求逐请求 OAuth 签名：OAuth 1.0a 访问令牌的 tokenSecret 即 API Key
        if (ZoteroCredential.TYPE_API_KEY.equals(credential.type())) {
            if (credential.apiKey() == null || credential.apiKey().isBlank()) {
                throw new BusinessException(ResultCode.ZOTERO_NOT_CONNECTED, "Zotero 连接凭证无效，请重新授权");
            }
            builder.header("Zotero-API-Key", credential.apiKey());
        } else {
            if (credential.secret() == null || credential.secret().isBlank()) {
                throw new BusinessException(ResultCode.ZOTERO_NOT_CONNECTED, "Zotero 连接凭证无效，请重新授权");
            }
            builder.header("Zotero-API-Key", credential.secret());
        }
        return builder.build();
    }

    private BusinessException mapApiError(int status) {
        if (status == 401) {
            return new BusinessException(ResultCode.ZOTERO_AUTH_FAILED, "Zotero 授权无效或已失效，请重新授权");
        }
        if (status == 403) {
            return new BusinessException(ResultCode.ZOTERO_PERMISSION_DENIED, "Zotero 授权权限不足，请检查授权范围");
        }
        if (status == 404) {
            return new BusinessException(ResultCode.NOT_FOUND, "Zotero 资源不存在");
        }
        if (status == 429) {
            return new BusinessException(ResultCode.ZOTERO_RATE_LIMITED, "Zotero 服务限流，请稍后重试");
        }
        return new BusinessException(ResultCode.ZOTERO_API_ERROR, "Zotero 服务暂时不可用（" + status + "）");
    }

    private void sleepBackoff(HttpResponse<String> response, int attempt) {
        long delayMs = 500L * attempt;
        if (response != null) {
            String retryAfter = response.headers().firstValue("Retry-After").orElse(null);
            if (retryAfter != null && !retryAfter.isBlank()) {
                try {
                    delayMs = Math.min(Long.parseLong(retryAfter.trim()) * 1000L, 10000L);
                } catch (NumberFormatException ignored) {
                    // 非数字 Retry-After 按默认退避处理
                }
            }
        }
        try {
            Thread.sleep(Math.max(delayMs, 200L));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static int parseIntHeader(HttpResponse<String> response, String name, int fallback) {
        String value = response.headers().firstValue(name).orElse(null);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static Long parseLongHeader(HttpResponse<String> response, String name) {
        String value = response.headers().firstValue(name).orElse(null);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.valueOf(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /**
     * 下载附件二进制（PDF 等）：支持 OAuth 与 API Key 凭证；
     * Zotero 附件接口通常返回 302 跳转到对象存储下载地址，需跟随重定向且不向外部存储转发 API Key；
     * 超过 maxBytes 直接拒绝，429/5xx/网络异常最多重试 3 次。
     */
    public byte[] downloadBytes(ZoteroCredential credential, String path, long maxBytes) {
        if (credential == null || credential.type() == null) {
            throw new BusinessException(ResultCode.ZOTERO_NOT_CONNECTED, "Zotero 连接凭证无效，请重新授权");
        }
        String baseUrl = trimTrailingSlash(properties.getApiBaseUrl()) + path;
        int maxAttempts = 3;
        for (int attempt = 1; ; attempt++) {
            try {
                HttpResponse<byte[]> response = sendDownloadFollowingRedirects(credential, baseUrl);
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    byte[] body = response.body();
                    if (body == null) {
                        return new byte[0];
                    }
                    if (body.length > maxBytes) {
                        throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "附件超过大小限制");
                    }
                    return body;
                }
                if ((status == 429 || status >= 500) && attempt < maxAttempts) {
                    log.warn("Zotero 附件下载暂时失败，准备重试 path={} status={} attempt={}",
                            path, status, attempt);
                    sleepQuietly(500L * attempt);
                    continue;
                }
                log.warn("Zotero 附件下载失败 path={} status={}", path, status);
                throw mapApiError(status);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new BusinessException(ResultCode.ZOTERO_API_ERROR, "Zotero 请求被中断，请稍后重试");
            } catch (IOException ex) {
                if (attempt < maxAttempts) {
                    sleepQuietly(500L * attempt);
                    continue;
                }
                log.warn("Zotero 附件下载网络异常 path={} cause={}", path, ex.getClass().getSimpleName());
                throw new BusinessException(ResultCode.ZOTERO_API_ERROR, "无法连接 Zotero 服务，请检查网络后重试");
            }
        }
    }

    /** 跟随 301/302/303/307/308 重定向下载附件，最多 5 跳；跨域名跳转不携带 Zotero 凭证头 */
    private HttpResponse<byte[]> sendDownloadFollowingRedirects(ZoteroCredential credential, String initialUrl)
            throws IOException, InterruptedException {
        URI original = URI.create(initialUrl);
        URI current = original;
        HttpResponse<byte[]> response = null;
        for (int hop = 0; hop <= 5; hop++) {
            boolean sameHost = current.getHost() != null
                    && current.getHost().equalsIgnoreCase(original.getHost());
            HttpRequest request = buildApiDownloadRequest(credential, current.toString(), sameHost);
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            int status = response.statusCode();
            boolean redirect = status == 301 || status == 302 || status == 303
                    || status == 307 || status == 308;
            if (!redirect) {
                return response;
            }
            String location = response.headers().firstValue("Location").orElse(null);
            if (location == null || location.isBlank()) {
                return response;
            }
            current = current.resolve(location.trim());
            log.info("Zotero 附件下载重定向 hop={} status={} host={}", hop + 1, status, current.getHost());
        }
        return response;
    }

    private HttpRequest buildApiDownloadRequest(ZoteroCredential credential, String url, boolean includeCredential) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(properties.getHttpTimeoutMs()))
                .header("Accept", "application/pdf, */*")
                .GET();
        if (!includeCredential) {
            return builder.build();
        }
        builder.header("Zotero-API-Version", API_VERSION);
        // 同 get：OAUTH1 凭证使用 tokenSecret 作为 Zotero-API-Key
        if (ZoteroCredential.TYPE_API_KEY.equals(credential.type())) {
            if (credential.apiKey() == null || credential.apiKey().isBlank()) {
                throw new BusinessException(ResultCode.ZOTERO_NOT_CONNECTED, "Zotero 连接凭证无效，请重新授权");
            }
            builder.header("Zotero-API-Key", credential.apiKey());
        } else {
            if (credential.secret() == null || credential.secret().isBlank()) {
                throw new BusinessException(ResultCode.ZOTERO_NOT_CONNECTED, "Zotero 连接凭证无效，请重新授权");
            }
            builder.header("Zotero-API-Key", credential.secret());
        }
        return builder.build();
    }

    private void sleepQuietly(long delayMs) {
        try {
            Thread.sleep(Math.max(delayMs, 200L));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /** Zotero 连接凭证：OAuth 访问令牌对或手动 API Key */
    public record ZoteroCredential(String type, String token, String secret, String apiKey) {
        public static final String TYPE_OAUTH1 = "OAUTH1";
        public static final String TYPE_API_KEY = "API_KEY";
    }

    /** Web API 响应：原始 JSON 体 + 分页总数与库版本头 */
    public record ApiResponse(String body, int totalResults, Long lastModifiedVersion) {
    }

    /** OAuth 临时请求令牌 */
    public record RequestToken(String token, String secret, String callbackConfirmed) {
    }

    /** OAuth 访问令牌（userID/username 可能为空，以 /keys/current 结果为准） */
    public record AccessToken(String token, String secret, String userId, String username) {
    }

    /** 当前凭证对应的 Zotero 用户信息与权限范围 */
    public record ZoteroKeyInfo(String userId, String username, boolean libraryRead,
                                boolean libraryWrite, boolean files, String scopeSummary) {
    }
}
