package com.researchos.integration.zotero.provider;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.integration.zotero.client.ZoteroWebApiClient;
import com.researchos.integration.zotero.config.ZoteroProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zotero Web API v3 的 Provider 实现：把 Zotero 原始 JSON 转换为内部统一业务对象，
 * 负责分页循环、字段容错与条目类型过滤，不把 Zotero 结构渗透到业务层。
 */
@Component
public class WebZoteroProvider implements ZoteroProvider {

    private static final Logger log = LoggerFactory.getLogger(WebZoteroProvider.class);
    private static final int PAGE_LIMIT = 100;
    private static final int MAX_COLLECTION_PAGES = 10;
    private static final int MAX_CHILDREN_PAGES = 5;
    private static final Pattern YEAR_PATTERN = Pattern.compile("(1[5-9]\\d{2}|20\\d{2})");

    private final ZoteroWebApiClient client;
    private final ZoteroProperties properties;

    public WebZoteroProvider(ZoteroWebApiClient client, ZoteroProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    @Override
    public List<LibraryInfo> getLibraries(ZoteroConnectionContext context) {
        List<LibraryInfo> libraries = new ArrayList<>();
        String username = context.externalUsername() == null || context.externalUsername().isBlank()
                ? "个人文献库" : context.externalUsername();
        libraries.add(new LibraryInfo("USER", context.externalUserId(), username));
        try {
            ZoteroWebApiClient.ApiResponse response = client.get(context.credential(),
                    "/users/" + context.externalUserId() + "/groups", Map.of("limit", "100"));
            Object parsed = JsonUtils.fromJson(response.body(), Object.class);
            if (parsed instanceof List<?> groups) {
                for (Object raw : groups) {
                    if (!(raw instanceof Map<?, ?> group)) {
                        continue;
                    }
                    Object id = group.get("id");
                    if (id == null) {
                        continue;
                    }
                    Object name = group.get("name");
                    libraries.add(new LibraryInfo("GROUP", String.valueOf(id),
                            name == null || String.valueOf(name).isBlank()
                                    ? "群组 " + id : String.valueOf(name)));
                }
            }
        } catch (BusinessException ex) {
            if (ex.getResultCode() != ResultCode.ZOTERO_PERMISSION_DENIED) {
                throw ex;
            }
            log.warn("Zotero 凭证无群组列表权限，仅返回个人文献库");
        }
        return libraries;
    }

    @Override
    public List<CollectionInfo> getCollections(ZoteroConnectionContext context, String libraryType, String libraryId) {
        List<CollectionInfo> result = new ArrayList<>();
        String basePath = "/" + libraryPrefix(libraryType) + "/" + libraryId + "/collections";
        int start = 0;
        for (int page = 0; page < MAX_COLLECTION_PAGES; page++) {
            Map<String, String> query = new LinkedHashMap<>();
            query.put("limit", String.valueOf(PAGE_LIMIT));
            query.put("start", String.valueOf(start));
            ZoteroWebApiClient.ApiResponse response = client.get(context.credential(), basePath, query);
            Object parsed = JsonUtils.fromJson(response.body(), Object.class);
            if (!(parsed instanceof List<?> rows) || rows.isEmpty()) {
                break;
            }
            for (Object raw : rows) {
                if (raw instanceof Map<?, ?> row) {
                    CollectionInfo info = parseCollection(row);
                    if (info != null) {
                        result.add(info);
                    }
                }
            }
            if (rows.size() < PAGE_LIMIT) {
                break;
            }
            start += PAGE_LIMIT;
        }
        return result;
    }

    @Override
    public ItemPage getItems(ZoteroConnectionContext context, String libraryType, String libraryId,
                             String collectionKey, int page, int pageSize) {
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(pageSize, 1), 100);
        int start = (safePage - 1) * safeSize;
        String basePath = "/" + libraryPrefix(libraryType) + "/" + libraryId;
        if (collectionKey != null && !collectionKey.isBlank()) {
            basePath += "/collections/" + collectionKey;
        }
        basePath += "/items/top";
        Map<String, String> query = new LinkedHashMap<>();
        query.put("limit", String.valueOf(safeSize));
        query.put("start", String.valueOf(start));
        ZoteroWebApiClient.ApiResponse response = client.get(context.credential(), basePath, query);
        List<ItemSummary> items = parseItems(response.body());
        int total = response.totalResults() >= 0 ? response.totalResults() : start + items.size();
        return new ItemPage(items, total);
    }

    @Override
    public ItemDetail getItem(ZoteroConnectionContext context, String libraryType, String libraryId, String itemKey) {
        String basePath = "/" + libraryPrefix(libraryType) + "/" + libraryId;
        ZoteroWebApiClient.ApiResponse itemResponse = client.get(context.credential(),
                basePath + "/items/" + itemKey, Map.of());
        Object parsed = JsonUtils.fromJson(itemResponse.body(), Object.class);
        if (!(parsed instanceof Map<?, ?> row)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "Zotero 条目不存在");
        }
        ItemSummary item = parseItem(row);
        if (item == null) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "该 Zotero 条目不是可导入的文献类型");
        }
        List<AttachmentInfo> attachments = new ArrayList<>();
        int annotationCount = 0;
        for (Map<?, ?> child : fetchChildren(context, libraryType, libraryId, itemKey)) {
            Map<?, ?> data = child.get("data") instanceof Map<?, ?> dataMap ? dataMap : child;
            String childType = stringOf(data.get("itemType"), "");
            if ("attachment".equalsIgnoreCase(childType)) {
                attachments.add(new AttachmentInfo(
                        stringOf(data.get("key"), ""),
                        stringOf(data.get("title"), "附件"),
                        stringOf(data.get("contentType"), ""),
                        stringOf(data.get("linkMode"), "")));
            } else if ("annotation".equalsIgnoreCase(childType)) {
                annotationCount++;
            }
        }
        return new ItemDetail(item, attachments, annotationCount);
    }

    @Override
    public List<AnnotationInfo> getItemAnnotations(ZoteroConnectionContext context, String libraryType,
                                                   String libraryId, String itemKey) {
        List<AnnotationInfo> result = new ArrayList<>();
        for (Map<?, ?> child : fetchChildren(context, libraryType, libraryId, itemKey)) {
            Map<?, ?> data = child.get("data") instanceof Map<?, ?> dataMap ? dataMap : child;
            String childType = stringOf(data.get("itemType"), "");
            if (!"annotation".equalsIgnoreCase(childType)) {
                continue;
            }
            AnnotationInfo info = parseAnnotation(child, data);
            if (info != null) {
                result.add(info);
            }
        }
        return result;
    }

    @Override
    public ChangedItems fetchChangedItems(ZoteroConnectionContext context, String libraryType,
                                          String libraryId, long sinceVersion) {
        List<ItemSummary> result = new ArrayList<>();
        long latestVersion = sinceVersion;
        String basePath = "/" + libraryPrefix(libraryType) + "/" + libraryId + "/items/top";
        int start = 0;
        for (int page = 0; page < MAX_CHILDREN_PAGES; page++) {
            Map<String, String> query = new LinkedHashMap<>();
            query.put("limit", String.valueOf(PAGE_LIMIT));
            query.put("start", String.valueOf(start));
            Map<String, String> headers = new LinkedHashMap<>();
            // since=0 表示尚无游标，同样携带版本头以走增量接口语义（返回全部可视为自 0 起的变更）
            headers.put("If-Modified-Since-Version", String.valueOf(sinceVersion));
            ZoteroWebApiClient.ApiResponse response = client.get(context.credential(), basePath, query, headers);
            if (response.lastModifiedVersion() != null && response.lastModifiedVersion() > latestVersion) {
                latestVersion = response.lastModifiedVersion();
            }
            List<ItemSummary> pageItems = parseItems(response.body());
            if (pageItems.isEmpty()) {
                break;
            }
            result.addAll(pageItems);
            if (pageItems.size() < PAGE_LIMIT) {
                break;
            }
            start += PAGE_LIMIT;
        }
        return new ChangedItems(result, latestVersion);
    }

    /** 分页读取条目子项（附件与批注），统一返回原始行，由调用方按 data 字段解析 */
    private List<Map<?, ?>> fetchChildren(ZoteroConnectionContext context, String libraryType,
                                          String libraryId, String itemKey) {
        List<Map<?, ?>> result = new ArrayList<>();
        String basePath = "/" + libraryPrefix(libraryType) + "/" + libraryId + "/items/" + itemKey + "/children";
        int start = 0;
        for (int page = 0; page < MAX_CHILDREN_PAGES; page++) {
            Map<String, String> query = new LinkedHashMap<>();
            query.put("limit", String.valueOf(PAGE_LIMIT));
            query.put("start", String.valueOf(start));
            ZoteroWebApiClient.ApiResponse response = client.get(context.credential(), basePath, query);
            Object parsed = JsonUtils.fromJson(response.body(), Object.class);
            if (!(parsed instanceof List<?> rows) || rows.isEmpty()) {
                break;
            }
            for (Object raw : rows) {
                if (raw instanceof Map<?, ?> row) {
                    result.add(row);
                }
            }
            if (rows.size() < PAGE_LIMIT) {
                break;
            }
            start += PAGE_LIMIT;
        }
        return result;
    }

    private AnnotationInfo parseAnnotation(Map<?, ?> row, Map<?, ?> data) {
        Object key = data.get("key");
        if (key == null) {
            return null;
        }
        String annotationType = stringOf(data.get("annotationType"), "");
        if (annotationType.isBlank()) {
            return null;
        }
        long version = toLong(data.get("version"), toLong(row.get("version"), 0L));
        return new AnnotationInfo(String.valueOf(key), version, annotationType,
                stringOf(data.get("annotationText"), null),
                stringOf(data.get("annotationComment"), null),
                stringOf(data.get("annotationColor"), null),
                stringOf(data.get("annotationPosition"), null),
                stringOf(data.get("annotationSortIndex"), null),
                parseTags(data.get("tags")));
    }

    private List<String> parseTags(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> tags = new ArrayList<>();
        for (Object raw : list) {
            if (raw instanceof Map<?, ?> map) {
                String tag = stringOf(map.get("tag"), null);
                if (tag != null && !tag.isBlank()) {
                    tags.add(tag);
                }
            } else if (raw instanceof String text && !text.isBlank()) {
                tags.add(text);
            }
        }
        return tags;
    }

    @Override
    public FileContent downloadAttachment(ZoteroConnectionContext context, String libraryType, String libraryId,
                                          String attachmentKey) {
        String path = "/" + libraryPrefix(libraryType) + "/" + libraryId
                + "/items/" + attachmentKey + "/file";
        long maxBytes = (long) properties.getMaxPdfSizeMb() * 1024L * 1024L;
        byte[] bytes = client.downloadBytes(context.credential(), path, maxBytes);
        return new FileContent(bytes, "application/pdf");
    }

    private CollectionInfo parseCollection(Map<?, ?> row) {
        Map<?, ?> data = row.get("data") instanceof Map<?, ?> dataMap ? dataMap : row;
        Object key = data.get("key");
        if (key == null) {
            return null;
        }
        Object name = data.get("name");
        Object parent = data.get("parentCollection");
        String parentKey = parent instanceof String text && !text.isBlank() ? text : null;
        long version = toLong(data.get("version"), toLong(row.get("version"), 0L));
        return new CollectionInfo(String.valueOf(key),
                name == null || String.valueOf(name).isBlank() ? "未命名分类" : String.valueOf(name),
                parentKey, version);
    }

    private List<ItemSummary> parseItems(String body) {
        Object parsed = JsonUtils.fromJson(body, Object.class);
        if (!(parsed instanceof List<?> rows)) {
            return List.of();
        }
        List<ItemSummary> items = new ArrayList<>();
        for (Object raw : rows) {
            if (!(raw instanceof Map<?, ?> row)) {
                continue;
            }
            ItemSummary summary = parseItem(row);
            if (summary != null) {
                items.add(summary);
            }
        }
        return items;
    }

    private ItemSummary parseItem(Map<?, ?> row) {
        Map<?, ?> data = row.get("data") instanceof Map<?, ?> dataMap ? dataMap : row;
        Object key = data.get("key");
        if (key == null) {
            return null;
        }
        String itemType = stringOf(data.get("itemType"), "journalArticle");
        if ("attachment".equalsIgnoreCase(itemType) || "annotation".equalsIgnoreCase(itemType)
                || "note".equalsIgnoreCase(itemType)) {
            return null;
        }
        String title = stringOf(data.get("title"), "未命名条目");
        List<String> creators = parseCreators(data.get("creators"));
        String year = extractYear(stringOf(data.get("date"), ""));
        String publicationTitle = stringOf(data.get("publicationTitle"), null);
        String doi = stringOf(data.get("DOI"), null);
        long version = toLong(data.get("version"), toLong(row.get("version"), 0L));
        return new ItemSummary(String.valueOf(key), title, itemType, creators, year,
                publicationTitle, doi, version);
    }

    private List<String> parseCreators(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (Object raw : list) {
            if (!(raw instanceof Map<?, ?> creator)) {
                continue;
            }
            String name = stringOf(creator.get("name"), null);
            if (name == null || name.isBlank()) {
                String first = stringOf(creator.get("firstName"), "");
                String last = stringOf(creator.get("lastName"), "");
                name = (first + " " + last).trim();
            }
            if (name != null && !name.isBlank()) {
                names.add(name);
            }
        }
        return names;
    }

    private static String extractYear(String date) {
        if (date == null || date.isBlank()) {
            return null;
        }
        Matcher matcher = YEAR_PATTERN.matcher(date);
        return matcher.find() ? matcher.group(1) : null;
    }

    private static String stringOf(Object value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String text = String.valueOf(value);
        return text.isBlank() ? fallback : text;
    }

    private static long toLong(Object value, long fallback) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ex) {
                return fallback;
            }
        }
        return fallback;
    }

    private static String libraryPrefix(String libraryType) {
        return "GROUP".equalsIgnoreCase(libraryType) ? "groups" : "users";
    }
}
