package com.researchos.moderation;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.moderation.dto.ReportCreateRequest;
import com.researchos.moderation.dto.ReportResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户举报接口：提交举报与查看我的举报。
 */
@Tag(name = "资源举报")
@RestController
@RequestMapping("/api/v1/reports")
public class ModerationReportController {

    private final ModerationReportService reportService;

    public ModerationReportController(ModerationReportService reportService) {
        this.reportService = reportService;
    }

    @Operation(summary = "举报资源")
    @WebLog
    @PostMapping
    public Result<ReportResponse> create(@AuthenticationPrincipal AuthPrincipal principal,
                                         @Valid @RequestBody ReportCreateRequest request) {
        return Result.success(reportService.create(principal.userId(), request));
    }

    @Operation(summary = "我的举报")
    @WebLog
    @GetMapping("/mine")
    public Result<PageResult<ReportResponse>> mine(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @RequestParam(defaultValue = "1") int pageNum,
                                                   @RequestParam(defaultValue = "10") int pageSize) {
        return Result.success(reportService.mine(principal.userId(), pageNum, pageSize));
    }
}
