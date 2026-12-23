package com.researchos.reference.search;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.reference.search.AcademicModels.AcademicWork;
import com.researchos.reference.search.AcademicModels.OaLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.xml.sax.InputSource;

/**
 * 多标识符元数据解析：PMID（Europe PMC）、arXiv（arXiv API）、ISBN（Open Library）、ADS 条码（NASA ADS）。
 * 仅负责把外部标识符解析为统一 AcademicWork；网络失败与无结果返回空，由调用方降级提示。
 */
@Component
public class IdentifierLookupClient {

    private static final Logger log = LoggerFactory.getLogger(IdentifierLookupClient.class);
    private static final Pattern YEAR_PATTERN = Pattern.compile("(19|20)\\d{2}");
    private static final String EUROPEPMC_PROVIDER = "EUROPEPMC";
    private static final String OPENLIBRARY_PROVIDER = "OPENLIBRARY";
    private static final String ARXIV_PROVIDER = "ARXIV";
    private static final String ADS_PROVIDER = "ADS";

    private final AcademicHttpClient httpClient;
    private final AcademicSearchProperties properties;
    private final HttpClient rawHttpClient;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    public IdentifierLookupClient(AcademicHttpClient httpClient, AcademicSearchProperties properties) {
        this.httpClient = httpClient;
        this.properties = properties;
        this.rawHttpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(1000, properties.getConnectTimeoutMs())))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /** PMID -> Europe PMC 文献元数据与开放获取全文地址，失败时回退 NCBI E-utilities */
    public AcademicWork lookupPmid(String pmid) {
        AcademicWork work = lookupPmidByEuropePmc(pmid);
        if (work != null) {
            return work;
        }
        return lookupPmidByNcbi(pmid);
    }

    private AcademicWork lookupPmidByEuropePmc(String pmid) {
        String url = "https://www.ebi.ac.uk/europepmc/webservices/rest/search?query=EXT_ID:"
                + encode(pmid) + "%20AND%20SRC:MED&format=json&resultType=core&pageSize=1";
        JsonNode root = getRawJson(url);
        if (root == null) {
            return null;
        }
        JsonNode results = root.get("resultList");
        JsonNode list = results == null ? null : results.get("result");
        if (list == null || !list.isArray() || list.isEmpty()) {
            return null;
        }
        JsonNode item = list.get(0);
        if (item == null || item.isNull()) {
            return null;
        }
        AcademicWork work = new AcademicWork();
        work.setSource(EUROPEPMC_PROVIDER);
        work.setTitle(text(item, "title"));
        work.setDoi(text(item, "doi"));
        work.setAbstractText(text(item, "abstractText"));
        work.setYear(parseYear(text(item, "pubYear")));
        JsonNode journalNode = item.get("journalInfo");
        if (journalNode != null && journalNode.isObject()) {
            JsonNode journal = journalNode.get("journal");
            work.setJournal(journal == null ? null : text(journal, "title"));
        }
        List<String> authors = new ArrayList<>();
        JsonNode authorList = item.get("authorList");
        JsonNode authorNodes = authorList == null ? null : authorList.get("author");
        if (authorNodes != null && authorNodes.isArray()) {
            for (JsonNode author : authorNodes) {
                String name = text(author, "fullName");
                if (name == null) {
                    name = text(author, "collectiveName");
                }
                if (name != null && !name.isBlank()) {
                    authors.add(name.trim());
                }
            }
        }
        work.setAuthors(authors);
        if ("Y".equalsIgnoreCase(text(item, "isOpenAccess"))) {
            work.setOaStatus("green");
        }
        collectEuropePmcFullText(item, work);
        return work;
    }

    private AcademicWork lookupPmidByNcbi(String pmid) {
        String url = "https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esummary.fcgi?db=pubmed&id="
                + encode(pmid) + "&retmode=json";
        JsonNode root = getRawJson(url);
        if (root == null) {
            return null;
        }
        JsonNode result = root.get("result");
        JsonNode item = result == null ? null : result.get(pmid);
        if (item == null || !item.isObject()) {
            return null;
        }
        String title = text(item, "title");
        if (title == null || title.isBlank()) {
            return null;
        }
        AcademicWork work = new AcademicWork();
        work.setSource("PUBMED");
        work.setTitle(title);
        work.setJournal(text(item, "source"));
        work.setYear(parseYear(text(item, "pubdate")));
        List<String> authors = new ArrayList<>();
        JsonNode authorNodes = item.get("authors");
        if (authorNodes != null && authorNodes.isArray()) {
            for (JsonNode author : authorNodes) {
                String name = text(author, "name");
                if (name != null && !name.isBlank()) {
                    authors.add(name.trim());
                }
            }
        }
        work.setAuthors(authors);
        JsonNode articleIds = item.get("articleids");
        if (articleIds != null && articleIds.isArray()) {
            for (JsonNode articleId : articleIds) {
                if ("doi".equalsIgnoreCase(text(articleId, "idtype"))) {
                    work.setDoi(text(articleId, "value"));
                    break;
                }
            }
        }
        return work;
    }

    private JsonNode getRawJson(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(Math.max(3000, properties.getRequestTimeoutMs())))
                    .header("User-Agent", "ResearchOS/1.0")
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = rawHttpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("标识符元数据查询失败 url={} status={}", url, response.statusCode());
                return null;
            }
            return jsonMapper.readTree(response.body());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception ex) {
            log.warn("标识符元数据查询异常 url={} cause={}", url, ex.getClass().getSimpleName());
            return null;
        }
    }

    private void collectEuropePmcFullText(JsonNode item, AcademicWork work) {
        JsonNode urlList = item.get("fullTextUrlList");
        JsonNode urls = urlList == null ? null : urlList.get("fullTextUrl");
        if (urls == null || !urls.isArray()) {
            return;
        }
        String landing = null;
        for (JsonNode entry : urls) {
            String url = text(entry, "url");
            if (url == null) {
                continue;
            }
            String style = text(entry, "documentStyle");
            if ("pdf".equalsIgnoreCase(style)) {
                work.setOaUrl(url);
                work.getLocations().add(new OaLocation(url, null, "Europe PMC", "repository",
                        "PUBLISHER", null, true, "green"));
            } else if ("html".equalsIgnoreCase(style)) {
                landing = url;
            }
        }
        if (landing != null) {
            work.setLandingPageUrl(landing);
        }
    }

    /** arXiv ID -> arXiv API（Atom XML）元数据与 PDF 地址 */
    public AcademicWork lookupArxiv(String arxivId) {
        String url = "https://export.arxiv.org/api/query?id_list=" + encode(arxivId);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(Math.max(3000, properties.getRequestTimeoutMs())))
                    .header("User-Agent", "ResearchOS/1.0")
                    .header("Accept", "application/atom+xml, application/xml")
                    .GET()
                    .build();
            HttpResponse<String> response = rawHttpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("arXiv 查询失败 arxivId={} status={}", arxivId, response.statusCode());
                return null;
            }
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            Document document = factory.newDocumentBuilder()
                    .parse(new InputSource(new StringReader(response.body())));
            NodeList entries = document.getElementsByTagNameNS("*", "entry");
            if (entries.getLength() == 0) {
                return null;
            }
            Element entry = (Element) entries.item(0);
            String title = childText(entry, "title");
            String summary = childText(entry, "summary");
            if (title == null || title.isBlank()) {
                return null;
            }
            AcademicWork work = new AcademicWork();
            work.setSource(ARXIV_PROVIDER);
            work.setTitle(title.replaceAll("\\s+", " ").trim());
            work.setAbstractText(summary);
            work.setJournal("arXiv");
            work.setYear(parseYear(childText(entry, "published")));
            List<String> authors = new ArrayList<>();
            NodeList authorNodes = entry.getElementsByTagNameNS("*", "author");
            for (int i = 0; i < authorNodes.getLength(); i++) {
                Element author = (Element) authorNodes.item(i);
                String name = childText(author, "name");
                if (name != null && !name.isBlank()) {
                    authors.add(name.trim());
                }
            }
            work.setAuthors(authors);
            NodeList links = entry.getElementsByTagNameNS("*", "link");
            for (int i = 0; i < links.getLength(); i++) {
                Element link = (Element) links.item(i);
                String href = link.getAttribute("href");
                String linkTitle = link.getAttribute("title");
                String rel = link.getAttribute("rel");
                if ("pdf".equalsIgnoreCase(linkTitle)) {
                    work.setOaUrl(href);
                    work.getLocations().add(new OaLocation(href, null, "arXiv", "repository",
                            "PREPRINT", null, true, "green"));
                } else if ("alternate".equalsIgnoreCase(rel)) {
                    work.setLandingPageUrl(href);
                }
            }
            if (work.getOaStatus() == null && work.getOaUrl() != null) {
                work.setOaStatus("green");
            }
            return work;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception ex) {
            log.warn("arXiv 查询异常 arxivId={} cause={}", arxivId, ex.getClass().getSimpleName());
            return null;
        }
    }

    /** ISBN -> Open Library 图书元数据（无 PDF） */
    public AcademicWork lookupIsbn(String isbn) {
        String normalized = isbn.replaceAll("[^0-9Xx]", "").toUpperCase();
        String key = "ISBN:" + normalized;
        String url = "https://openlibrary.org/api/books?bibkeys=" + encode(key)
                + "&format=json&jscmd=data";
        Optional<JsonNode> response = httpClient.getJson(OPENLIBRARY_PROVIDER, url, null);
        if (response.isEmpty()) {
            return null;
        }
        JsonNode book = response.get().get(key);
        if (book == null || !book.isObject()) {
            return null;
        }
        AcademicWork work = new AcademicWork();
        work.setSource("ISBN");
        work.setTitle(text(book, "title"));
        work.setYear(parseYear(text(book, "publish_date")));
        List<String> authors = new ArrayList<>();
        JsonNode authorNodes = book.get("authors");
        if (authorNodes != null && authorNodes.isArray()) {
            for (JsonNode author : authorNodes) {
                String name = text(author, "name");
                if (name != null && !name.isBlank()) {
                    authors.add(name.trim());
                }
            }
        }
        work.setAuthors(authors);
        JsonNode publishers = book.get("publishers");
        if (publishers != null && publishers.isArray() && !publishers.isEmpty()) {
            work.setJournal(text(publishers.get(0), "name"));
        }
        return work;
    }

    /** ADS 条码 -> NASA ADS API（需配置 ADS_API_TOKEN） */
    public AcademicWork lookupAds(String bibcode) {
        String token = properties.getAdsToken();
        if (token == null || token.isBlank()) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "ADS 条码导入需要先配置服务端 ADS_API_TOKEN");
        }
        String url = "https://api.adsabs.harvard.edu/v1/search/query?q=bibcode:" + encode(bibcode)
                + "&fl=title,author,year,doi,abstract,pub";
        Optional<JsonNode> response = httpClient.getJson(ADS_PROVIDER, url,
                Map.of("Authorization", "Bearer " + token.trim()));
        if (response.isEmpty()) {
            return null;
        }
        JsonNode responseNode = response.get().get("response");
        JsonNode docs = responseNode == null ? null : responseNode.get("docs");
        if (docs == null || !docs.isArray() || docs.isEmpty()) {
            return null;
        }
        JsonNode doc = docs.get(0);
        AcademicWork work = new AcademicWork();
        work.setSource(ADS_PROVIDER);
        work.setTitle(firstArrayOrText(doc, "title"));
        work.setYear(parseYear(firstArrayOrText(doc, "year")));
        work.setDoi(firstArrayOrText(doc, "doi"));
        work.setJournal(firstArrayOrText(doc, "pub"));
        work.setAbstractText(text(doc, "abstract"));
        List<String> authors = new ArrayList<>();
        JsonNode authorNodes = doc.get("author");
        if (authorNodes != null && authorNodes.isArray()) {
            for (JsonNode author : authorNodes) {
                String name = author == null ? null : author.asText();
                if (name != null && !name.isBlank()) {
                    authors.add(name.trim());
                }
            }
        }
        work.setAuthors(authors);
        return work;
    }

    private String childText(Element parent, String tagName) {
        NodeList nodes = parent.getElementsByTagNameNS("*", tagName);
        if (nodes.getLength() == 0) {
            return null;
        }
        String value = nodes.item(0).getTextContent();
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String firstArrayOrText(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isArray()) {
            if (value.isEmpty()) {
                return null;
            }
            JsonNode first = value.get(0);
            return first == null || first.isNull() ? null : trimToNull(first.asText());
        }
        if (value.isObject()) {
            return null;
        }
        return trimToNull(value.asText());
    }

    private String text(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.isArray() || value.isObject()) {
            return null;
        }
        return trimToNull(value.asText());
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Integer parseYear(String value) {
        if (value == null) {
            return null;
        }
        Matcher matcher = YEAR_PATTERN.matcher(value);
        return matcher.find() ? Integer.valueOf(matcher.group()) : null;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value.trim(), StandardCharsets.UTF_8);
    }
}
