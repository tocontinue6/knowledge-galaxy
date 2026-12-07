package com.researchos.moderation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.KnowledgeSource;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.knowledge.mapper.KnowledgeSourceMapper;
import com.researchos.literature.Paper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.moderation.dto.ReportCreateRequest;
import com.researchos.moderation.dto.ReportHandleRequest;
import com.researchos.moderation.dto.ReportResponse;
import com.researchos.moderation.mapper.ModerationReportMapper;
import com.researchos.notification.NotificationService;
import com.researchos.research.ResearchAchievement;
import com.researchos.research.mapper.ResearchAchievementMapper;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 资源举报用例：用户举报、我的举报、管理员列表与处理。
 * 下架动作对知识条目与科研成果执行软删除；论文为全局资源，仅记录处理结论供人工跟进。
 */
@Service
public class ModerationReportService {

    private static final Set<String> RESOURCE_TYPES = Set.of("KNOWLEDGE", "ACHIEVEMENT", "PAPER");
    private static final String STATUS_PENDING = "PENDING";
    private static final String STATUS_RESOLVED = "RESOLVED";
    private static final String STATUS_DISMISSED = "DISMISSED";
    private static final int MAX_PAGE_SIZE = 100;

    private final ModerationReportMapper reportMapper;
    private final KnowledgeItemMapper knowledgeItemMapper;
    private final KnowledgeSourceMapper knowledgeSourceMapper;
    private final ResearchAchievementMapper achievementMapper;
    private final PaperMapper paperMapper;
    private final SysUserMapper userMapper;
    private final NotificationService notificationService;
    private final AuditService auditService;

    public ModerationReportService(ModerationReportMapper reportMapper,
                                   KnowledgeItemMapper knowledgeItemMapper,
                                   KnowledgeSourceMapper knowledgeSourceMapper,
                                   ResearchAchievementMapper achievementMapper,
                                   PaperMapper paperMapper, SysUserMapper userMapper,
                                   NotificationService notificationService,
                                   AuditService auditService) {
        this.reportMapper = reportMapper;
        this.knowledgeItemMapper = knowledgeItemMapper;
        this.knowledgeSourceMapper = knowledgeSourceMapper;
        this.achievementMapper = achievementMapper;
        this.paperMapper = paperMapper;
        this.userMapper = userMapper;
        this.notificationService = notificationService;
        this.auditService = auditService;
    }

    @Transactional(rollbackFor = Exception.class)
    public ReportResponse create(Long userId, ReportCreateRequest request) {
        String type = normalizeType(request.resourceType());
        ResourceInfo resource = resolveResource(type, request.resourceId());
        if (resource.createdBy() != null && resource.createdBy().equals(userId)) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "不能举报自己创建的资源");
        }
        Long duplicate = reportMapper.selectCount(new LambdaQueryWrapper<ModerationReport>()
                .eq(ModerationReport::getReporterId, userId)
                .eq(ModerationReport::getResourceType, type)
                .eq(ModerationReport::getResourceId, request.resourceId())
                .eq(ModerationReport::getStatus, STATUS_PENDING)
                .eq(ModerationReport::getDeleted, 0L));
        if (duplicate != null && duplicate > 0) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "你已举报该资源，请等待处理");
        }

        ModerationReport row = new ModerationReport();
        row.setReporterId(userId);
        row.setResourceType(type);
        row.setResourceId(request.resourceId());
        row.setResourceTitle(resource.title());
        row.setProjectId(resource.projectId());
        row.setReason(request.reason().trim());
        row.setDescription(trimToNull(request.description()));
        row.setStatus(STATUS_PENDING);
        reportMapper.insert(row);
        auditService.record(userId, "REPORT_CREATE", "REPORT", row.getId(),
                Map.of("resourceType", type, "resourceId", request.resourceId()));
        return toResponse(reportMapper.selectById(row.getId()));
    }

    public PageResult<ReportResponse> mine(Long userId, int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Page<ModerationReport> page = reportMapper.selectPage(new Page<>(safePageNum, safePageSize),
                new LambdaQueryWrapper<ModerationReport>()
                        .eq(ModerationReport::getReporterId, userId)
                        .eq(ModerationReport::getDeleted, 0L)
                        .orderByDesc(ModerationReport::getId));
        return new PageResult<>(toResponses(page.getRecords()), page.getTotal(), safePageNum,
                safePageSize);
    }

    public PageResult<ReportResponse> adminList(String status, int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        String normalized = trimToNull(status);
        if (normalized != null) {
            normalized = normalized.toUpperCase(Locale.ROOT);
            if (!Set.of(STATUS_PENDING, STATUS_RESOLVED, STATUS_DISMISSED).contains(normalized)) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的举报状态：" + status);
            }
        }
        Page<ModerationReport> page = reportMapper.selectPage(new Page<>(safePageNum, safePageSize),
                new LambdaQueryWrapper<ModerationReport>()
                        .eq(ModerationReport::getDeleted, 0L)
                        .eq(normalized != null, ModerationReport::getStatus, normalized)
                        .orderByDesc(ModerationReport::getId));
        return new PageResult<>(toResponses(page.getRecords()), page.getTotal(), safePageNum,
                safePageSize);
    }

    @Transactional(rollbackFor = Exception.class)
    public ReportResponse handle(Long adminId, Long reportId, ReportHandleRequest request) {
        ModerationReport report = reportMapper.selectById(reportId);
        if (report == null || (report.getDeleted() != null && report.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "举报不存在");
        }
        if (!STATUS_PENDING.equals(report.getStatus())) {
            throw new BusinessException(ResultCode.STATE_CONFLICT, "该举报已处理");
        }
        String action = request.action().trim().toUpperCase(Locale.ROOT);
        if (!"TAKE_DOWN".equals(action) && !"DISMISS".equals(action)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "处理动作只能为 TAKE_DOWN 或 DISMISS");
        }
        String note = request.note().trim();
        ModerationReport patch = new ModerationReport();
        patch.setId(reportId);
        patch.setHandlerId(adminId);
        patch.setHandledAt(LocalDateTime.now());
        patch.setHandleNote(note.length() > 500 ? note.substring(0, 500) : note);

        if ("DISMISS".equals(action)) {
            patch.setStatus(STATUS_DISMISSED);
        } else {
            patch.setStatus(STATUS_RESOLVED);
            if ("KNOWLEDGE".equals(report.getResourceType())) {
                softDeleteKnowledge(report.getResourceId());
            } else if ("ACHIEVEMENT".equals(report.getResourceType())) {
                softDeleteAchievement(report.getResourceId());
            } else {
                patch.setHandleNote(truncate(patch.getHandleNote()
                        + "（论文为全局资源，请在文献侧人工处理）", 500));
            }
        }
        reportMapper.updateById(patch);

        String resultLabel = "DISMISS".equals(action) ? "举报未成立" : "举报成立，资源已处理";
        notificationService.notify(report.getReporterId(), NotificationService.TYPE_SYSTEM,
                "举报处理结果", "你对资源「" + safe(report.getResourceTitle()) + "」的举报已处理："
                        + resultLabel + "。说明：" + note,
                "REPORT", reportId);
        auditService.record(adminId, "REPORT_HANDLE", "REPORT", reportId,
                Map.of("action", action, "note", note));
        return toResponse(reportMapper.selectById(reportId));
    }

    private void softDeleteKnowledge(Long knowledgeId) {
        KnowledgeItem patch = new KnowledgeItem();
        patch.setId(knowledgeId);
        patch.setDeleted(knowledgeId);
        knowledgeItemMapper.updateById(patch);
        knowledgeSourceMapper.update(null, new LambdaUpdateWrapper<KnowledgeSource>()
                .eq(KnowledgeSource::getKnowledgeId, knowledgeId)
                .eq(KnowledgeSource::getDeleted, 0L)
                .set(KnowledgeSource::getDeleted, knowledgeId));
    }

    private void softDeleteAchievement(Long achievementId) {
        ResearchAchievement patch = new ResearchAchievement();
        patch.setId(achievementId);
        patch.setDeleted(achievementId);
        achievementMapper.updateById(patch);
    }

    private ResourceInfo resolveResource(String type, Long resourceId) {
        if ("KNOWLEDGE".equals(type)) {
            KnowledgeItem item = knowledgeItemMapper.selectById(resourceId);
            if (item == null || isDeleted(item.getDeleted())) {
                throw new BusinessException(ResultCode.NOT_FOUND, "知识条目不存在或已删除");
            }
            return new ResourceInfo(item.getTitle(), item.getProjectId(), item.getCreatedBy());
        }
        if ("ACHIEVEMENT".equals(type)) {
            ResearchAchievement achievement = achievementMapper.selectById(resourceId);
            if (achievement == null || isDeleted(achievement.getDeleted())) {
                throw new BusinessException(ResultCode.NOT_FOUND, "科研成果不存在或已删除");
            }
            return new ResourceInfo(achievement.getTitle(), achievement.getProjectId(),
                    achievement.getCreatedBy());
        }
        Paper paper = paperMapper.selectById(resourceId);
        if (paper == null || isDeleted(paper.getDeleted())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文献不存在或已删除");
        }
        return new ResourceInfo(paper.getTitle(), null, paper.getCreatedBy());
    }

    private List<ReportResponse> toResponses(List<ModerationReport> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, String> names = new HashMap<>();
        List<Long> userIds = rows.stream()
                .flatMap(row -> java.util.stream.Stream.of(row.getReporterId(), row.getHandlerId()))
                .filter(Objects::nonNull).distinct().toList();
        if (!userIds.isEmpty()) {
            userMapper.selectList(new LambdaQueryWrapper<SysUser>().in(SysUser::getId, userIds))
                    .forEach(user -> names.put(user.getId(), user.getDisplayName()));
        }
        return rows.stream()
                .map(row -> new ReportResponse(row.getId(), row.getReporterId(),
                        names.getOrDefault(row.getReporterId(), "未知用户"), row.getResourceType(),
                        row.getResourceId(), row.getResourceTitle(), row.getProjectId(),
                        row.getReason(), row.getDescription(), row.getStatus(), row.getHandlerId(),
                        names.getOrDefault(row.getHandlerId(), null), row.getHandledAt(),
                        row.getHandleNote(), row.getCreatedAt()))
                .toList();
    }

    private ReportResponse toResponse(ModerationReport row) {
        return toResponses(List.of(row)).get(0);
    }

    private String normalizeType(String type) {
        String upper = type == null ? "" : type.trim().toUpperCase(Locale.ROOT);
        if (!RESOURCE_TYPES.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID,
                    "不支持的举报资源类型：" + type);
        }
        return upper;
    }

    private boolean isDeleted(Long deleted) {
        return deleted != null && deleted != 0L;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String truncate(String value, int max) {
        return value.length() > max ? value.substring(0, max) : value;
    }

    private String safe(String value) {
        return value == null ? "该资源" : value;
    }

    private record ResourceInfo(String title, Long projectId, Long createdBy) {
    }
}
