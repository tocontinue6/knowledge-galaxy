package com.researchos.audit;

import com.researchos.audit.dto.OperationLogResponse;
import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 管理端审计日志查询。仅 ADMIN 可访问，支持按用户、资源与时间范围过滤。
 */
@Tag(name = "审计日志")
@RestController
@RequestMapping("/api/v1/admin")
public class AuditController {

    private final AuditService auditService;

    public AuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    @Operation(summary = "审计日志查询（ADMIN）")
    @WebLog
    @GetMapping("/audit-logs")
    public Result<PageResult<OperationLogResponse>> list(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String targetType,
            @RequestParam(required = false) Long targetId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize,
            @RequestParam(defaultValue = "false") boolean archived) {
        if (!"ADMIN".equals(principal.roleCode())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅管理员可查看审计日志");
        }
        return Result.success(auditService.list(userId, action, targetType, targetId, from, to,
                pageNum, pageSize, archived));
    }
}
