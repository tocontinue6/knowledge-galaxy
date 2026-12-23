package com.researchos.literature;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.file.FolderService;
import com.researchos.literature.dto.PaperImportRequest;
import com.researchos.literature.dto.PaperImportResponse;
import com.researchos.literature.mapper.PaperImportMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.project.ProjectAccessGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 文献导入用例：DOI / 链接 / 手工元数据三种入口统一落成 biz_paper + biz_project_paper。
 * 导入的文献没有 PDF，parseStatus 固定 PENDING，等待后续上传原文再解析。
 */
@Service
public class PaperImportService {

    /** DOI 形态：10.{4-9 位注册号}/{后缀}，从 doi.org 链接里抽取时忽略尾部标点 */
    private static final Pattern DOI_PATTERN = Pattern.compile("10\\.\\d{4,9}/[^\\s\"<>,;]+");
    /** 常见 DOI 前缀，统一剥离以便查重与引用生成 */
    private static final String[] DOI_PREFIXES = {
            "https://doi.org/", "http://doi.org/", "https://dx.doi.org/", "http://dx.doi.org/", "doi:"
    };
    private static final int MAX_AUTHOR_COUNT = 50;

    private final ProjectAccessGuard accessGuard;
    private final PaperMapper paperMapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final PaperImportMapper paperImportMapper;
    private final FolderService folderService;

    public PaperImportService(ProjectAccessGuard accessGuard, PaperMapper paperMapper,
                              ProjectPaperMapper projectPaperMapper, PaperImportMapper paperImportMapper,
                              FolderService folderService) {
        this.accessGuard = accessGuard;
        this.paperMapper = paperMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.paperImportMapper = paperImportMapper;
        this.folderService = folderService;
    }

    @Transactional(rollbackFor = Exception.class)
    public PaperImportResponse importPaper(Long projectId, Long userId, String roleCode,
                                           PaperImportRequest request) {
        return importPaper(projectId, userId, roleCode, request, 0L);
    }

    @Transactional(rollbackFor = Exception.class)
    public PaperImportResponse importPaper(Long projectId, Long userId, String roleCode,
                                           PaperImportRequest request, Long folderId) {
        accessGuard.require(projectId, userId, roleCode);
        long targetFolderId = folderId == null ? 0L : folderId;
        folderService.requireInProject(targetFolderId, projectId);

        String doi = resolveDoi(request.doi(), request.url());
        String title = trimToNull(request.title());
        if (title == null && doi == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请至少填写文献标题或 DOI");
        }
        // 只填了 DOI 时用 DOI 兜底为标题，保证文献列表可读
        if (title == null) {
            title = doi;
        }

        Long duplicateId = paperImportMapper.selectDuplicatePaperId(projectId, doi, title);
        if (duplicateId != null) {
            Paper duplicate = paperMapper.selectById(duplicateId);
            throw new DuplicatePaperException(duplicateId, duplicate == null ? null : duplicate.getTitle());
        }

        List<String> authors = normalizeAuthors(request.authors());
        Paper paper = new Paper();
        paper.setTitle(title);
        paper.setAuthors(authors.isEmpty() ? null : JsonUtils.toJson(authors));
        paper.setDoi(doi);
        paper.setJournal(trimToNull(request.journal()));
        paper.setPublicationYear(request.publicationYear());
        paper.setParseStatus("PENDING");
        paper.setPageCount(0);
        paper.setChunkCount(0);
        paper.setMetadataSource("MANUAL");
        paper.setCreatedBy(userId);
        paper.setUpdatedBy(userId);
        paperMapper.insert(paper);

        ProjectPaper link = new ProjectPaper();
        link.setProjectId(projectId);
        link.setPaperId(paper.getId());
        link.setFolderId(targetFolderId);
        link.setAddedBy(userId);
        link.setReadingStatus("UNREAD");
        link.setIsFavorite(0);
        link.setCreatedBy(userId);
        link.setUpdatedBy(userId);
        projectPaperMapper.insert(link);

        return new PaperImportResponse(paper.getId(), projectId, title, authors,
                paper.getPublicationYear(), paper.getJournal(), doi, paper.getParseStatus());
    }

    /**
     * DOI 归一：优先使用显式 DOI，其次从链接中抽取；两者都拿不到且填了链接时明确报错，
     * 避免静默丢弃用户填写的链接。
     */
    private String resolveDoi(String rawDoi, String rawUrl) {
        String direct = trimToNull(rawDoi);
        if (direct != null) {
            return stripDoiPrefix(direct);
        }
        String url = trimToNull(rawUrl);
        if (url == null) {
            return null;
        }
        String extracted = extractDoi(url);
        if (extracted == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "该链接中未识别到 DOI，请填写 DOI 或手工补充标题等信息");
        }
        return extracted;
    }

    private String stripDoiPrefix(String doi) {
        for (String prefix : DOI_PREFIXES) {
            if (doi.regionMatches(true, 0, prefix, 0, prefix.length())) {
                String stripped = trimToNull(doi.substring(prefix.length()));
                if (stripped != null) {
                    return stripped;
                }
            }
        }
        return doi;
    }

    private String extractDoi(String url) {
        Matcher matcher = DOI_PATTERN.matcher(url);
        if (!matcher.find()) {
            return null;
        }
        String doi = matcher.group();
        // 链接末尾常见 "." ")" 等标点，需要剥掉才是完整 DOI
        while (!doi.isEmpty() && ".,;)]}".indexOf(doi.charAt(doi.length() - 1)) >= 0) {
            doi = doi.substring(0, doi.length() - 1);
        }
        return trimToNull(doi);
    }

    private List<String> normalizeAuthors(List<String> authors) {
        if (authors == null || authors.isEmpty()) {
            return List.of();
        }
        return authors.stream()
                .map(this::trimToNull)
                .filter(author -> author != null)
                .distinct()
                .limit(MAX_AUTHOR_COUNT)
                .toList();
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
