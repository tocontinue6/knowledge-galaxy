package com.researchos.moderation;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import com.researchos.moderation.dto.ReportHandleRequest;
import com.researchos.moderation.dto.ReportResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端举报处理接口。仅 ADMIN 可访问。
 */
@Tag(name = "举报管理")
@RestController
@RequestMapping("/api/v1/admin/reports")
public class AdminReportController {

    private final ModerationReportService reportService;

    public AdminReportController(ModerationReportService reportService) {
        this.reportService = reportService;
    }

    @Operation(summary = "举报列表（ADMIN）")
    @WebLog
    @GetMapping
    public Result<PageResult<ReportResponse>> list(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @RequestParam(required = false) String status,
                                                   @RequestParam(defaultValue = "1") int pageNum,
                                                   @RequestParam(defaultValue = "10") int pageSize) {
        requireAdmin(principal);
        return Result.success(reportService.adminList(status, pageNum, pageSize));
    }

    @Operation(summary = "处理举报（ADMIN）")
    @WebLog
    @PostMapping("/{id}/handle")
    public Result<ReportResponse> handle(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long id,
                                         @Valid @RequestBody ReportHandleRequest request) {
        requireAdmin(principal);
        return Result.success(reportService.handle(principal.userId(), id, request));
    }

    private void requireAdmin(AuthPrincipal principal) {
        if (!"ADMIN".equals(principal.roleCode())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅管理员可处理举报");
        }
    }
}
