package com.researchos.links;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.links.dto.DocumentLinkResponse;
import com.researchos.links.mapper.DocumentLinkMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperChunk;
import com.researchos.literature.PaperReference;
import com.researchos.literature.PaperService;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperReferenceMapper;
import com.researchos.task.TaskRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 文献内链接用例：仅从当前文献的参考文献、DOI 与正文 URL 提取归档，
 * 不联网抓取网页正文；同文献内按规范化哈希去重，重复收集不会产生重复记录。
 */
@Service
public class DocumentLinkService {

    private static final Logger log = LoggerFactory.getLogger(DocumentLinkService.class);
    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s<>\"'）】)\\]]+");
    private static final Pattern DOI_PATTERN = Pattern.compile("10\\.\\d{4,9}/[-._;()/:A-Za-z0-9]+");
    private static final Pattern TRAILING = Pattern.compile("[.,;:!?'\"）】)\\]}>]+$");
    private static final Set<String> LINK_TYPES = Set.of("REFERENCE", "DOI", "URL");
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_CHUNKS = 400;
    private static final int MAX_TEXT = 1000;

    private final PaperService paperService;
    private final PaperMapper paperMapper;
    private final PaperChunkMapper paperChunkMapper;
    private final PaperReferenceMapper paperReferenceMapper;
    private final DocumentLinkMapper linkMapper;

    public DocumentLinkService(PaperService paperService, PaperMapper paperMapper,
                               PaperChunkMapper paperChunkMapper,
                               PaperReferenceMapper paperReferenceMapper,
                               DocumentLinkMapper linkMapper) {
        this.paperService = paperService;
        this.paperMapper = paperMapper;
        this.paperChunkMapper = paperChunkMapper;
        this.paperReferenceMapper = paperReferenceMapper;
        this.linkMapper = linkMapper;
    }

    /**
     * 任务执行入口：从文献元数据、参考文献与正文中提取链接并归档。
     * 返回新增数量与当前总数，重复项按唯一键直接跳过。
     */
    public LinkCollectResult collectForTask(TaskRecord task) {
        Long paperId = task.getBusinessId();
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文献不存在或已删除");
        }
        int created = 0;
        created += save(paperId, "DOI", null, paper.getDoi(), paper.getTitle(), null,
                paper.getDoi(), doiHashSource(paper.getDoi()));

        for (PaperReference reference : paperReferenceMapper.selectList(
                new LambdaQueryWrapper<PaperReference>()
                        .eq(PaperReference::getPaperId, paperId)
                        .eq(PaperReference::getDeleted, 0L))) {
            String doi = trimToNull(reference.getCitedDoi());
            String hashSource = doi != null ? doiHashSource(doi)
                    : "ref:" + safe(reference.getCitedTitle()) + "|" + safe(reference.getRawText());
            created += save(paperId, "REFERENCE", null, doi, reference.getCitedTitle(),
                    reference.getEvidencePage(), reference.getRawText(), hashSource);
        }

        for (PaperChunk chunk : paperChunkMapper.selectList(
                new LambdaQueryWrapper<PaperChunk>()
                        .eq(PaperChunk::getPaperId, paperId)
                        .eq(PaperChunk::getDeleted, 0L)
                        .orderByAsc(PaperChunk::getChunkIndex)
                        .last("LIMIT " + MAX_CHUNKS))) {
            String text = chunk.getChunkText();
            if (text == null || text.isBlank()) {
                continue;
            }
            for (String url : extract(URL_PATTERN, text)) {
                String normalized = normalizeUrl(url);
                created += save(paperId, "URL", normalized, null, null, chunk.getPageNumber(),
                        url, "url:" + normalized.toLowerCase(Locale.ROOT));
            }
            for (String doi : extract(DOI_PATTERN, text)) {
                String normalized = normalizeDoi(doi);
                created += save(paperId, "DOI", null, normalized, null, chunk.getPageNumber(),
                        doi, doiHashSource(normalized));
            }
        }
        long total = linkMapper.selectCount(new LambdaQueryWrapper<DocumentLink>()
                .eq(DocumentLink::getPaperId, paperId)
                .eq(DocumentLink::getDeleted, 0L));
        log.info("链接收集完成 paperId={} created={} total={}", paperId, created, total);
        return new LinkCollectResult(created, total, paperId);
    }

    public PageResult<DocumentLinkResponse> list(Long paperId, String linkType, int pageNum,
                                                 int pageSize, Long userId, String roleCode) {
        paperService.requireAccessible(paperId, userId, roleCode);
        String type = linkType == null || linkType.isBlank() ? null
                : linkType.trim().toUpperCase(Locale.ROOT);
        if (type != null && !LINK_TYPES.contains(type)) {
            throw new BusinessException(ResultCode.PARAM_VALIDATION_FAILED,
                    "linkType 仅支持 REFERENCE / DOI / URL");
        }
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Page<DocumentLink> page = linkMapper.selectPage(new Page<>(safePageNum, safePageSize),
                new LambdaQueryWrapper<DocumentLink>()
                        .eq(DocumentLink::getPaperId, paperId)
                        .eq(DocumentLink::getDeleted, 0L)
                        .eq(type != null, DocumentLink::getLinkType, type)
                        .orderByAsc(DocumentLink::getLinkType)
                        .orderByAsc(DocumentLink::getId));
        List<DocumentLinkResponse> records = page.getRecords().stream()
                .map(row -> new DocumentLinkResponse(row.getId(), row.getPaperId(), row.getLinkType(),
                        row.getUrl(), row.getDoi(), row.getTitle(), row.getSourcePage(),
                        row.getRawText(), row.getCreatedAt()))
                .toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    private int save(Long paperId, String linkType, String url, String doi, String title,
                     Integer sourcePage, String rawText, String hashSource) {
        String identifier = hashSource == null || hashSource.isBlank() ? null : hashSource.trim();
        if (identifier == null && url == null && doi == null && (rawText == null || rawText.isBlank())) {
            return 0;
        }
        DocumentLink row = new DocumentLink();
        row.setPaperId(paperId);
        row.setLinkType(linkType);
        row.setUrl(truncate(url, MAX_TEXT));
        row.setDoi(truncate(trimToNull(doi), 255));
        row.setTitle(truncate(trimToNull(title), 500));
        row.setSourcePage(sourcePage);
        row.setRawText(truncate(trimToNull(rawText), MAX_TEXT));
        row.setUrlHash(identifier == null ? sha256("raw:" + safe(rawText)) : sha256(identifier));
        row.setDeleted(0L);
        try {
            linkMapper.insert(row);
            return 1;
        } catch (DuplicateKeyException ex) {
            return 0;
        }
    }

    private List<String> extract(Pattern pattern, String text) {
        List<String> values = new ArrayList<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find() && values.size() < 50) {
            String value = TRAILING.matcher(matcher.group()).replaceAll("");
            if (!value.isBlank()) {
                values.add(value);
            }
        }
        return values;
    }

    private String normalizeUrl(String url) {
        return TRAILING.matcher(url.trim()).replaceAll("");
    }

    private String normalizeDoi(String doi) {
        String value = TRAILING.matcher(doi.trim()).replaceAll("");
        return value.toLowerCase(Locale.ROOT);
    }

    private String doiHashSource(String doi) {
        String normalized = trimToNull(doi);
        return normalized == null ? null : "doi:" + normalizeDoi(normalized);
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte item : hash) {
                hex.append(String.format("%02x", item));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    /** 链接收集结果：新增条数与当前总数用于任务提示与运行产物回显 */
    public record LinkCollectResult(int created, long total, Long paperId) {
    }
}
