package com.researchos.reference.search;

import com.researchos.reference.search.AcademicModels.AcademicWork;
import com.researchos.reference.search.AcademicModels.OaLocation;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Semantic Scholar Graph API 客户端：Crossref/OpenAlex 仍无法确认时的补充检索。
 * 官方说明：匿名共享池限额较低（实测 /paper/search 无 Key 易返回 429），
 * 可通过环境变量配置 x-api-key 提高限额；本类对 429 有限重试，失败由编排层降级。
 */
@Component
public class SemanticScholarClient {

    public static final String PROVIDER = "SEMANTIC_SCHOLAR";
    private static final String FIELDS =
            "title,abstract,authors,year,venue,externalIds,openAccessPdf";

    private final AcademicSearchProperties properties;
    private final AcademicHttpClient httpClient;

    public SemanticScholarClient(AcademicSearchProperties properties, AcademicHttpClient httpClient) {
        this.properties = properties;
        this.httpClient = httpClient;
    }

    public Optional<AcademicWork> findByDoi(String doi) {
        if (doi == null || doi.isBlank()) {
            return Optional.empty();
        }
        String url = baseUrl() + "/paper/DOI:" + encodePath(doi.trim()) + "?fields=" + encodeQuery(FIELDS);
        return httpClient.getJson(PROVIDER, url, authHeaders()).map(this::parseWork);
    }

    public List<AcademicWork> search(String title, int limit) {
        if (title == null || title.isBlank()) {
            return List.of();
        }
        String url = baseUrl() + "/paper/search?query=" + encodeQuery(title.trim())
                + "&limit=" + Math.max(1, Math.min(limit, 10))
                + "&fields=" + encodeQuery(FIELDS);
        Optional<JsonNode> response = httpClient.getJson(PROVIDER, url, authHeaders());
        List<AcademicWork> works = new ArrayList<>();
        response.ifPresent(root -> {
            JsonNode data = root.get("data");
            if (data != null && data.isArray()) {
                for (JsonNode item : data) {
                    AcademicWork work = parseWork(item);
                    if (work != null) {
                        works.add(work);
                    }
                }
            }
        });
        return works;
    }

    private AcademicWork parseWork(JsonNode item) {
        if (item == null || !item.isObject()) {
            return null;
        }
        AcademicWork work = new AcademicWork();
        work.setSource(PROVIDER);
        work.setExternalId(text(item, "paperId"));
        work.setTitle(text(item, "title"));
        work.setYear(intValue(item, "year"));
        work.setJournal(text(item, "venue"));
        work.setAbstractText(text(item, "abstract"));
        List<String> authors = new ArrayList<>();
        JsonNode authorsNode = item.get("authors");
        if (authorsNode != null && authorsNode.isArray()) {
            for (JsonNode author : authorsNode) {
                String name = text(author, "name");
                if (name != null && !name.isBlank()) {
                    authors.add(name.trim());
                }
            }
        }
        work.setAuthors(authors);
        JsonNode externalIds = item.get("externalIds");
        if (externalIds != null && externalIds.isObject()) {
            work.setDoi(text(externalIds, "DOI"));
        }
        JsonNode oaPdf = item.get("openAccessPdf");
        if (oaPdf != null && oaPdf.isObject()) {
            String pdfUrl = text(oaPdf, "url");
            if (pdfUrl != null) {
                work.setOaUrl(pdfUrl);
                work.getLocations().add(new OaLocation(pdfUrl, null, "Semantic Scholar OpenAccessPdf",
                        null, null, text(oaPdf, "license"), true, null));
            }
        }
        return work;
    }

    private Map<String, String> authHeaders() {
        String apiKey = properties.getSemanticScholarApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            return Map.of();
        }
        return Map.of("x-api-key", apiKey.trim());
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
        String base = properties.getSemanticScholarBaseUrl();
        if (base == null || base.isBlank()) {
            base = "https://api.semanticscholar.org/graph/v1";
        }
        base = base.trim();
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    private String encodeQuery(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private String encodePath(String value) {
        return encodeQuery(value).replace("+", "%20").replace("%2F", "/").replace("%3A", ":");
    }
}
