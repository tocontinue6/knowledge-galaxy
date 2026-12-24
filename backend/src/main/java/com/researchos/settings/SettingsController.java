package com.researchos.settings;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.settings.dto.ChangePasswordRequest;
import com.researchos.settings.dto.ExportSummaryResponse;
import com.researchos.settings.dto.ModelSettingsResponse;
import com.researchos.settings.dto.SetLoginEmailRequest;
import com.researchos.settings.dto.SettingsProfileResponse;
import com.researchos.settings.dto.StartupPreferenceResponse;
import com.researchos.settings.dto.TaskCleanupResponse;
import com.researchos.settings.dto.UpdateProfileRequest;
import com.researchos.settings.dto.UpdateStartupPreferenceRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 设置接口：账户资料、改密、模型配置只读、数据导出占位、任务清理。
 */
@Tag(name = "设置")
@RestController
@RequestMapping("/api/v1/settings")
public class SettingsController {

    private final SettingsService settingsService;

    public SettingsController(SettingsService settingsService) {
        this.settingsService = settingsService;
    }

    @Operation(summary = "账户资料")
    @WebLog
    @GetMapping("/profile")
    public Result<SettingsProfileResponse> profile(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(settingsService.profile(principal.userId()));
    }

    @Operation(summary = "修改显示名称")
    @WebLog
    @PutMapping("/profile")
    public Result<SettingsProfileResponse> updateProfile(
            @AuthenticationPrincipal AuthPrincipal principal,
            @Valid @RequestBody UpdateProfileRequest request) {
        return Result.success(settingsService.updateProfile(principal.userId(), request));
    }

    @Operation(summary = "修改密码")
    @WebLog
    @PutMapping("/password")
    public Result<Void> changePassword(@AuthenticationPrincipal AuthPrincipal principal,
                                       @Valid @RequestBody ChangePasswordRequest request) {
        settingsService.changePassword(principal.userId(), request);
        return Result.success();
    }

    @Operation(summary = "补设登录邮箱（仅无邮箱账号可设置一次）")
    @WebLog
    @PutMapping("/login-email")
    public Result<Void> setLoginEmail(@AuthenticationPrincipal AuthPrincipal principal,
                                      @Valid @RequestBody SetLoginEmailRequest request) {
        settingsService.setLoginEmail(principal.userId(), request);
        return Result.success();
    }

    @Operation(summary = "查询启动偏好")
    @WebLog
    @GetMapping("/startup")
    public Result<StartupPreferenceResponse> startupPreference(
            @AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(settingsService.startupPreference(principal.userId()));
    }

    @Operation(summary = "更新启动偏好")
    @WebLog
    @PutMapping("/startup")
    public Result<StartupPreferenceResponse> updateStartupPreference(
            @AuthenticationPrincipal AuthPrincipal principal,
            @Valid @RequestBody UpdateStartupPreferenceRequest request) {
        return Result.success(settingsService.updateStartupPreference(principal.userId(), request));
    }

    @Operation(summary = "模型配置（只读，不返回密钥）")
    @WebLog
    @GetMapping("/model")
    public Result<ModelSettingsResponse> model() {
        return Result.success(settingsService.model());
    }

    @Operation(summary = "数据导出占位")
    @WebLog
    @GetMapping("/export")
    public Result<ExportSummaryResponse> export(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(settingsService.exportSummary(principal.userId()));
    }

    @Operation(summary = "清理终态任务（软删除）")
    @WebLog
    @PostMapping("/tasks/cleanup")
    public Result<TaskCleanupResponse> cleanupTasks(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(defaultValue = "30") Integer retentionDays) {
        return Result.success(settingsService.cleanupTasks(principal.userId(), retentionDays));
    }
}
