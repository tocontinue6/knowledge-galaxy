package com.researchos.literature;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.file.StoredFile;
import com.researchos.file.mapper.FileMapper;
import com.researchos.literature.dto.OutlineItem;
import com.researchos.literature.dto.PaperPageResponse;
import com.researchos.literature.dto.PaperParagraphResponse;
import com.researchos.literature.dto.PaperResponse;
import com.researchos.literature.dto.PaperUpdateRequest;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperPageMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.literature.parse.SectionDetector;
import com.researchos.project.ProjectAccessGuard;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 文献读取用例。访问控制必须经 biz_project_paper 关联到项目，
 * 因为 paper 本身不带 project_id。
 */
@Service
public class PaperService {

    /** 章节编号前缀：1 / 1.2 / 1.2.3 形式，用于推断目录层级 */
    private static final Pattern OUTLINE_NUMBER = Pattern.compile("^\\s*(\\d+(?:\\.\\d+)*)(?=[\\s.、:：]|$)");
    private static final int MAX_OUTLINE_LEVEL = 3;

    private final PaperMapper paperMapper;
    private final PaperPageMapper paperPageMapper;
    private final PaperChunkMapper paperChunkMapper;
    private final ProjectPaperMapper projectPaperMapper;
    private final ProjectAccessGuard accessGuard;
    private final FileMapper fileMapper;
    private final SectionDetector sectionDetector;

    public PaperService(PaperMapper paperMapper, PaperPageMapper paperPageMapper,
                        PaperChunkMapper paperChunkMapper, ProjectPaperMapper projectPaperMapper,
                        ProjectAccessGuard accessGuard, FileMapper fileMapper,
                        SectionDetector sectionDetector) {
        this.paperMapper = paperMapper;
        this.paperPageMapper = paperPageMapper;
        this.paperChunkMapper = paperChunkMapper;
        this.projectPaperMapper = projectPaperMapper;
        this.accessGuard = accessGuard;
        this.fileMapper = fileMapper;
        this.sectionDetector = sectionDetector;
    }

    public PaperResponse get(Long paperId, Long userId, String roleCode) {
        Paper paper = requireAccessible(paperId, userId, roleCode);
        return toResponse(paper);
    }

    /**
     * DOCX 段落列表：复用解析后的分块（一段一块），供阅读器渲染与选区定位。
     */
    public List<PaperParagraphResponse> paragraphs(Long paperId, Long userId, String roleCode) {
        requireAccessible(paperId, userId, roleCode);
        return paperChunkMapper.selectList(new LambdaQueryWrapper<PaperChunk>()
                        .eq(PaperChunk::getPaperId, paperId)
                        .eq(PaperChunk::getDeleted, 0L)
                        .orderByAsc(PaperChunk::getChunkIndex))
                .stream()
                .map(chunk -> new PaperParagraphResponse(
                        chunk.getParagraphIndex() != null ? chunk.getParagraphIndex()
                                : chunk.getChunkIndex(),
                        chunk.getHeadingPath(), chunk.getChunkText()))
                .toList();
    }

    public PaperPageResponse page(Long paperId, int pageNumber, Long userId, String roleCode) {
        Paper paper = requireAccessible(paperId, userId, roleCode);
        if (pageNumber < 1 || (paper.getPageCount() != null && pageNumber > paper.getPageCount())) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "页码超出范围");
        }
        List<PaperPage> pages = paperPageMapper.selectList(new LambdaQueryWrapper<PaperPage>()
                .eq(PaperPage::getPaperId, paperId)
                .eq(PaperPage::getPageNumber, pageNumber)
                .eq(PaperPage::getDeleted, 0L)
                .last("LIMIT 1"));
        if (pages.isEmpty()) {
            throw new BusinessException(ResultCode.NOT_FOUND, "该页文本不存在");
        }
        PaperPage page = pages.get(0);
        return new PaperPageResponse(page.getPageNumber(), page.getPageText(), page.getCharCount());
    }

    /**
     * 阅读器目录：PDF 从页面文本识别摘要、章节与参考文献等标题并取首次出现的页码；
     * DOCX 复用分块标题路径；未识别出标题时回退到分块章节标题聚合。
     */
    public List<OutlineItem> outline(Long paperId, Long userId, String roleCode) {
        Paper paper = requireAccessible(paperId, userId, roleCode);
        if (!isDocx(paper)) {
            List<OutlineItem> pageOutline = outlineFromPages(paperId);
            if (!pageOutline.isEmpty()) {
                return pageOutline;
            }
        }
        return outlineFromChunks(paperId);
    }

    private boolean isDocx(Paper paper) {
        StoredFile file = paper.getFileId() == null ? null : fileMapper.selectById(paper.getFileId());
        return file != null && "DOCX".equalsIgnoreCase(file.getFileType());
    }

    /** 逐页扫描文本行，识别真实章节标题并按首次出现去重 */
    private List<OutlineItem> outlineFromPages(Long paperId) {
        List<PaperPage> pages = paperPageMapper.selectList(new LambdaQueryWrapper<PaperPage>()
                .eq(PaperPage::getPaperId, paperId)
                .eq(PaperPage::getDeleted, 0L)
                .orderByAsc(PaperPage::getPageNumber));
        Map<String, OutlineItem> items = new LinkedHashMap<>();
        for (PaperPage page : pages) {
            if (page.getPageText() == null || page.getPageText().isBlank()) {
                continue;
            }
            for (String rawLine : page.getPageText().split("\n")) {
                int level = sectionDetector.headingLevel(rawLine);
                if (level <= 0) {
                    continue;
                }
                String title = sectionDetector.normalizeHeading(rawLine);
                if (title.isEmpty()) {
                    continue;
                }
                String key = title.toLowerCase(Locale.ROOT);
                items.putIfAbsent(key, new OutlineItem(title, page.getPageNumber(), level));
            }
        }
        return new ArrayList<>(items.values());
    }

    /** 回退方案：按分块顺序聚合章节标题，取每个章节首次出现的页码 */
    private List<OutlineItem> outlineFromChunks(Long paperId) {
        List<PaperChunk> chunks = paperChunkMapper.selectList(new LambdaQueryWrapper<PaperChunk>()
                .eq(PaperChunk::getPaperId, paperId)
                .eq(PaperChunk::getDeleted, 0L)
                .orderByAsc(PaperChunk::getChunkIndex));
        Map<String, Integer> firstPage = new LinkedHashMap<>();
        for (PaperChunk chunk : chunks) {
            String title = chunk.getSectionTitle();
            if (title != null && !title.isBlank()) {
                firstPage.putIfAbsent(title, chunk.getPageNumber());
            }
        }
        List<OutlineItem> items = new ArrayList<>();
        firstPage.forEach((title, page) -> items.add(new OutlineItem(title, page, resolveOutlineLevel(title))));
        return items;
    }

    /**
     * 目录层级推断：DOCX 标题路径按 " > " 段数分级；带点分编号（1 / 1.2 / 1.2.3）
     * 按编号段数分级，其余标题视为一级。仅用于展示缩进，不影响跳转页码。
     */
    private int resolveOutlineLevel(String title) {
        if (title.contains(" > ")) {
            return Math.min(title.split(" > ").length, MAX_OUTLINE_LEVEL);
        }
        Matcher matcher = OUTLINE_NUMBER.matcher(title);
        if (matcher.find()) {
            return Math.min(matcher.group(1).split("\\.").length, MAX_OUTLINE_LEVEL);
        }
        return 1;
    }

    public PaperResponse findByFile(Long fileId, Long userId, String roleCode) {
        List<Paper> papers = paperMapper.selectList(new LambdaQueryWrapper<Paper>()
                .eq(Paper::getFileId, fileId)
                .eq(Paper::getDeleted, 0L)
                .last("LIMIT 1"));
        if (papers.isEmpty()) {
            throw new BusinessException(ResultCode.NOT_FOUND, "该文件尚未解析为文献");
        }
        return toResponse(requireAccessible(papers.get(0).getId(), userId, roleCode));
    }

    /**
     * 人工修正元数据。文献是跨项目共享实体，修改对所有关联项目生效。
     */
    public PaperResponse updateMetadata(Long paperId, Long userId, String roleCode, PaperUpdateRequest request) {
        requireAccessible(paperId, userId, roleCode);
        Paper patch = new Paper();
        patch.setId(paperId);
        patch.setTitle(request.title().trim());
        patch.setAuthors(request.authors() == null ? null : JsonUtils.toJson(request.authors()));
        patch.setKeywords(request.keywords() == null ? null : JsonUtils.toJson(request.keywords()));
        patch.setPublicationYear(request.publicationYear());
        patch.setJournal(request.journal());
        patch.setDoi(request.doi());
        patch.setAbstractText(request.abstractText());
        patch.setMetadataSource("MANUAL");
        paperMapper.updateById(patch);
        return toResponse(paperMapper.selectById(paperId));
    }

    /**
     * 项目范围内的文献访问：既校验项目归属，也校验文献确实关联在当前项目下。
     */
    public Paper requireAccessibleInProject(Long projectId, Long paperId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        Paper paper = requireAccessible(paperId, userId, roleCode);
        Long linkCount = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L));
        if (linkCount == null || linkCount == 0L) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "所选文献不属于当前项目");
        }
        return paper;
    }

    public Paper requireAccessible(Long paperId, Long userId, String roleCode) {
        Paper paper = requireExisting(paperId);
        // 创建者始终可访问：解除全部项目关联后文献仍可读、可重新关联
        if (paper.getCreatedBy() != null && paper.getCreatedBy().equals(userId)) {
            return paper;
        }
        List<ProjectPaper> links = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L));
        if (links.isEmpty()) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文献未关联任何项目");
        }
        for (ProjectPaper link : links) {
            try {
                accessGuard.require(link.getProjectId(), userId, roleCode);
                return paper;
            } catch (BusinessException ignored) {
                // 继续尝试用户可见的其他项目
            }
        }
        throw new BusinessException(ResultCode.FORBIDDEN, "无权访问该文献");
    }

    /** 当前用户可访问的文献列表：创建者本人或关联到本人项目；管理员不限 */
    public List<Paper> listAccessible(Long userId, String roleCode, int limit) {
        Long scopeUserId = "ADMIN".equals(roleCode) ? null : userId;
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return projectPaperMapper.selectAccessiblePaperEntities(scopeUserId, safeLimit);
    }

    public long countAccessible(Long userId, String roleCode) {
        Long scopeUserId = "ADMIN".equals(roleCode) ? null : userId;
        return projectPaperMapper.countAccessiblePapers(scopeUserId);
    }

    /** 文献访问判定：不抛异常，供全局检索与引用校验复用 */
    public boolean canAccess(Long paperId, Long userId, String roleCode) {
        if (paperId == null) {
            return false;
        }
        if ("ADMIN".equals(roleCode)) {
            Paper paper = paperMapper.selectById(paperId);
            return paper != null && (paper.getDeleted() == null || paper.getDeleted() == 0L);
        }
        try {
            requireAccessible(paperId, userId, roleCode);
            return true;
        } catch (BusinessException ex) {
            return false;
        }
    }

    /** 仅校验文献存在且未删除，不校验用户访问权限 */
    public Paper requireExisting(Long paperId) {
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文献不存在或已删除");
        }
        return paper;
    }

    /** 查询论文标题，供会话列表/最近会话展示；论文不存在或已删除返回 null */
    public String titleOf(Long paperId) {
        if (paperId == null) {
            return null;
        }
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            return null;
        }
        return paper.getTitle();
    }

    private PaperResponse toResponse(Paper paper) {
        StoredFile file = paper.getFileId() == null ? null : fileMapper.selectById(paper.getFileId());
        return new PaperResponse(paper.getId(), paper.getFileId(),
                file == null ? "PDF" : file.getFileType(), paper.getTitle(),
                toList(paper.getAuthors()), paper.getAbstractText(), toList(paper.getKeywords()),
                paper.getPublicationYear(), paper.getJournal(), paper.getDoi(), paper.getLanguage(),
                paper.getParseStatus(), paper.getPageCount(), paper.getChunkCount(),
                paper.getMetadataSource(), paper.getCreatedAt());
    }

    private List<String> toList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        String[] values = JsonUtils.fromJson(json, String[].class);
        return values == null ? List.of() : Arrays.asList(values);
    }
}
