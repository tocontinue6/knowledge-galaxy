package com.researchos.literature;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.knowledge.KnowledgeExtractionService;
import com.researchos.literature.dto.GlobalPaperItem;
import com.researchos.literature.dto.LinkPaperRequest;
import com.researchos.literature.dto.PaperDirectoryItem;
import com.researchos.literature.dto.PaperDirectoryReferenceItem;
import com.researchos.literature.dto.PaperListRow;
import com.researchos.literature.dto.ProjectPaperItem;
import com.researchos.literature.dto.ProjectPaperRow;
import com.researchos.literature.dto.ProjectPaperUpdateRequest;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectCorePaperMapper;
import com.researchos.literature.mapper.ProjectPaperMapper;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.reference.ReferencePaper;
import com.researchos.reference.mapper.ReferencePaperMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 文献中心用例：项目文献列表、关联/解除关联、阅读属性、全局文献。
 * 关联是软删除：解除一个项目的关联不影响其他项目，也不删除文献本体。
 */
@Service
public class ProjectPaperService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> READING_STATUS = Set.of("UNREAD", "READING", "READ");

    private final ProjectPaperMapper projectPaperMapper;
    private final PaperMapper paperMapper;
    private final ReferencePaperMapper referencePaperMapper;
    private final ProjectCorePaperMapper projectCorePaperMapper;
    private final ProjectAccessGuard accessGuard;
    private final KnowledgeExtractionService knowledgeExtractionService;

    public ProjectPaperService(ProjectPaperMapper projectPaperMapper, PaperMapper paperMapper,
                               ReferencePaperMapper referencePaperMapper,
                               ProjectCorePaperMapper projectCorePaperMapper,
                               ProjectAccessGuard accessGuard,
                               KnowledgeExtractionService knowledgeExtractionService) {
        this.projectPaperMapper = projectPaperMapper;
        this.paperMapper = paperMapper;
        this.referencePaperMapper = referencePaperMapper;
        this.projectCorePaperMapper = projectCorePaperMapper;
        this.accessGuard = accessGuard;
        this.knowledgeExtractionService = knowledgeExtractionService;
    }

    public PageResult<ProjectPaperItem> listByProject(Long projectId, Long userId, String roleCode,
                                                      String keyword, String readingStatus, Boolean favorite,
                                                      int pageNum, int pageSize) {
        accessGuard.require(projectId, userId, roleCode);
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Integer favoriteValue = favorite == null ? null : (favorite ? 1 : 0);
        String normalizedKeyword = (keyword == null || keyword.isBlank()) ? null : keyword.trim();
        String normalizedStatus = (readingStatus == null || readingStatus.isBlank()) ? null : readingStatus;

        IPage<ProjectPaperRow> page = projectPaperMapper.selectProjectPapers(
                new Page<>(safePageNum, safePageSize), projectId,
                normalizedKeyword, normalizedStatus, favoriteValue);
        List<ProjectPaperItem> records = page.getRecords().stream().map(this::toItem).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    /** 当前文件夹下无全文的仅元数据文献，供项目文献页展示与找回 */
    public List<ProjectPaperItem> listMetadataOnlyByFolder(Long projectId, Long userId, String roleCode,
                                                           Long folderId) {
        accessGuard.require(projectId, userId, roleCode);
        long targetFolderId = folderId == null ? 0L : folderId;
        return projectPaperMapper.selectMetadataOnlyByFolder(projectId, targetFolderId).stream()
                .map(this::toItem).toList();
    }

    /**
     * 知识图谱论文目录树：核心论文作为一级节点，其下“关联文献”挂载已解析并关联到项目的引用论文。
     * 仅返回当前项目内有效文献；未解析出文献的引用记录不进入选择器。
     */
    public List<PaperDirectoryItem> listPaperDirectory(Long projectId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        List<ProjectPaper> links = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getDeleted, 0L)
                .orderByAsc(ProjectPaper::getId));
        if (links == null || links.isEmpty()) {
            return List.of();
        }
        List<Long> paperIds = links.stream().map(ProjectPaper::getPaperId)
                .filter(java.util.Objects::nonNull).distinct().toList();
        if (paperIds.isEmpty()) {
            return List.of();
        }
        List<Paper> papers = paperMapper.selectList(new LambdaQueryWrapper<Paper>()
                .in(Paper::getId, paperIds)
                .eq(Paper::getDeleted, 0L));
        Map<Long, Paper> paperById = new LinkedHashMap<>();
        if (papers != null) {
            for (Paper paper : papers) {
                paperById.put(paper.getId(), paper);
            }
        }
        if (paperById.isEmpty()) {
            return List.of();
        }

        Map<Long, Paper> paperByFileId = new HashMap<>();
        for (Paper paper : paperById.values()) {
            if (paper.getFileId() != null) {
                paperByFileId.putIfAbsent(paper.getFileId(), paper);
            }
        }
        List<ReferencePaper> references = referencePaperMapper.selectList(
                new LambdaQueryWrapper<ReferencePaper>()
                        .eq(ReferencePaper::getProjectId, projectId)
                        .eq(ReferencePaper::getDeleted, 0L)
                        .orderByAsc(ReferencePaper::getCorePaperId)
                        .orderByAsc(ReferencePaper::getReferenceIndex)
                        .orderByAsc(ReferencePaper::getId));
        Map<Long, List<PaperDirectoryReferenceItem>> referencesByCore = new LinkedHashMap<>();
        Set<Long> referenceDerivedPaperIds = new HashSet<>();
        if (references != null) {
            for (ReferencePaper reference : references) {
                if (reference.getCorePaperId() == null || reference.getFileId() == null) {
                    continue;
                }
                Paper refPaper = paperByFileId.get(reference.getFileId());
                if (refPaper == null || !paperById.containsKey(refPaper.getId())) {
                    continue;
                }
                referenceDerivedPaperIds.add(refPaper.getId());
                List<PaperDirectoryReferenceItem> children = referencesByCore.computeIfAbsent(
                        reference.getCorePaperId(), key -> new ArrayList<>());
                boolean exists = children.stream().anyMatch(child -> refPaper.getId().equals(child.paperId()));
                if (!exists) {
                    String title = refPaper.getTitle() != null && !refPaper.getTitle().isBlank()
                            ? refPaper.getTitle() : reference.getTitle();
                    children.add(new PaperDirectoryReferenceItem(refPaper.getId(), title,
                            refPaper.getParseStatus()));
                }
            }
        }

        // 已设为项目核心论文角色的论文（含原关联文献切换而来的新核心）也作为一级核心论文展示；
        // 旧核心论文及其引用论文关联不因角色切换而删除。
        Set<Long> coreRolePaperIds = new HashSet<>();
        List<ProjectCorePaper> coreRoles = projectCorePaperMapper.selectList(
                new LambdaQueryWrapper<ProjectCorePaper>()
                        .eq(ProjectCorePaper::getProjectId, projectId)
                        .eq(ProjectCorePaper::getDeleted, 0L));
        if (coreRoles != null) {
            for (ProjectCorePaper role : coreRoles) {
                if (role.getPaperId() != null) {
                    coreRolePaperIds.add(role.getPaperId());
                }
            }
        }

        List<PaperDirectoryItem> result = new ArrayList<>();
        for (ProjectPaper link : links) {
            Paper paper = paperById.get(link.getPaperId());
            if (paper == null) {
                continue;
            }
            if (referenceDerivedPaperIds.contains(paper.getId())
                    && !coreRolePaperIds.contains(paper.getId())) {
                continue;
            }
            List<PaperDirectoryReferenceItem> children = referencesByCore.getOrDefault(paper.getId(), List.of());
            result.add(new PaperDirectoryItem(paper.getId(),
                    paper.getTitle() == null || paper.getTitle().isBlank() ? "未命名文献" : paper.getTitle(),
                    paper.getParseStatus(), children));
        }
        return result;
    }

    public ProjectPaperItem link(Long projectId, Long userId, String roleCode, LinkPaperRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        Paper paper = paperMapper.selectById(request.paperId());
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文献不存在或已删除");
        }
        assertPaperAccessible(paper, userId, roleCode);

        Long exists = projectPaperMapper.selectCount(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, paper.getId())
                .eq(ProjectPaper::getDeleted, 0L));
        if (exists != null && exists > 0) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该文献已在当前项目中");
        }

        ProjectPaper link = new ProjectPaper();
        link.setProjectId(projectId);
        link.setPaperId(paper.getId());
        link.setAddedBy(userId);
        link.setReadingStatus("UNREAD");
        link.setIsFavorite(0);
        link.setCreatedBy(userId);
        link.setUpdatedBy(userId);
        projectPaperMapper.insert(link);

        // 已解析文献关联到项目后自动发起知识抽取（未成功过的论文），单篇图谱改为用户按需触发
        if ("COMPLETED".equals(paper.getParseStatus())
                && !"SUCCEEDED".equals(paper.getKnowledgeStatus())) {
            knowledgeExtractionService.triggerAutoExtraction(projectId, paper.getId(), userId);
        }

        ProjectPaperRow row = toRow(link, paper);
        return toItem(row);
    }

    public ProjectPaperItem updateLink(Long projectId, Long paperId, Long userId, String roleCode,
                                       ProjectPaperUpdateRequest request) {
        accessGuard.require(projectId, userId, roleCode);
        ProjectPaper link = requireLink(projectId, paperId);
        String status = request.readingStatus();
        if (status != null && !READING_STATUS.contains(status)) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "不支持的阅读状态：" + status);
        }

        ProjectPaper patch = new ProjectPaper();
        patch.setId(link.getId());
        patch.setReadingStatus(status);
        patch.setTags(request.tags() == null ? null : JsonUtils.toJson(request.tags()));
        patch.setIsFavorite(request.isFavorite() == null ? null : (request.isFavorite() ? 1 : 0));
        patch.setLastReadPage(request.lastReadPage());
        patch.setUpdatedBy(userId);
        projectPaperMapper.updateById(patch);

        Paper paper = paperMapper.selectById(paperId);
        return toItem(toRow(requireLink(projectId, paperId), paper));
    }

    public void unlink(Long projectId, Long paperId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        ProjectPaper link = requireLink(projectId, paperId);
        ProjectPaper patch = new ProjectPaper();
        patch.setId(link.getId());
        patch.setDeleted(link.getId());
        patch.setUpdatedBy(userId);
        projectPaperMapper.updateById(patch);
    }

    public PageResult<GlobalPaperItem> listGlobal(Long userId, String roleCode, String keyword,
                                                  int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        String normalizedKeyword = (keyword == null || keyword.isBlank()) ? null : keyword.trim();
        Long scopeUserId = "ADMIN".equals(roleCode) ? null : userId;

        IPage<PaperListRow> page = projectPaperMapper.selectAccessiblePapers(
                new Page<>(safePageNum, safePageSize), scopeUserId, normalizedKeyword);
        List<GlobalPaperItem> records = page.getRecords().stream()
                .map(row -> new GlobalPaperItem(row.getId(), row.getTitle(), toList(row.getAuthors()),
                        row.getPublicationYear(), row.getJournal(), row.getParseStatus(), row.getPageCount(),
                        row.getProjectCount(), row.getMetadataSource(), row.getCreatedAt()))
                .toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    /**
     * 文献可访问性：创建者本人始终可访问；否则需有任一项目关联对当前用户可见。
     * 这条兜底保证「解除全部关联」后文献不会变成无法再关联的孤儿。
     */
    private void assertPaperAccessible(Paper paper, Long userId, String roleCode) {
        if (paper.getCreatedBy() != null && paper.getCreatedBy().equals(userId)) {
            return;
        }
        List<ProjectPaper> links = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getPaperId, paper.getId())
                .eq(ProjectPaper::getDeleted, 0L));
        for (ProjectPaper link : links) {
            try {
                accessGuard.require(link.getProjectId(), userId, roleCode);
                return;
            } catch (BusinessException ignored) {
                // 尝试下一个可见项目
            }
        }
        throw new BusinessException(ResultCode.FORBIDDEN, "无权访问该文献");
    }

    private ProjectPaper requireLink(Long projectId, Long paperId) {
        List<ProjectPaper> links = projectPaperMapper.selectList(new LambdaQueryWrapper<ProjectPaper>()
                .eq(ProjectPaper::getProjectId, projectId)
                .eq(ProjectPaper::getPaperId, paperId)
                .eq(ProjectPaper::getDeleted, 0L)
                .last("LIMIT 1"));
        if (links.isEmpty()) {
            throw new BusinessException(ResultCode.NOT_FOUND, "该文献未关联到当前项目");
        }
        return links.get(0);
    }

    private ProjectPaperRow toRow(ProjectPaper link, Paper paper) {
        ProjectPaperRow row = new ProjectPaperRow();
        row.setLinkId(link.getId());
        row.setPaperId(paper.getId());
        row.setFileId(paper.getFileId());
        row.setFolderId(link.getFolderId());
        row.setTitle(paper.getTitle());
        row.setAuthors(paper.getAuthors());
        row.setPublicationYear(paper.getPublicationYear());
        row.setJournal(paper.getJournal());
        row.setDoi(paper.getDoi());
        row.setParseStatus(paper.getParseStatus());
        row.setPageCount(paper.getPageCount());
        row.setReadingStatus(link.getReadingStatus());
        row.setTags(link.getTags());
        row.setIsFavorite(link.getIsFavorite());
        row.setLastReadPage(link.getLastReadPage());
        row.setAddedAt(link.getCreatedAt());
        return row;
    }

    private ProjectPaperItem toItem(ProjectPaperRow row) {
        return new ProjectPaperItem(row.getLinkId(), row.getPaperId(), row.getTitle(),
                toList(row.getAuthors()), row.getPublicationYear(), row.getJournal(), row.getDoi(),
                row.getParseStatus(), row.getPageCount(), row.getReadingStatus(), toList(row.getTags()),
                row.getIsFavorite() != null && row.getIsFavorite() == 1, row.getLastReadPage(), row.getAddedAt(),
                row.getFileId(), row.getFolderId());
    }

    private List<String> toList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        String[] values = JsonUtils.fromJson(json, String[].class);
        return values == null ? List.of() : Arrays.asList(values);
    }
}
