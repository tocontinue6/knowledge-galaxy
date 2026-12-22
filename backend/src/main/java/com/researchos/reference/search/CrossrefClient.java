package com.researchos.reference.search;

import com.researchos.reference.search.AcademicModels.AcademicWork;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Crossref REST API 客户端：有 DOI 精确查询，无 DOI 按标题检索。
 * 官方文档核对（2026-12）：GET /works/{doi} 与 /works?query.title=...，可通过 mailto 进入礼貌池；
 * 返回 429 时需退避重试（本机直连实测会触发 429，可通过代理/联系邮箱缓解）。
 */
@Component
public class CrossrefClient {

    public static final String PROVIDER = "CROSSREF";
    private static final String SELECT_FIELDS =
            "DOI,title,author,issued,published-print,published-online,container-title,abstract";
    private static final Pattern TAG_PATTERN = Pattern.compile("<[^>]+>");

    private final AcademicSearchProperties properties;
    private final AcademicHttpClient httpClient;

    public CrossrefClient(AcademicSearchProperties properties, AcademicHttpClient httpClient) {
        this.properties = properties;
        this.httpClient = httpClient;
    }

    public Optional<AcademicWork> findByDoi(String doi) {
        if (doi == null || doi.isBlank()) {
            return Optional.empty();
        }
        String url = baseUrl() + "/works/" + encodePath(doi.trim()) + mailtoSuffix("?");
        return httpClient.getJson(PROVIDER, url, null).map(this::toWork);
    }

    public List<AcademicWork> searchByTitle(String title, int rows) {
        if (title == null || title.isBlank()) {
            return List.of();
        }
        StringBuilder url = new StringBuilder(baseUrl())
                .append("/works?query.title=").append(encodeQuery(title))
                .append("&rows=").append(Math.max(1, Math.min(rows, 10)))
                .append("&select=").append(encodeQuery(SELECT_FIELDS));
        String mailto = properties.getContactEmail();
        if (mailto != null && !mailto.isBlank()) {
            url.append("&mailto=").append(encodeQuery(mailto.trim()));
        }
        Optional<JsonNode> response = httpClient.getJson(PROVIDER, url.toString(), null);
        List<AcademicWork> works = new ArrayList<>();
        response.ifPresent(root -> {
            JsonNode message = root.get("message");
            JsonNode items = message == null ? null : message.get("items");
            if (items != null && items.isArray()) {
                for (JsonNode item : items) {
                    AcademicWork work = parseWork(item);
                    if (work != null) {
                        works.add(work);
                    }
                }
            }
        });
        return works;
    }

    private AcademicWork toWork(JsonNode root) {
        if (root == null) {
            return null;
        }
        JsonNode message = root.get("message");
        return message == null ? null : parseWork(message);
    }

    private AcademicWork parseWork(JsonNode item) {
        if (item == null) {
            return null;
        }
        AcademicWork work = new AcademicWork();
        work.setSource(PROVIDER);
        String doi = text(item, "DOI");
        work.setDoi(doi);
        work.setExternalId(doi);
        work.setTitle(firstArrayText(item.get("title")));
        work.setJournal(firstArrayText(item.get("container-title")));
        work.setYear(extractCrossrefYear(item));
        work.setAuthors(parseAuthors(item.get("author")));
        work.setAbstractText(cleanJatsAbstract(text(item, "abstract")));
        return work;
    }

    private Integer extractCrossrefYear(JsonNode item) {
        for (String field : List.of("issued", "published-print", "published-online")) {
            JsonNode date = item.get(field);
            if (date == null) {
                continue;
            }
            JsonNode parts = date.get("date-parts");
            if (parts != null && parts.isArray() && !parts.isEmpty()) {
                JsonNode first = parts.get(0);
                if (first != null && first.isArray() && !first.isEmpty()) {
                    int year = first.get(0).asInt(0);
                    if (year > 0) {
                        return year;
                    }
                }
            }
        }
        return null;
    }

    private List<String> parseAuthors(JsonNode authorsNode) {
        List<String> authors = new ArrayList<>();
        if (authorsNode == null || !authorsNode.isArray()) {
            return authors;
        }
        for (JsonNode author : authorsNode) {
            String given = text(author, "given");
            String family = text(author, "family");
            String name = text(author, "name");
            String display;
            if (family != null && given != null) {
                display = given + " " + family;
            } else if (family != null) {
                display = family;
            } else if (name != null) {
                display = name;
            } else {
                display = given;
            }
            if (display != null && !display.isBlank()) {
                authors.add(display.trim());
            }
        }
        return authors;
    }

    private String cleanJatsAbstract(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = TAG_PATTERN.matcher(raw).replaceAll(" ");
        value = value.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
                .replace("&quot;", "\"").replace("&apos;", "'").replace("&#x2019;", "'")
                .replace("&nbsp;", " ");
        value = value.replaceAll("\\s+", " ").trim();
        return value.isEmpty() ? null : value;
    }

    private String firstArrayText(JsonNode arrayNode) {
        if (arrayNode == null || !arrayNode.isArray() || arrayNode.isEmpty()) {
            return null;
        }
        JsonNode first = arrayNode.get(0);
        if (first == null || first.isNull()) {
            return null;
        }
        String value = first.asText();
        return value == null || value.isBlank() ? null : value.trim();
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

    private String mailtoSuffix(String prefix) {
        String mailto = properties.getContactEmail();
        if (mailto == null || mailto.isBlank()) {
            return "";
        }
        return prefix + "mailto=" + encodeQuery(mailto.trim());
    }

    private String baseUrl() {
        return trimTrailingSlash(properties.getCrossrefBaseUrl(), "https://api.crossref.org");
    }

    private String encodeQuery(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private String encodePath(String value) {
        return encodeQuery(value).replace("+", "%20").replace("%2F", "/");
    }

    private String trimTrailingSlash(String value, String fallback) {
        String base = value == null || value.isBlank() ? fallback : value.trim();
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }
}
