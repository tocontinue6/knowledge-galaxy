package com.researchos.literature;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.researchos.audit.AuditService;
import com.researchos.literature.dto.PaperDirectoryItem;
import com.researchos.literature.dto.ProjectCorePaperResponse;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.ProjectCorePaperMapper;
import com.researchos.project.ProjectAccessGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 项目研究任务核心论文角色管理：
 * - 核心论文角色单独保存在 biz_project_core_paper，不写入论文实体永久属性；
 * - 任意项目论文均可设为当前核心论文，切换只更新角色标记，不移动/复制/重解析论文；
 * - 旧核心论文及其引用列表、基础提取、研究关系、知识图谱与研究主线均原样保留。
 */
@Service
public class ProjectCorePaperService {

    private final ProjectCorePaperMapper corePaperMapper;
    private final PaperMapper paperMapper;
    private final PaperService paperService;
    private final ProjectPaperService projectPaperService;
    private final ProjectAccessGuard accessGuard;
    private final AuditService auditService;

    public ProjectCorePaperService(ProjectCorePaperMapper corePaperMapper,
                                   PaperMapper paperMapper,
                                   PaperService paperService,
                                   ProjectPaperService projectPaperService,
                                   ProjectAccessGuard accessGuard,
                                   AuditService auditService) {
        this.corePaperMapper = corePaperMapper;
        this.paperMapper = paperMapper;
        this.paperService = paperService;
        this.projectPaperService = projectPaperService;
        this.accessGuard = accessGuard;
        this.auditService = auditService;
    }

    /**
     * 读取当前研究任务核心论文。历史项目尚未保存角色时，以项目目录中首个核心论文初始化角色记录。
     */
    public ProjectCorePaperResponse current(Long projectId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        ProjectCorePaper current = findCurrentRow(projectId);
        if (current != null) {
            Paper paper = paperMapper.selectById(current.getPaperId());
            if (paper != null && !isDeleted(paper)) {
                return toResponse(projectId, paper);
            }
        }
        // 兼容历史项目：仅当尚无任何当前核心角色时，按既有目录规则选取首个核心论文并持久化角色
        List<PaperDirectoryItem> directory = projectPaperService.listPaperDirectory(projectId, userId, roleCode);
        if (directory.isEmpty()) {
            return new ProjectCorePaperResponse(projectId, null, null, null);
        }
        PaperDirectoryItem first = directory.get(0);
        Paper fallback = paperMapper.selectById(first.paperId());
        if (fallback == null || isDeleted(fallback)) {
            return new ProjectCorePaperResponse(projectId, null, null, null);
        }
        markCurrent(projectId, fallback.getId(), userId);
        return toResponse(projectId, fallback);
    }

    /**
     * 将项目内任意论文设为当前研究任务核心论文。
     * 复用该论文已有 PDF、解析结果、正式图谱与研究主线；保留其他核心论文的角色记录和全部关联分析。
     */
    @Transactional
    public ProjectCorePaperResponse setCurrent(Long projectId, Long paperId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        Paper paper = paperService.requireAccessibleInProject(projectId, paperId, userId, roleCode);
        ProjectCorePaper previous = findCurrentRow(projectId);
        List<Long> previousCoreIds = new ArrayList<>();
        if (previous != null) {
            previousCoreIds.add(previous.getPaperId());
        }
        markCurrent(projectId, paperId, userId);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("projectId", projectId);
        detail.put("paperId", paperId);
        detail.put("paperTitle", paper.getTitle());
        detail.put("previousCorePaperId", previousCoreIds.isEmpty() ? null : previousCoreIds.get(0));
        detail.put("reusedFile", paper.getFileId() != null);
        detail.put("parseStatus", paper.getParseStatus());
        auditService.record(userId, "PROJECT_CORE_PAPER_SET", "PAPER", paperId, detail);
        return toResponse(projectId, paper);
    }

    private ProjectCorePaper findCurrentRow(Long projectId) {
        return corePaperMapper.selectOne(new LambdaQueryWrapper<ProjectCorePaper>()
                .eq(ProjectCorePaper::getProjectId, projectId)
                .eq(ProjectCorePaper::getIsCurrent, 1)
                .eq(ProjectCorePaper::getDeleted, 0L)
                .orderByDesc(ProjectCorePaper::getUpdatedAt)
                .orderByDesc(ProjectCorePaper::getId)
                .last("LIMIT 1"));
    }

    private void markCurrent(Long projectId, Long paperId, Long userId) {
        LocalDateTime now = LocalDateTime.now();
        corePaperMapper.update(null, new UpdateWrapper<ProjectCorePaper>()
                .eq("project_id", projectId)
                .eq("deleted", 0L)
                .eq("is_current", 1)
                .set("is_current", 0)
                .set("updated_at", now)
                .set("updated_by", userId));
        ProjectCorePaper existing = corePaperMapper.selectOne(new LambdaQueryWrapper<ProjectCorePaper>()
                .eq(ProjectCorePaper::getProjectId, projectId)
                .eq(ProjectCorePaper::getPaperId, paperId)
                .eq(ProjectCorePaper::getDeleted, 0L)
                .last("LIMIT 1"));
        if (existing == null) {
            ProjectCorePaper role = new ProjectCorePaper();
            role.setProjectId(projectId);
            role.setPaperId(paperId);
            role.setIsCurrent(1);
            role.setSetBy(userId);
            role.setCreatedBy(userId);
            role.setUpdatedBy(userId);
            role.setDeleted(0L);
            corePaperMapper.insert(role);
        } else {
            corePaperMapper.update(null, new UpdateWrapper<ProjectCorePaper>()
                    .eq("id", existing.getId())
                    .set("is_current", 1)
                    .set("set_by", userId)
                    .set("updated_at", now)
                    .set("updated_by", userId));
        }
    }

    private ProjectCorePaperResponse toResponse(Long projectId, Paper paper) {
        return new ProjectCorePaperResponse(projectId, paper.getId(), paper.getTitle(), paper.getParseStatus());
    }

    private boolean isDeleted(Paper paper) {
        return paper != null && paper.getDeleted() != null && !Objects.equals(paper.getDeleted(), 0L);
    }
}
