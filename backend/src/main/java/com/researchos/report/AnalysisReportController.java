package com.researchos.report;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.export.dto.ExportFile;
import com.researchos.literature.analysis.LiteratureAnalysisService;
import com.researchos.report.dto.ReportGenerateRequest;
import com.researchos.report.dto.ReportResponse;
import com.researchos.report.dto.ReportUpdateRequest;
import com.researchos.report.dto.ReportVersionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 科研分析报告接口：历史列表、详情、编辑批注、版本与恢复、导出。
 */
@Tag(name = "分析报告")
@RestController
@RequestMapping("/api/v1/reports")
public class AnalysisReportController {

    private final AnalysisReportService reportService;
    private final LiteratureAnalysisService analysisService;

    public AnalysisReportController(AnalysisReportService reportService,
                                    LiteratureAnalysisService analysisService) {
        this.reportService = reportService;
        this.analysisService = analysisService;
    }

    @Operation(summary = "生成分析报告（单篇文献分析 / 多文献比较）")
    @WebLog
    @PostMapping("/generate")
    public Result<ReportResponse> generate(@AuthenticationPrincipal AuthPrincipal principal,
                                           @Valid @RequestBody ReportGenerateRequest request) {
        return Result.success(analysisService.generateReport(request.projectId(),
                request.reportType(), request.paperIds(), principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "我的分析报告列表")
    @WebLog
    @GetMapping
    public Result<PageResult<ReportResponse>> list(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @RequestParam(required = false) String type,
                                                   @RequestParam(required = false) Long projectId,
                                                   @RequestParam(required = false) String keyword,
                                                   @RequestParam(defaultValue = "1") int pageNum,
                                                   @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(reportService.list(principal.userId(), type, projectId, keyword,
                pageNum, pageSize));
    }

    @Operation(summary = "分析报告详情")
    @WebLog
    @GetMapping("/{id}")
    public Result<ReportResponse> get(@AuthenticationPrincipal AuthPrincipal principal,
                                      @PathVariable Long id) {
        return Result.success(reportService.get(id, principal.userId()));
    }

    @Operation(summary = "编辑报告正文/标题/批注（正文变更产生新版本）")
    @WebLog
    @PutMapping("/{id}")
    public Result<ReportResponse> update(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long id,
                                         @RequestBody ReportUpdateRequest request) {
        return Result.success(reportService.update(id, principal.userId(), request));
    }

    @Operation(summary = "历史版本列表")
    @WebLog
    @GetMapping("/{id}/versions")
    public Result<List<ReportVersionResponse>> versions(@AuthenticationPrincipal AuthPrincipal principal,
                                                        @PathVariable Long id) {
        return Result.success(reportService.versions(id, principal.userId()));
    }

    @Operation(summary = "恢复到指定历史版本")
    @WebLog
    @PostMapping("/{id}/versions/{versionId}/restore")
    public Result<ReportResponse> restore(@AuthenticationPrincipal AuthPrincipal principal,
                                          @PathVariable Long id, @PathVariable Long versionId) {
        return Result.success(reportService.restore(id, versionId, principal.userId()));
    }

    @Operation(summary = "删除分析报告")
    @WebLog
    @DeleteMapping("/{id}")
    public Result<Void> delete(@AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long id) {
        reportService.delete(id, principal.userId());
        return Result.success(null);
    }

    @Operation(summary = "导出报告（markdown / docx / pdf）")
    @WebLog
    @GetMapping("/{id}/export")
    public ResponseEntity<byte[]> export(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long id,
                                         @RequestParam(defaultValue = "markdown") String format) {
        ExportFile file = reportService.export(id, principal.userId(), format);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .contentType(MediaType.parseMediaType(file.contentType()))
                .body(file.content());
    }
}
