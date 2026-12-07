package com.researchos.quota;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import com.researchos.quota.dto.AdminQuotaItem;
import com.researchos.quota.dto.AdminQuotaUpdateRequest;
import com.researchos.quota.dto.PlanResponse;
import com.researchos.quota.dto.PlanUpsertRequest;
import com.researchos.quota.dto.QuotaUsageItem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
 * 管理端 AI 套餐与额度接口。仅 ADMIN 可访问，所有写操作写审计。
 */
@Tag(name = "AI 额度管理")
@RestController
@RequestMapping("/api/v1/admin")
public class AdminQuotaController {

    private final QuotaService quotaService;

    public AdminQuotaController(QuotaService quotaService) {
        this.quotaService = quotaService;
    }

    @Operation(summary = "用户额度总览（ADMIN）")
    @WebLog
    @GetMapping("/quotas")
    public Result<PageResult<AdminQuotaItem>> list(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @RequestParam(required = false) String keyword,
                                                   @RequestParam(defaultValue = "1") int pageNum,
                                                   @RequestParam(defaultValue = "20") int pageSize) {
        requireAdmin(principal);
        return Result.success(quotaService.adminList(keyword, pageNum, pageSize));
    }

    @Operation(summary = "调整用户当月额度与套餐（ADMIN）")
    @WebLog
    @PutMapping("/quotas/{userId}")
    public Result<AdminQuotaItem> adjust(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long userId,
                                         @Valid @RequestBody AdminQuotaUpdateRequest request) {
        requireAdmin(principal);
        return Result.success(quotaService.adjust(principal.userId(), userId, request));
    }

    @Operation(summary = "用户用量流水（ADMIN）")
    @WebLog
    @GetMapping("/quotas/{userId}/usage")
    public Result<PageResult<QuotaUsageItem>> usage(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @PathVariable Long userId,
                                                    @RequestParam(defaultValue = "1") int pageNum,
                                                    @RequestParam(defaultValue = "20") int pageSize) {
        requireAdmin(principal);
        return Result.success(quotaService.adminUsage(userId, pageNum, pageSize));
    }

    @Operation(summary = "套餐列表（ADMIN，含已停用）")
    @WebLog
    @GetMapping("/plans")
    public Result<List<PlanResponse>> plans(@AuthenticationPrincipal AuthPrincipal principal) {
        requireAdmin(principal);
        return Result.success(quotaService.adminPlans());
    }

    @Operation(summary = "新建套餐（ADMIN）")
    @WebLog
    @PostMapping("/plans")
    public Result<PlanResponse> createPlan(@AuthenticationPrincipal AuthPrincipal principal,
                                           @Valid @RequestBody PlanUpsertRequest request) {
        requireAdmin(principal);
        return Result.success(quotaService.createPlan(principal.userId(), request));
    }

    @Operation(summary = "编辑套餐（ADMIN）")
    @WebLog
    @PutMapping("/plans/{id}")
    public Result<PlanResponse> updatePlan(@AuthenticationPrincipal AuthPrincipal principal,
                                           @PathVariable Long id,
                                           @Valid @RequestBody PlanUpsertRequest request) {
        requireAdmin(principal);
        return Result.success(quotaService.updatePlan(principal.userId(), id, request));
    }

    @Operation(summary = "删除套餐（ADMIN，软删除）")
    @WebLog
    @DeleteMapping("/plans/{id}")
    public Result<Void> deletePlan(@AuthenticationPrincipal AuthPrincipal principal,
                                   @PathVariable Long id) {
        requireAdmin(principal);
        quotaService.deletePlan(principal.userId(), id);
        return Result.success();
    }

    private void requireAdmin(AuthPrincipal principal) {
        if (!"ADMIN".equals(principal.roleCode())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅管理员可管理 AI 套餐与额度");
        }
    }
}
