package com.researchos.quota;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.quota.dto.PlanResponse;
import com.researchos.quota.dto.QuotaSummaryResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用户侧 AI 额度接口：查看当月额度与可购买套餐。套餐开通走支付订单，不再直接切换。
 */
@Tag(name = "AI 额度")
@RestController
@RequestMapping("/api/v1/quota")
public class QuotaController {

    private final QuotaService quotaService;

    public QuotaController(QuotaService quotaService) {
        this.quotaService = quotaService;
    }

    @Operation(summary = "我的 AI 额度（当月无额度时按基础版自动开通）")
    @WebLog
    @GetMapping("/my")
    public Result<QuotaSummaryResponse> myQuota(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(quotaService.myQuota(principal.userId()));
    }

    @Operation(summary = "可订阅的 AI 套餐")
    @WebLog
    @GetMapping("/plans")
    public Result<List<PlanResponse>> plans() {
        return Result.success(quotaService.activePlans());
    }
}
