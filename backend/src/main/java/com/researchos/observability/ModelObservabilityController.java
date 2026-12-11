package com.researchos.observability;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import com.researchos.observability.dto.ModelCallOverviewResponse;
import com.researchos.observability.dto.ModelStatusItem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 模型可观测性接口：管理端看板与用户侧模型状态。
 */
@Tag(name = "模型可观测性")
@RestController
@RequestMapping("/api/v1")
public class ModelObservabilityController {

    private final ModelCallLogService logService;

    public ModelObservabilityController(ModelCallLogService logService) {
        this.logService = logService;
    }

    @Operation(summary = "模型调用看板（ADMIN）")
    @WebLog
    @GetMapping("/admin/model-calls/overview")
    public Result<ModelCallOverviewResponse> overview(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        requireAdmin(principal);
        LocalDate end = to == null ? LocalDate.now() : to;
        LocalDate start = from == null ? end.minusDays(6) : from;
        if (start.isAfter(end)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "开始日期不能晚于结束日期");
        }
        return Result.success(logService.overview(start, end));
    }

    @Operation(summary = "我的模型状态（最近 N 小时）")
    @WebLog
    @GetMapping("/ai/model-status")
    public Result<List<ModelStatusItem>> modelStatus(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(defaultValue = "24") int hours) {
        return Result.success(logService.userModelStatus(principal.userId(), hours));
    }

    private void requireAdmin(AuthPrincipal principal) {
        if (!"ADMIN".equals(principal.roleCode())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅管理员可查看模型调用看板");
        }
    }
}
