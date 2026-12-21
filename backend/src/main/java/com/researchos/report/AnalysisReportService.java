package com.researchos.report;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.export.dto.ExportFile;
import com.researchos.report.dto.ReportResponse;
import com.researchos.report.dto.ReportUpdateRequest;
import com.researchos.report.dto.ReportVersionResponse;
import com.researchos.report.mapper.AnalysisReportMapper;
import com.researchos.report.mapper.AnalysisReportVersionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 科研分析报告用例：AI 分析完成后自动归档，用户可编辑、批注、查看/恢复历史版本并导出。
 * 报告只对归属用户可见；正文修改才产生新版本，仅改标题/批注不打断版本序列。
 */
@Service
public class AnalysisReportService {

    private static final Set<String> REPORT_TYPES = Set.of("PAPER_ANALYSIS", "PAPER_COMPARE");
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_TITLE_LENGTH = 255;
    private static final int MAX_CHANGE_NOTE_LENGTH = 500;

    private final AnalysisReportMapper reportMapper;
    private final AnalysisReportVersionMapper versionMapper;
    private final AuditService auditService;
    private final ReportExportService exportService;

    public AnalysisReportService(AnalysisReportMapper reportMapper,
                                 AnalysisReportVersionMapper versionMapper,
                                 AuditService auditService, ReportExportService exportService) {
        this.reportMapper = reportMapper;
        this.versionMapper = versionMapper;
        this.auditService = auditService;
        this.exportService = exportService;
    }

    /**
     * AI 分析完成后的自动归档：写入报告并同步生成 v1 版本快照。
     */
    @Transactional(rollbackFor = Exception.class)
    public AnalysisReport saveAuto(Long userId, Long projectId, String reportType, String title,
                                   List<Long> sourceIds, Object content, String modelName) {
        AnalysisReport report = new AnalysisReport();
        report.setUserId(userId);
        report.setProjectId(projectId);
        report.setReportType(normalizeType(reportType));
        report.setTitle(clip(title == null || title.isBlank() ? "AI 分析报告" : title.trim()));
        report.setSourceIds(sourceIds == null || sourceIds.isEmpty() ? null : JsonUtils.toJson(sourceIds));
        report.setContent(JsonUtils.toJson(content));
        report.setStatus("ACTIVE");
        report.setModelName(clip(modelName));
        report.setVersion(1);
        report.setCreatedBy(userId);
        report.setUpdatedBy(userId);
        reportMapper.insert(report);
        insertVersion(report.getId(), 1, report.getTitle(), report.getContent(), "AI 生成", userId);
        return report;
    }

    public PageResult<ReportResponse> list(Long userId, String type, Long projectId, String keyword,
                                           int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        String normalized = type == null || type.isBlank() ? null : normalizeType(type);
        String normalizedKeyword = keyword == null || keyword.isBlank() ? null : clip(keyword.trim());
        LambdaQueryWrapper<AnalysisReport> wrapper = new LambdaQueryWrapper<AnalysisReport>()
                .eq(AnalysisReport::getUserId, userId)
                .eq(AnalysisReport::getDeleted, 0L)
                .eq(normalized != null, AnalysisReport::getReportType, normalized)
                .eq(projectId != null, AnalysisReport::getProjectId, projectId)
                .like(normalizedKeyword != null, AnalysisReport::getTitle, normalizedKeyword)
                .orderByDesc(AnalysisReport::getId);
        Page<AnalysisReport> page = reportMapper.selectPage(new Page<>(safePageNum, safePageSize), wrapper);
        List<ReportResponse> records = page.getRecords().stream().map(this::toResponse).toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    public ReportResponse get(Long reportId, Long userId) {
        return toResponse(requireOwn(reportId, userId));
    }

    @Transactional(rollbackFor = Exception.class)
    public ReportResponse update(Long reportId, Long userId, ReportUpdateRequest request) {
        AnalysisReport report = requireOwn(reportId, userId);
        if (request == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请提供需要更新的内容");
        }
        AnalysisReport patch = new AnalysisReport();
        patch.setId(reportId);
        patch.setUpdatedBy(userId);
        String title = trimToNull(request.title());
        if (title != null) {
            patch.setTitle(clip(title));
        }
        if (request.remark() != null) {
            patch.setRemark(request.remark().isBlank() ? null : request.remark().trim());
        }
        boolean contentChanged = request.content() != null;
        String finalTitle = title == null ? report.getTitle() : clip(title);
        if (contentChanged) {
            int nextVersion = (report.getVersion() == null ? 1 : report.getVersion()) + 1;
            String contentJson = JsonUtils.toJson(request.content());
            patch.setContent(contentJson);
            patch.setVersion(nextVersion);
            reportMapper.updateById(patch);
            insertVersion(reportId, nextVersion, finalTitle, contentJson,
                    clipChangeNote(request.changeNote()), userId);
        } else {
            reportMapper.updateById(patch);
        }
        auditService.record(userId, "REPORT_UPDATE", "ANALYSIS_REPORT", reportId,
                Map.of("contentChanged", contentChanged));
        return toResponse(reportMapper.selectById(reportId));
    }

    public List<ReportVersionResponse> versions(Long reportId, Long userId) {
        requireOwn(reportId, userId);
        return versionMapper.selectList(new LambdaQueryWrapper<AnalysisReportVersion>()
                        .eq(AnalysisReportVersion::getReportId, reportId)
                        .orderByDesc(AnalysisReportVersion::getVersion))
                .stream()
                .map(row -> new ReportVersionResponse(row.getId(), row.getVersion(), row.getTitle(),
                        JsonUtils.fromJson(row.getContent(), Object.class), row.getChangeNote(),
                        row.getCreatedAt()))
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public ReportResponse restore(Long reportId, Long versionId, Long userId) {
        AnalysisReport report = requireOwn(reportId, userId);
        AnalysisReportVersion version = versionMapper.selectById(versionId);
        if (version == null || !reportId.equals(version.getReportId())) {
            throw new BusinessException(ResultCode.NOT_FOUND, "历史版本不存在");
        }
        int nextVersion = (report.getVersion() == null ? 1 : report.getVersion()) + 1;
        AnalysisReport patch = new AnalysisReport();
        patch.setId(reportId);
        patch.setTitle(version.getTitle());
        patch.setContent(version.getContent());
        patch.setVersion(nextVersion);
        patch.setUpdatedBy(userId);
        reportMapper.updateById(patch);
        insertVersion(reportId, nextVersion, version.getTitle(), version.getContent(),
                "恢复至版本 v" + version.getVersion(), userId);
        auditService.record(userId, "REPORT_RESTORE", "ANALYSIS_REPORT", reportId,
                Map.of("fromVersion", version.getVersion()));
        return toResponse(reportMapper.selectById(reportId));
    }

    public void delete(Long reportId, Long userId) {
        requireOwn(reportId, userId);
        AnalysisReport patch = new AnalysisReport();
        patch.setId(reportId);
        patch.setDeleted(reportId);
        patch.setUpdatedBy(userId);
        reportMapper.updateById(patch);
        auditService.record(userId, "REPORT_DELETE", "ANALYSIS_REPORT", reportId, Map.of());
    }

    public ExportFile export(Long reportId, Long userId, String format) {
        return exportService.export(requireOwn(reportId, userId), format);
    }

    private void insertVersion(Long reportId, int version, String title, String content,
                               String changeNote, Long userId) {
        AnalysisReportVersion row = new AnalysisReportVersion();
        row.setReportId(reportId);
        row.setVersion(version);
        row.setTitle(title);
        row.setContent(content);
        row.setChangeNote(changeNote);
        row.setCreatedBy(userId);
        versionMapper.insert(row);
    }

    private AnalysisReport requireOwn(Long reportId, Long userId) {
        AnalysisReport report = reportMapper.selectById(reportId);
        if (report == null || (report.getDeleted() != null && report.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "分析报告不存在或已删除");
        }
        if (!report.getUserId().equals(userId)) {
            throw new BusinessException(ResultCode.FORBIDDEN, "无权访问该分析报告");
        }
        return report;
    }

    private ReportResponse toResponse(AnalysisReport report) {
        return new ReportResponse(report.getId(), report.getProjectId(), report.getReportType(),
                report.getTitle(), ReportContentRenderer.parseSourceIds(report.getSourceIds()),
                JsonUtils.fromJson(report.getContent(), Object.class), report.getRemark(),
                report.getStatus(), report.getModelName(), report.getVersion(),
                report.getCreatedAt(), report.getUpdatedAt());
    }

    private String normalizeType(String type) {
        String upper = type == null ? "" : type.trim().toUpperCase();
        if (!REPORT_TYPES.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的报告类型：" + type);
        }
        return upper;
    }

    private String clip(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() > MAX_TITLE_LENGTH ? trimmed.substring(0, MAX_TITLE_LENGTH) : trimmed;
    }

    private String clipChangeNote(String note) {
        String trimmed = trimToNull(note);
        if (trimmed == null) {
            return "手动编辑";
        }
        return trimmed.length() > MAX_CHANGE_NOTE_LENGTH
                ? trimmed.substring(0, MAX_CHANGE_NOTE_LENGTH) : trimmed;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
