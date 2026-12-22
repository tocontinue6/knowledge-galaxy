package com.researchos.reference.search;

import com.researchos.reference.search.AcademicModels.AcademicWork;
import com.researchos.reference.search.AcademicModels.OaLocation;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

/**
 * Unpaywall 客户端：有 DOI 时查询合法公开全文位置与开放获取状态。
 * 官方要求必须携带真实可联系邮箱（使用通用测试邮箱会返回 422），
 * 邮箱通过环境变量 UNPAYWALL_EMAIL 配置；未配置时由编排层跳过，不视为整体失败。
 */
@Component
public class UnpaywallClient {

    public static final String PROVIDER = "UNPAYWALL";

    private final AcademicSearchProperties properties;
    private final AcademicHttpClient httpClient;

    public UnpaywallClient(AcademicSearchProperties properties, AcademicHttpClient httpClient) {
        this.properties = properties;
        this.httpClient = httpClient;
    }

    public boolean isConfigured() {
        return unpaywallEmail() != null;
    }

    public Optional<AcademicWork> findByDoi(String doi) {
        String email = unpaywallEmail();
        if (doi == null || doi.isBlank()) {
            return Optional.empty();
        }
        if (email == null) {
            throw new AcademicHttpClient.ProviderException("UNPAYWALL 未配置 UNPAYWALL_EMAIL，跳过查询");
        }
        String url = baseUrl() + "/" + encodePath(doi.trim()) + "?email=" + encodeQuery(email);
        return httpClient.getJson(PROVIDER, url, null).map(this::parseWork);
    }

    private AcademicWork parseWork(JsonNode root) {
        if (root == null || !root.isObject()) {
            return null;
        }
        AcademicWork work = new AcademicWork();
        work.setSource(PROVIDER);
        work.setDoi(text(root, "doi"));
        work.setTitle(text(root, "title"));
        work.setJournal(text(root, "journal_name"));
        work.setYear(intValue(root, "year"));
        work.setOaStatus(text(root, "oa_status"));
        Boolean isOa = root.has("is_oa") && !root.get("is_oa").isNull()
                ? root.get("is_oa").asBoolean(false) : null;

        JsonNode best = root.get("best_oa_location");
        if (best != null && best.isObject()) {
            OaLocation location = parseLocation(best, isOa, text(root, "oa_status"));
            if (location != null) {
                work.getLocations().add(location);
                if (location.pdfUrl() != null) {
                    work.setOaUrl(location.pdfUrl());
                } else if (location.landingPageUrl() != null) {
                    work.setOaUrl(location.landingPageUrl());
                }
                work.setLandingPageUrl(location.landingPageUrl());
            }
        }
        JsonNode locations = root.get("oa_locations");
        if (locations != null && locations.isArray()) {
            for (JsonNode locationNode : locations) {
                OaLocation location = parseLocation(locationNode, isOa, text(root, "oa_status"));
                if (location != null && !work.getLocations().contains(location)) {
                    work.getLocations().add(location);
                }
            }
        }
        return work;
    }

    private OaLocation parseLocation(JsonNode node, Boolean isOa, String oaStatus) {
        if (node == null || !node.isObject()) {
            return null;
        }
        String pdfUrl = text(node, "url_for_pdf");
        String landing = text(node, "url");
        if (pdfUrl == null && landing == null) {
            return null;
        }
        return new OaLocation(pdfUrl, landing, null,
                text(node, "host_type"), text(node, "version"), text(node, "license"), isOa, oaStatus);
    }

    private String unpaywallEmail() {
        String email = properties.getUnpaywallEmail();
        if (email == null || email.isBlank()) {
            email = properties.getContactEmail();
        }
        return email == null || email.isBlank() ? null : email.trim();
    }

    private String text(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.isArray() || value.isObject()) {
            return null;
        }
        String text = value.asText();
        return text == null || text.isBlank() ? null : text.trim();
    }

    private Integer intValue(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || !value.isNumber()) {
            return null;
        }
        int year = value.asInt(0);
        return year > 0 ? year : null;
    }

    private String baseUrl() {
        String base = properties.getUnpaywallBaseUrl();
        if (base == null || base.isBlank()) {
            base = "https://api.unpaywall.org/v2";
        }
        base = base.trim();
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    private String encodeQuery(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private String encodePath(String value) {
        return encodeQuery(value).replace("+", "%20").replace("%2F", "/");
    }
}
