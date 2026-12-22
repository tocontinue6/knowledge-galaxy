package com.researchos.auth.oauth;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Google / GitHub OAuth2 协议客户端：授权地址拼接、code 换 token、读取用户资料与邮箱。
 * 只记录状态码与提供方，不记录 code、token 与响应体。
 */
@Component
public class OAuth2Client {

    private static final Logger log = LoggerFactory.getLogger(OAuth2Client.class);
    private static final String USER_AGENT = "ResearchOS";

    private final OAuth2Properties properties;
    private final HttpClient httpClient;

    public OAuth2Client(OAuth2Properties properties) {
        this.properties = properties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getHttpTimeoutMs()))
                .build();
    }

    /** 拼接第三方授权页地址（标准 OAuth2 授权码模式） */
    public String buildAuthorizeUrl(String providerName, OAuth2Properties.Provider provider, String state) {
        String base = provider.getAuthorizeUrl();
        StringBuilder url = new StringBuilder(base);
        url.append(base.contains("?") ? "&" : "?")
                .append("client_id=").append(encode(provider.getClientId()))
                .append("&redirect_uri=").append(encode(provider.getRedirectUri()))
                .append("&response_type=code")
                .append("&scope=").append(encode(provider.getScope()))
                .append("&state=").append(encode(state));
        return url.toString();
    }

    /** 用授权码换取访问令牌并读取用户资料 */
    public OAuth2UserInfo fetchUserInfo(String providerName, OAuth2Properties.Provider provider, String code) {
        String accessToken = exchangeAccessToken(providerName, provider, code);
        Map<?, ?> user = getJson(providerName, provider.getUserinfoUrl(), accessToken);
        if ("google".equals(providerName)) {
            return parseGoogle(user);
        }
        if ("github".equals(providerName)) {
            return parseGithub(providerName, provider, user, accessToken);
        }
        throw new BusinessException(ResultCode.OAUTH2_AUTH_FAILED, "不支持的第三方登录方式");
    }

    private String exchangeAccessToken(String providerName, OAuth2Properties.Provider provider, String code) {
        String form = "grant_type=authorization_code"
                + "&code=" + encode(code)
                + "&redirect_uri=" + encode(provider.getRedirectUri())
                + "&client_id=" + encode(provider.getClientId())
                + "&client_secret=" + encode(provider.getClientSecret());
        HttpRequest request = HttpRequest.newBuilder(URI.create(provider.getTokenUrl()))
                .timeout(Duration.ofMillis(properties.getHttpTimeoutMs()))
                .header("Accept", "application/json")
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("User-Agent", USER_AGENT)
                .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = send(request, providerName, "exchangeToken");
        Map<?, ?> body = parseObject(providerName, response.body());
        String token = stringValue(body.get("access_token"));
        if (token == null || token.isBlank()) {
            log.warn("OAuth2 令牌响应缺少 access_token provider={}", providerName);
            throw new BusinessException(ResultCode.OAUTH2_AUTH_FAILED,
                    providerLabel(providerName) + " 授权失败，请重新授权");
        }
        return token;
    }

    private OAuth2UserInfo parseGoogle(Map<?, ?> user) {
        String sub = stringValue(user.get("sub"));
        if (sub == null || sub.isBlank()) {
            throw new BusinessException(ResultCode.OAUTH2_AUTH_FAILED, "Google 用户信息缺少用户标识");
        }
        String email = isTrue(user.get("email_verified")) ? stringValue(user.get("email")) : null;
        String name = stringValue(user.get("name"));
        String username = email != null && !email.isBlank() ? email : name;
        return new OAuth2UserInfo(sub, username, email, name);
    }

    private OAuth2UserInfo parseGithub(String providerName, OAuth2Properties.Provider provider,
                                      Map<?, ?> user, String accessToken) {
        String id = stringValue(user.get("id"));
        if (id == null || id.isBlank()) {
            throw new BusinessException(ResultCode.OAUTH2_AUTH_FAILED, "GitHub 用户信息缺少用户标识");
        }
        String login = stringValue(user.get("login"));
        String name = stringValue(user.get("name"));
        String email = fetchGithubEmail(providerName, provider, accessToken);
        String username = login != null && !login.isBlank() ? login : email;
        String displayName = name != null && !name.isBlank() ? name : username;
        return new OAuth2UserInfo(id, username, email, displayName);
    }

    /** GitHub 邮箱需单独查询：优先取 primary 且 verified 的邮箱，其次任一 verified 邮箱 */
    private String fetchGithubEmail(String providerName, OAuth2Properties.Provider provider, String accessToken) {
        if (provider.getEmailsUrl() == null || provider.getEmailsUrl().isBlank()) {
            return null;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(provider.getEmailsUrl()))
                    .timeout(Duration.ofMillis(properties.getHttpTimeoutMs()))
                    .header("Authorization", "Bearer " + accessToken)
                    .header("Accept", "application/json")
                    .header("User-Agent", USER_AGENT)
                    .GET()
                    .build();
            HttpResponse<String> response = send(request, providerName, "fetchEmails");
            Object parsed = JsonUtils.fromJson(response.body(), Object.class);
            if (!(parsed instanceof List<?> list)) {
                return null;
            }
            String firstVerified = null;
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> entry)) {
                    continue;
                }
                if (!isTrue(entry.get("verified"))) {
                    continue;
                }
                String email = stringValue(entry.get("email"));
                if (email == null || email.isBlank()) {
                    continue;
                }
                if (isTrue(entry.get("primary"))) {
                    return email;
                }
                if (firstVerified == null) {
                    firstVerified = email;
                }
            }
            return firstVerified;
        } catch (BusinessException ex) {
            log.warn("GitHub 邮箱读取失败，按无邮箱继续登录 provider={}", providerName);
            return null;
        }
    }

    private Map<?, ?> getJson(String providerName, String url, String accessToken) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(properties.getHttpTimeoutMs()))
                .header("Authorization", "Bearer " + accessToken)
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .GET()
                .build();
        HttpResponse<String> response = send(request, providerName, "fetchUserInfo");
        return parseObject(providerName, response.body());
    }

    private HttpResponse<String> send(HttpRequest request, String providerName, String action) {
        try {
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = response.statusCode();
            if (status >= 200 && status < 300) {
                return response;
            }
            log.warn("OAuth2 请求失败 provider={} action={} status={}", providerName, action, status);
            throw new BusinessException(ResultCode.OAUTH2_AUTH_FAILED,
                    providerLabel(providerName) + " 授权失败，请重新授权");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ResultCode.OAUTH2_AUTH_FAILED, "授权请求被中断，请稍后重试");
        } catch (IOException ex) {
            log.warn("OAuth2 网络异常 provider={} action={} cause={}",
                    providerName, action, ex.getClass().getSimpleName());
            throw new BusinessException(ResultCode.OAUTH2_AUTH_FAILED,
                    "无法连接 " + providerLabel(providerName) + " 服务，请检查网络后重试");
        }
    }

    private Map<?, ?> parseObject(String providerName, String body) {
        Object parsed = JsonUtils.fromJson(body, Object.class);
        if (!(parsed instanceof Map<?, ?> map)) {
            throw new BusinessException(ResultCode.OAUTH2_AUTH_FAILED,
                    providerLabel(providerName) + " 用户信息解析失败");
        }
        return map;
    }

    private static String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static boolean isTrue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        return value != null && "true".equalsIgnoreCase(String.valueOf(value));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static String providerLabel(String providerName) {
        return switch (providerName) {
            case "google" -> "Google";
            case "github" -> "GitHub";
            default -> providerName;
        };
    }

    /** 第三方返回的用户身份信息 */
    public record OAuth2UserInfo(
            String providerUserId,
            String username,
            String email,
            String displayName
    ) {
    }
}
