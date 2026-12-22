package com.researchos.reference.grobid;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.reference.grobid.GrobidModels.GrobidDocument;
import com.researchos.reference.grobid.GrobidModels.GrobidHeader;
import com.researchos.reference.grobid.GrobidModels.GrobidReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * GROBID TEI XML 解析器。
 * - 禁用 DOCTYPE、外部实体与外部 DTD，防止 XXE；
 * - 单条 biblStruct 解析失败只跳过该条，不影响其他条目；
 * - 不猜测缺失字段，缺失值保持 null 或空列表；
 * - 原始参考文献文本原样保留（仅压缩空白），标题中的页面标记做最小清理。
 */
@Component
public class GrobidTeiParser {

    private static final Logger log = LoggerFactory.getLogger(GrobidTeiParser.class);
    private static final String TEI_NS = "http://www.tei-c.org/ns/1.0";
    private static final String XML_NS = "http://www.w3.org/XML/1998/namespace";

    private static final Pattern YEAR_PATTERN = Pattern.compile("\\b(1[89]\\d{2}|20\\d{2})\\b");
    private static final Pattern PAGE_MARKER_SPLIT = Pattern.compile("(?<=\\p{L})-\\s*\\[\\d{1,3}\\]\\s*(?=[a-z])");
    private static final Pattern PAGE_MARKER = Pattern.compile("\\s*\\[\\d{1,3}\\]\\s*");
    private static final Pattern DOI_PREFIX = Pattern.compile("^(?:https?://(?:dx\\.)?doi\\.org/|doi:\\s*)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TARGET_SPLIT = Pattern.compile("[\\s,]+");

    private static final int MAX_CONTEXT_CHARS = 600;
    private static final int MAX_CONTEXTS_PER_REF = 5;

    public GrobidDocument parse(String teiXml) {
        if (teiXml == null || teiXml.isBlank()) {
            throw new BusinessException(ResultCode.FILE_PROCESS_FAILED, "GROBID 返回内容为空");
        }
        Document doc = parseXmlSecurely(teiXml);
        Element root = doc.getDocumentElement();
        if (root == null) {
            throw new BusinessException(ResultCode.FILE_PROCESS_FAILED, "GROBID 返回的 TEI 缺少根节点");
        }

        GrobidHeader header = extractHeader(root);
        Map<String, List<String>> contexts = extractCitationContexts(root);
        List<GrobidReference> references = extractReferences(root, contexts);
        return new GrobidDocument(header, references);
    }

    // ------------------------------------------------------------------ XML 安全解析

    private Document parseXmlSecurely(String teiXml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            setAttributeQuietly(factory, XMLConstants.ACCESS_EXTERNAL_DTD, "");
            setAttributeQuietly(factory, XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(null);
            InputSource source = new InputSource(new StringReader(teiXml));
            return builder.parse(source);
        } catch (Exception ex) {
            log.warn("TEI XML 解析失败：{}", ex.getMessage());
            throw new BusinessException(ResultCode.FILE_PROCESS_FAILED, "GROBID 返回的 TEI 解析失败");
        }
    }

    private void setAttributeQuietly(DocumentBuilderFactory factory, String name, String value) {
        try {
            factory.setAttribute(name, value);
        } catch (IllegalArgumentException ignored) {
            // 部分 JAXP 实现不支持该属性，已有其他禁用外部实体的设置兜底
        }
    }

    // ------------------------------------------------------------------ 头部元数据

    private GrobidHeader extractHeader(Element root) {
        try {
            Element teiHeader = firstChildElement(root, "teiHeader");
            Element fileDesc = teiHeader == null ? null : firstChildElement(teiHeader, "fileDesc");
            Element source = fileDesc == null ? null : firstChildElement(fileDesc, "sourceDesc");
            Element bibl = source == null ? null : firstDescendant(source, "biblStruct");

            String title = "";
            List<String> authors = new ArrayList<>();
            Integer year = null;
            String doi = null;
            if (bibl != null) {
                title = cleanTitle(extractBiblTitle(bibl));
                authors = extractAuthors(bibl);
                year = extractYear(bibl);
                doi = extractDoi(bibl);
            }
            if (title.isEmpty() || authors.isEmpty()) {
                Element titleStmt = fileDesc == null ? null : firstChildElement(fileDesc, "titleStmt");
                if (title.isEmpty() && titleStmt != null) {
                    title = cleanTitle(text(firstChildElement(titleStmt, "title")));
                }
                if (authors.isEmpty() && titleStmt != null) {
                    authors = extractPersonsAsStrings(titleStmt, "author");
                }
            }
            return new GrobidHeader(blankToNull(title), authors, year, doi);
        } catch (RuntimeException ex) {
            log.warn("TEI 头部元数据解析失败，降级为空：{}", ex.getMessage());
            return new GrobidHeader(null, List.of(), null, null);
        }
    }

    // ------------------------------------------------------------------ 正文引用上下文

    /**
     * 提取正文中 type=bibr 的 ref 所在段落的上下文句子，按 biblStruct 的 xml:id 归组。
     * 每个引用最多保留 5 段不同上下文，单段最多 600 字符。
     */
    private Map<String, List<String>> extractCitationContexts(Element root) {
        Map<String, LinkedHashSet<String>> collected = new LinkedHashMap<>();
        try {
            Element text = firstChildElement(root, "text");
            Element body = text == null ? null : firstChildElement(text, "body");
            if (body == null) {
                return Map.of();
            }
            NodeList paragraphs = body.getElementsByTagNameNS(TEI_NS, "p");
            Set<Element> processedParagraphs = Collections.newSetFromMap(new IdentityHashMap<>());
            for (int i = 0; i < paragraphs.getLength(); i++) {
                Node node = paragraphs.item(i);
                if (!(node instanceof Element paragraph) || !processedParagraphs.add(paragraph)) {
                    continue;
                }
                if (insideReferences(paragraph)) {
                    continue;
                }
                collectParagraphContexts(paragraph, collected);
            }
        } catch (RuntimeException ex) {
            log.warn("TEI 正文引用上下文解析失败，降级为空：{}", ex.getMessage());
        }
        Map<String, List<String>> result = new LinkedHashMap<>();
        collected.forEach((key, values) -> result.put(key, new ArrayList<>(values)));
        return result;
    }

    private void collectParagraphContexts(Element paragraph, Map<String, LinkedHashSet<String>> collected) {
        StringBuilder fullText = new StringBuilder();
        List<RefSpan> spans = new ArrayList<>();
        walkText(paragraph, fullText, spans);
        if (spans.isEmpty() || fullText.isEmpty()) {
            return;
        }
        for (RefSpan span : spans) {
            String context = sentenceAround(fullText.toString(), span.start, span.end);
            if (context.isEmpty()) {
                continue;
            }
            for (String target : span.targets) {
                LinkedHashSet<String> bucket = collected.computeIfAbsent(target, key -> new LinkedHashSet<>());
                if (bucket.size() < MAX_CONTEXTS_PER_REF) {
                    bucket.add(context);
                }
            }
        }
    }

    private void walkText(Node node, StringBuilder text, List<RefSpan> spans) {
        if (node.getNodeType() == Node.TEXT_NODE || node.getNodeType() == Node.CDATA_SECTION_NODE) {
            text.append(node.getNodeValue() == null ? "" : node.getNodeValue());
            return;
        }
        if (node.getNodeType() != Node.ELEMENT_NODE) {
            return;
        }
        Element element = (Element) node;
        if ("ref".equals(localName(element)) && "bibr".equalsIgnoreCase(element.getAttribute("type"))) {
            int start = text.length();
            text.append(element.getTextContent() == null ? "" : element.getTextContent());
            int end = text.length();
            List<String> targets = parseTargets(element.getAttribute("target"));
            if (!targets.isEmpty()) {
                spans.add(new RefSpan(start, end, targets));
            }
            return;
        }
        NodeList children = element.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            walkText(children.item(i), text, spans);
        }
    }

    private List<String> parseTargets(String target) {
        if (target == null || target.isBlank()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String token : TARGET_SPLIT.split(target.trim())) {
            if (token == null || token.isBlank()) {
                continue;
            }
            String normalized = token.startsWith("#") ? token.substring(1) : token;
            if (!normalized.isBlank()) {
                result.add(normalized);
            }
        }
        return result;
    }

    private String sentenceAround(String text, int refStart, int refEnd) {
        int from = Math.max(0, refStart - 800);
        int to = Math.min(text.length(), refEnd + 800);
        int start = refStart;
        for (int i = refStart - 1; i >= from; i--) {
            char c = text.charAt(i);
            if (c == '.' || c == '!' || c == '?' || c == '。' || c == '！' || c == '？') {
                start = i + 1;
                break;
            }
            start = Math.max(from, i);
        }
        int end = refEnd;
        for (int i = refEnd; i < to; i++) {
            char c = text.charAt(i);
            end = i + 1;
            if (c == '.' || c == '!' || c == '?' || c == '。' || c == '！' || c == '？') {
                break;
            }
        }
        String context = collapseWhitespace(text.substring(start, end)).trim();
        if (context.length() > MAX_CONTEXT_CHARS) {
            context = context.substring(0, MAX_CONTEXT_CHARS).trim() + "…";
        }
        return context;
    }

    private boolean insideReferences(Element element) {
        Node current = element;
        while (current != null && current.getNodeType() == Node.ELEMENT_NODE) {
            if ("div".equals(localName(current)) && "references".equalsIgnoreCase(((Element) current).getAttribute("type"))) {
                return true;
            }
            current = current.getParentNode();
        }
        return false;
    }

    private record RefSpan(int start, int end, List<String> targets) {
    }

    // ------------------------------------------------------------------ 参考文献

    private List<GrobidReference> extractReferences(Element root, Map<String, List<String>> contexts) {
        List<Element> biblStructs = collectReferenceBiblStructs(root);
        List<GrobidReference> references = new ArrayList<>();
        for (Element bibl : biblStructs) {
            try {
                GrobidReference ref = extractReference(bibl, references.size() + 1, contexts);
                if (ref != null) {
                    references.add(ref);
                }
            } catch (RuntimeException ex) {
                // 单条解析失败不影响其他条目
                log.warn("单条参考文献解析失败，已跳过：{}", ex.getMessage());
            }
        }
        return references;
    }

    private List<Element> collectReferenceBiblStructs(Element root) {
        List<Element> result = new ArrayList<>();
        Set<Element> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        NodeList divs = root.getElementsByTagNameNS(TEI_NS, "div");
        for (int i = 0; i < divs.getLength(); i++) {
            Element div = (Element) divs.item(i);
            if (!"references".equalsIgnoreCase(div.getAttribute("type"))) {
                continue;
            }
            NodeList nested = div.getElementsByTagNameNS(TEI_NS, "biblStruct");
            for (int j = 0; j < nested.getLength(); j++) {
                Element bibl = (Element) nested.item(j);
                if (seen.add(bibl)) {
                    result.add(bibl);
                }
            }
        }
        if (!result.isEmpty()) {
            return result;
        }
        // 容错：个别版本可能没有 div[@type=references]
        Element text = firstChildElement(root, "text");
        Element body = text == null ? null : firstChildElement(text, "body");
        if (body == null) {
            return result;
        }
        NodeList listBibls = body.getElementsByTagNameNS(TEI_NS, "listBibl");
        for (int i = 0; i < listBibls.getLength(); i++) {
            Element listBibl = (Element) listBibls.item(i);
            NodeList nested = listBibl.getElementsByTagNameNS(TEI_NS, "biblStruct");
            for (int j = 0; j < nested.getLength(); j++) {
                Element bibl = (Element) nested.item(j);
                if (seen.add(bibl)) {
                    result.add(bibl);
                }
            }
        }
        return result;
    }

    private GrobidReference extractReference(Element bibl, int index, Map<String, List<String>> contexts) {
        String raw = collapseWhitespace(text(findFirstByAttribute(bibl, "note", "type", "raw_reference")));
        String title = cleanTitle(extractBiblTitle(bibl));
        if (raw.isEmpty() && title.isEmpty()) {
            return null;
        }
        if (raw.isEmpty()) {
            raw = collapseWhitespace(text(bibl));
        }
        String teiId = attribute(bibl, XML_NS, "id");
        if (teiId == null || teiId.isBlank()) {
            teiId = blankToNull(bibl.getAttribute("id"));
        }
        List<String> authors = extractAuthors(bibl);
        Integer year = extractYear(bibl);
        String doi = extractDoi(bibl);
        String journal = extractVenue(bibl);
        List<String> citationContexts = teiId == null ? List.of()
                : contexts.getOrDefault(teiId, List.of());
        return new GrobidReference(index, teiId, blankToNull(title), authors, year, doi, journal,
                blankToNull(raw), citationContexts);
    }

    private String extractBiblTitle(Element bibl) {
        Element analytic = directChild(bibl, "analytic");
        String analyticTitle = analytic == null ? "" : collapseWhitespace(text(firstChild(analytic, "title")));
        if (!analyticTitle.isEmpty()) {
            return analyticTitle;
        }
        Element monogr = directChild(bibl, "monogr");
        String monogrTitle = monogr == null ? "" : collapseWhitespace(text(firstChild(monogr, "title")));
        return monogrTitle;
    }

    private String extractVenue(Element bibl) {
        Element analytic = directChild(bibl, "analytic");
        String analyticTitle = analytic == null ? "" : collapseWhitespace(text(firstChild(analytic, "title")));
        if (analyticTitle.isEmpty()) {
            return null;
        }
        Element monogr = directChild(bibl, "monogr");
        if (monogr == null) {
            return null;
        }
        String venue = collapseWhitespace(text(firstChild(monogr, "title")));
        if (venue.isEmpty() || venue.equalsIgnoreCase(analyticTitle)) {
            return null;
        }
        return venue;
    }

    private List<String> extractAuthors(Element bibl) {
        List<String> authors = new ArrayList<>();
        Element analytic = directChild(bibl, "analytic");
        if (analytic != null) {
            collectAuthorElements(analytic, authors);
        }
        if (authors.isEmpty()) {
            Element monogr = directChild(bibl, "monogr");
            if (monogr != null) {
                collectAuthorElements(monogr, authors);
            }
        }
        if (authors.isEmpty()) {
            NodeList authorsAll = bibl.getElementsByTagNameNS(TEI_NS, "author");
            for (int i = 0; i < authorsAll.getLength(); i++) {
                String name = personName((Element) authorsAll.item(i));
                if (!name.isEmpty()) {
                    authors.add(name);
                }
            }
        }
        return authors;
    }

    private void collectAuthorElements(Element parent, List<String> authors) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE || !"author".equals(localName(child))) {
                continue;
            }
            String name = personName((Element) child);
            if (!name.isEmpty()) {
                authors.add(name);
            }
        }
    }

    private List<String> extractPersonsAsStrings(Element parent, String elementName) {
        List<String> authors = new ArrayList<>();
        NodeList nodes = parent.getElementsByTagNameNS(TEI_NS, elementName);
        for (int i = 0; i < nodes.getLength(); i++) {
            String name = personName((Element) nodes.item(i));
            if (!name.isEmpty()) {
                authors.add(name);
            }
        }
        return authors;
    }

    private String personName(Element authorOrPerson) {
        Element persName = firstDescendant(authorOrPerson, "persName");
        Element target = persName == null ? authorOrPerson : persName;
        String surname = collapseWhitespace(text(directChild(target, "surname")));
        List<String> forenames = new ArrayList<>();
        NodeList children = target.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE && "forename".equals(localName(child))) {
                String value = collapseWhitespace(text((Element) child));
                if (!value.isEmpty()) {
                    forenames.add(value);
                }
            }
        }
        if (!surname.isEmpty() || !forenames.isEmpty()) {
            return (String.join(" ", forenames) + " " + surname).trim();
        }
        return collapseWhitespace(text(authorOrPerson));
    }

    private Integer extractYear(Element bibl) {
        NodeList dates = bibl.getElementsByTagNameNS(TEI_NS, "date");
        for (int i = 0; i < dates.getLength(); i++) {
            Element date = (Element) dates.item(i);
            String candidate = date.getAttribute("when");
            if (candidate == null || candidate.isBlank()) {
                candidate = text(date);
            }
            Integer year = parseYear(candidate);
            if (year != null) {
                return year;
            }
        }
        return null;
    }

    private Integer parseYear(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return null;
        }
        Matcher matcher = YEAR_PATTERN.matcher(candidate);
        return matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
    }

    private String extractDoi(Element bibl) {
        NodeList idnos = bibl.getElementsByTagNameNS(TEI_NS, "idno");
        for (int i = 0; i < idnos.getLength(); i++) {
            Element idno = (Element) idnos.item(i);
            if (!"DOI".equalsIgnoreCase(idno.getAttribute("type"))) {
                continue;
            }
            String value = collapseWhitespace(text(idno));
            if (!value.isEmpty()) {
                return DOI_PREFIX.matcher(value).replaceFirst("").trim();
            }
        }
        return null;
    }

    private String cleanTitle(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String cleaned = PAGE_MARKER_SPLIT.matcher(raw).replaceAll("");
        cleaned = PAGE_MARKER.matcher(cleaned).replaceAll(" ");
        return collapseWhitespace(cleaned).trim();
    }

    // ------------------------------------------------------------------ DOM 小工具

    private String attribute(Element element, String namespace, String localName) {
        if (element == null) {
            return null;
        }
        String value = element.getAttributeNS(namespace, localName);
        return value == null || value.isBlank() ? null : value;
    }

    private Element firstChildElement(Element parent, String localName) {
        return parent == null ? null : firstChild(parent, localName);
    }

    private Element firstChild(Element parent, String localName) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE && localName.equals(localName(child))) {
                return (Element) child;
            }
        }
        return null;
    }

    private Element directChild(Element parent, String localName) {
        return firstChild(parent, localName);
    }

    private Element firstDescendant(Element parent, String localName) {
        if (parent == null) {
            return null;
        }
        NodeList nodes = parent.getElementsByTagNameNS(TEI_NS, localName);
        return nodes.getLength() == 0 ? null : (Element) nodes.item(0);
    }

    private Element findFirstByAttribute(Element parent, String localName, String attributeName, String attributeValue) {
        NodeList nodes = parent.getElementsByTagNameNS(TEI_NS, localName);
        for (int i = 0; i < nodes.getLength(); i++) {
            Element element = (Element) nodes.item(i);
            if (attributeValue.equalsIgnoreCase(element.getAttribute(attributeName))) {
                return element;
            }
        }
        return null;
    }

    private String localName(Node node) {
        String local = node.getLocalName();
        if (local != null) {
            return local;
        }
        String name = node.getNodeName();
        int colon = name == null ? -1 : name.indexOf(':');
        return colon >= 0 ? name.substring(colon + 1) : name;
    }

    private String text(Element element) {
        if (element == null) {
            return "";
        }
        String value = element.getTextContent();
        return value == null ? "" : value;
    }

    private String collapseWhitespace(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("\\s+", " ").trim();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
