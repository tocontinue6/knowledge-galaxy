package com.researchos.reference.search;

import com.researchos.reference.search.AcademicModels.AcademicWork;
import com.researchos.reference.search.AcademicModels.OaLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * OpenAlex 客户端：补充开放获取状态、全文位置与摘要，并在 Crossref 未定位到结果时支持标题检索。
 * 官方限流：每日 100,000 次、约 10 次/秒；建议带 mailto 或 api_key 进入礼貌池。
 */
@Component
public class OpenAlexClient {

    public static final String PROVIDER = "OPENALEX";
    private static final Logger log = LoggerFactory.getLogger(OpenAlexClient.class);
    private static final String SEARCH_SELECT =
            "id,doi,title,display_name,publication_year,open_access,best_oa_location,locations,"
                    + "authorships,primary_location,abstract_inverted_index";
    private static final int MAX_ABSTRACT_WORDS = 2000;

    private final AcademicSearchProperties properties;
    private final AcademicHttpClient httpClient;
    private final AtomicBoolean configLogged = new AtomicBoolean(false);

    public OpenAlexClient(AcademicSearchProperties properties, AcademicHttpClient httpClient) {
        this.properties = properties;
        this.httpClient = httpClient;
    }

    public Optional<AcademicWork> findByDoi(String doi) {
        if (doi == null || doi.isBlank()) {
            return Optional.empty();
        }
        logConfigIfNeeded();
        String url = baseUrl() + "/works/https://doi.org/" + encodePath(doi.trim()) + commonParams("?");
        return httpClient.getJson(PROVIDER, url, null).map(this::parseWork);
    }

    public List<AcademicWork> searchByTitle(String title, int perPage) {
        if (title == null || title.isBlank()) {
            return List.of();
        }
        logConfigIfNeeded();
        String url = baseUrl() + "/works?search=" + encodeQuery(title.trim())
                + "&per-page=" + Math.max(1, Math.min(perPage, 10))
                + "&select=" + encodeQuery(SEARCH_SELECT)
                + commonParams("&");
        Optional<JsonNode> response = httpClient.getJson(PROVIDER, url, null);
        List<AcademicWork> works = new ArrayList<>();
        response.ifPresent(root -> {
            JsonNode results = root.get("results");
            if (results != null && results.isArray()) {
                for (JsonNode item : results) {
                    AcademicWork work = parseWork(item);
                    if (work != null) {
                        works.add(work);
                    }
                }
            }
        });
        return works;
    }

    /**
     * 向后追踪：分页拉取引用指定 OpenAlex 工作的后续文献（filter=cites:<workId>）。
     * cursor 由 OpenAlex 返回，调用方按 maxPages 控制拉取上限。
     */
    public CitingPage findCitingWorks(String openAlexWorkId, String cursor, int perPage) {
        if (openAlexWorkId == null || openAlexWorkId.isBlank()) {
            return new CitingPage(List.of(), null, 0);
        }
        logConfigIfNeeded();
        StringBuilder url = new StringBuilder(baseUrl())
                .append("/works?filter=cites:").append(encodeQuery(openAlexWorkId.trim()))
                .append("&per-page=").append(Math.max(1, Math.min(perPage, 100)))
                .append("&select=").append(encodeQuery(SEARCH_SELECT));
        if (cursor != null && !cursor.isBlank()) {
            url.append("&cursor=").append(encodeQuery(cursor.trim()));
        }
        String params = commonParams("&");
        if (!params.isEmpty()) {
            url.append(params);
        }
        Optional<JsonNode> response = httpClient.getJson(PROVIDER, url.toString(), null);
        if (response.isEmpty()) {
            return new CitingPage(List.of(), null, 0);
        }
        JsonNode root = response.get();
        List<AcademicWork> works = new ArrayList<>();
        JsonNode results = root.get("results");
        if (results != null && results.isArray()) {
            for (JsonNode item : results) {
                AcademicWork work = parseWork(item);
                if (work != null) {
                    works.add(work);
                }
            }
        }
        JsonNode meta = root.get("meta");
        String nextCursor = meta == null ? null : text(meta, "next_cursor");
        Integer count = meta == null ? null : intValue(meta, "count");
        return new CitingPage(works, nextCursor, count == null ? works.size() : count);
    }

    /** 单页向后追踪结果。 */
    public record CitingPage(List<AcademicWork> works, String nextCursor, int totalCount) {
    }

    private AcademicWork parseWork(JsonNode item) {
        if (item == null) {
            return null;
        }
        AcademicWork work = new AcademicWork();
        work.setSource(PROVIDER);
        work.setExternalId(stripOpenAlexId(text(item, "id")));
        work.setDoi(stripDoiPrefix(text(item, "doi")));
        String title = text(item, "title");
        if (title == null) {
            title = text(item, "display_name");
        }
        work.setTitle(title);
        work.setYear(intValue(item, "publication_year"));
        JsonNode primary = item.get("primary_location");
        if (primary != null && primary.isObject()) {
            JsonNode source = primary.get("source");
            if (source != null && source.isObject()) {
                work.setJournal(text(source, "display_name"));
            }
        }
        work.setAuthors(parseAuthors(item.get("authorships")));
        work.setAbstractText(buildAbstract(item.get("abstract_inverted_index")));

        JsonNode openAccess = item.get("open_access");
        if (openAccess != null && openAccess.isObject()) {
            work.setOaStatus(enumText(openAccess, "oa_status"));
            work.setOaUrl(text(openAccess, "oa_url"));
        }
        JsonNode best = item.get("best_oa_location");
        if (best != null && best.isObject()) {
            String pdfUrl = text(best, "pdf_url");
            String landing = text(best, "landing_page_url");
            if (pdfUrl != null) {
                work.setOaUrl(pdfUrl);
            }
            work.setLandingPageUrl(landing);
            OaLocation bestLocation = parseLocation(best, "best");
            if (bestLocation != null) {
                work.getLocations().add(bestLocation);
            }
        }
        JsonNode locations = item.get("locations");
        if (locations != null && locations.isArray()) {
            for (JsonNode location : locations) {
                OaLocation parsed = parseLocation(location, null);
                if (parsed != null && !work.getLocations().contains(parsed)) {
                    work.getLocations().add(parsed);
                }
            }
        }
        if ((work.getOaUrl() == null || work.getOaUrl().isBlank())
                && (work.getLandingPageUrl() == null || work.getLandingPageUrl().isBlank())) {
            for (OaLocation location : work.getLocations()) {
                if (location.pdfUrl() != null && !location.pdfUrl().isBlank()) {
                    work.setOaUrl(location.pdfUrl());
                    work.setLandingPageUrl(location.landingPageUrl());
                    break;
                }
            }
        }
        return work;
    }

    private OaLocation parseLocation(JsonNode location, String fallbackSource) {
        if (location == null || !location.isObject()) {
            return null;
        }
        String pdfUrl = text(location, "pdf_url");
        String landing = text(location, "landing_page_url");
        if ((pdfUrl == null || pdfUrl.isBlank()) && (landing == null || landing.isBlank())) {
            return null;
        }
        String sourceName = fallbackSource;
        String hostType = null;
        JsonNode source = location.get("source");
        if (source != null && source.isObject()) {
            String display = text(source, "display_name");
            if (display != null) {
                sourceName = display;
            }
            hostType = enumText(source, "type");
        }
        Boolean isOa = location.has("is_oa") && !location.get("is_oa").isNull()
                ? location.get("is_oa").asBoolean(false) : null;
        return new OaLocation(pdfUrl, landing, sourceName, hostType,
                enumText(location, "version"), text(location, "license"), isOa, null);
    }

    private List<String> parseAuthors(JsonNode authorships) {
        List<String> authors = new ArrayList<>();
        if (authorships == null || !authorships.isArray()) {
            return authors;
        }
        for (JsonNode authorship : authorships) {
            JsonNode author = authorship == null ? null : authorship.get("author");
            if (author != null && author.isObject()) {
                String name = text(author, "display_name");
                if (name != null && !name.isBlank()) {
                    authors.add(name.trim());
                }
            }
        }
        return authors;
    }

    private String buildAbstract(JsonNode invertedIndex) {
        if (invertedIndex == null || !invertedIndex.isObject()) {
            return null;
        }
        List<String> tokens = new ArrayList<>();
        for (String word : invertedIndex.propertyNames()) {
            JsonNode positions = invertedIndex.get(word);
            if (positions == null || !positions.isArray()) {
                continue;
            }
            for (JsonNode pos : positions) {
                int index = pos.asInt(-1);
                if (index < 0 || index >= MAX_ABSTRACT_WORDS) {
                    continue;
                }
                while (tokens.size() <= index) {
                    tokens.add("");
                }
                tokens.set(index, word);
            }
        }
        if (tokens.isEmpty()) {
            return null;
        }
        String text = String.join(" ", tokens).replaceAll("\\s+", " ").trim();
        return text.isEmpty() ? null : text;
    }

    private String stripOpenAlexId(String id) {
        if (id == null) {
            return null;
        }
        int idx = id.lastIndexOf('/');
        return idx >= 0 ? id.substring(idx + 1) : id;
    }

    private String stripDoiPrefix(String doi) {
        if (doi == null) {
            return null;
        }
        String value = doi.trim();
        if (value.toLowerCase().startsWith("https://doi.org/")) {
            value = value.substring("https://doi.org/".length());
        } else if (value.toLowerCase().startsWith("http://doi.org/")) {
            value = value.substring("http://doi.org/".length());
        }
        return value.isBlank() ? null : value;
    }

    private String enumText(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.isObject() ? value.asText() : value.asText();
        return text == null || text.isBlank() ? null : text.trim();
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

    private void logConfigIfNeeded() {
        if (!configLogged.compareAndSet(false, true)) {
            return;
        }
        boolean hasEmail = properties.getContactEmail() != null && !properties.getContactEmail().isBlank();
        boolean hasApiKey = properties.getOpenalexApiKey() != null && !properties.getOpenalexApiKey().isBlank();
        if (!hasEmail) {
            log.warn("OpenAlex 未配置 ACADEMIC_CONTACT_EMAIL（mailto），将按公共请求池调用，较易触发 HTTP 429 限流");
        }
        if (!hasApiKey) {
            log.warn("OpenAlex 未配置 OPENALEX_API_KEY，将使用公共限额调用，较易触发 HTTP 429 限流");
        }
        if (hasEmail || hasApiKey) {
            log.info("OpenAlex 请求配置检测完成 contactEmail={} apiKey={}",
                    hasEmail ? "已配置" : "未配置", hasApiKey ? "已配置" : "未配置");
        }
    }

    private String commonParams(String prefix) {
        StringBuilder params = new StringBuilder();
        String mailto = properties.getContactEmail();
        if (mailto != null && !mailto.isBlank()) {
            params.append(prefix).append("mailto=").append(encodeQuery(mailto.trim()));
        }
        String apiKey = properties.getOpenalexApiKey();
        if (apiKey != null && !apiKey.isBlank()) {
            params.append(params.length() == 0 ? prefix : "&")
                    .append("api_key=").append(encodeQuery(apiKey.trim()));
        }
        return params.toString();
    }

    private String baseUrl() {
        String base = properties.getOpenalexBaseUrl();
        if (base == null || base.isBlank()) {
            base = "https://api.openalex.org";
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
