package com.researchos.model;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.model.dto.AiPreferenceResponse;
import com.researchos.model.dto.DemoModeRequest;
import com.researchos.model.dto.FallbackEnabledRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户 AI 偏好接口：演示模式（离线）/ 真实调用切换。
 * 开关只影响当前用户，不改变平台级 MODEL_PROVIDER。
 */
@Tag(name = "AI 偏好")
@RestController
@RequestMapping("/api/v1/ai/preferences")
public class AiPreferenceController {

    private final AiPreferenceService service;

    public AiPreferenceController(AiPreferenceService service) {
        this.service = service;
    }

    @Operation(summary = "查询演示模式与平台默认值")
    @WebLog
    @GetMapping
    public Result<AiPreferenceResponse> get(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(service.get(principal.userId()));
    }

    @Operation(summary = "切换演示模式（离线 / 真实调用）")
    @WebLog
    @PutMapping("/demo-mode")
    public Result<AiPreferenceResponse> setDemoMode(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @Valid @RequestBody DemoModeRequest request) {
        return Result.success(service.setDemoMode(principal.userId(), request.enabled()));
    }

    @Operation(summary = "切换主模型失败自动回退平台")
    @WebLog
    @PutMapping("/fallback")
    public Result<AiPreferenceResponse> setFallback(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @Valid @RequestBody FallbackEnabledRequest request) {
        return Result.success(service.setFallbackEnabled(principal.userId(), request.enabled()));
    }
}
