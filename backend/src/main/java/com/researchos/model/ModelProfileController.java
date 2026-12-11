package com.researchos.model;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.model.dto.ModelProfileDemoRequest;
import com.researchos.model.dto.ModelProfileDemoResponse;
import com.researchos.model.dto.ModelProfileDraftTestRequest;
import com.researchos.model.dto.ModelProfileDraftTestResponse;
import com.researchos.model.dto.ModelProfileExportItem;
import com.researchos.model.dto.ModelProfileImportRequest;
import com.researchos.model.dto.ModelProfileImportResponse;
import com.researchos.model.dto.ModelProfileModelsRequest;
import com.researchos.model.dto.ModelProfileModelsResponse;
import com.researchos.model.dto.ModelProfileRequest;
import com.researchos.model.dto.ModelProfileResponse;
import com.researchos.model.dto.ModelProfileStatusRequest;
import com.researchos.model.dto.ModelProfileTestResponse;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 模型档案接口：平台档案只读 + 用户 BYOK 档案维护与连通性测试。
 * 响应永不包含密钥明文或密文，只返回末四位掩码。
 */
@Tag(name = "AI 模型档案")
@RestController
@RequestMapping("/api/v1/ai/model-profiles")
public class ModelProfileController {

    private final ModelProfileService service;
    private final ModelProfileProbeService probeService;

    public ModelProfileController(ModelProfileService service,
                                  ModelProfileProbeService probeService) {
        this.service = service;
        this.probeService = probeService;
    }

    @Operation(summary = "模型档案列表（平台 + 本人）")
    @WebLog
    @GetMapping
    public Result<List<ModelProfileResponse>> list(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(service.list(principal.userId()));
    }

    @Operation(summary = "导出本人模型档案（不含密钥）")
    @WebLog
    @GetMapping("/export")
    public Result<List<ModelProfileExportItem>> export(
            @AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(service.export(principal.userId()));
    }

    @Operation(summary = "批量导入模型档案（逐行校验）")
    @WebLog
    @PostMapping("/import")
    public Result<ModelProfileImportResponse> importProfiles(
            @AuthenticationPrincipal AuthPrincipal principal,
            @Valid @RequestBody ModelProfileImportRequest request) {
        return Result.success(service.importProfiles(principal.userId(), request.items()));
    }

    @Operation(summary = "启用/停用模型档案")
    @WebLog
    @PostMapping("/{id}/status")
    public Result<ModelProfileResponse> updateStatus(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody ModelProfileStatusRequest request) {
        return Result.success(service.updateStatus(principal.userId(), id, request.status()));
    }

    @Operation(summary = "复制模型档案")
    @WebLog
    @PostMapping("/{id}/duplicate")
    public Result<ModelProfileResponse> duplicate(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id) {
        return Result.success(service.duplicate(principal.userId(), id));
    }

    @Operation(summary = "保存前连通性测试（草稿）")
    @WebLog
    @PostMapping("/draft-test")
    public Result<ModelProfileDraftTestResponse> draftTest(
            @AuthenticationPrincipal AuthPrincipal principal,
            @Valid @RequestBody ModelProfileDraftTestRequest request) {
        return Result.success(probeService.draftTest(principal.userId(), request));
    }

    @Operation(summary = "拉取供应商模型列表（失败可继续手填）")
    @WebLog
    @PostMapping("/available-models")
    public Result<ModelProfileModelsResponse> availableModels(
            @AuthenticationPrincipal AuthPrincipal principal,
            @Valid @RequestBody ModelProfileModelsRequest request) {
        return Result.success(probeService.availableModels(principal.userId(), request));
    }

    @Operation(summary = "新建自有模型档案")
    @WebLog
    @PostMapping
    public Result<ModelProfileResponse> create(@AuthenticationPrincipal AuthPrincipal principal,
                                               @Valid @RequestBody ModelProfileRequest request) {
        return Result.success(service.create(principal.userId(), request));
    }

    @Operation(summary = "更新模型档案（apiKey 留空表示不修改）")
    @WebLog
    @PutMapping("/{id}")
    public Result<ModelProfileResponse> update(@AuthenticationPrincipal AuthPrincipal principal,
                                               @PathVariable Long id,
                                               @Valid @RequestBody ModelProfileRequest request) {
        return Result.success(service.update(principal.userId(), id, request));
    }

    @Operation(summary = "删除自有模型档案（软删除）")
    @WebLog
    @DeleteMapping("/{id}")
    public Result<Void> delete(@AuthenticationPrincipal AuthPrincipal principal,
                               @PathVariable Long id) {
        service.delete(principal.userId(), id);
        return Result.success();
    }

    @Operation(summary = "连通性测试")
    @WebLog
    @PostMapping("/{id}/test")
    public Result<ModelProfileTestResponse> test(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable Long id) {
        return Result.success(service.test(principal.userId(), id));
    }

    @Operation(summary = "设为账号默认模型，新会话自动使用")
    @WebLog
    @PostMapping("/{id}/default")
    public Result<ModelProfileResponse> setDefault(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @PathVariable Long id) {
        return Result.success(service.setDefault(principal.userId(), id));
    }

    @Operation(summary = "取消默认模型，回到平台默认")
    @WebLog
    @PostMapping("/default/clear")
    public Result<Void> clearDefault(@AuthenticationPrincipal AuthPrincipal principal) {
        service.clearUserDefault(principal.userId());
        return Result.success();
    }

    @Operation(summary = "按档案重建本人项目的检索向量")
    @WebLog
    @PostMapping("/{id}/rebuild-vectors")
    public Result<Map<String, Object>> rebuildVectors(@AuthenticationPrincipal AuthPrincipal principal,
                                                      @PathVariable Long id) {
        int projects = service.rebuildVectors(principal.userId(), id);
        return Result.success(Map.of("projects", projects));
    }

    @Operation(summary = "调用演示：用自有档案真实发起一次对话调用")
    @WebLog
    @PostMapping("/{id}/demo")
    public Result<ModelProfileDemoResponse> demo(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable Long id,
                                                 @Valid @RequestBody(required = false)
                                                 ModelProfileDemoRequest request) {
        String prompt = request == null ? null : request.prompt();
        return Result.success(service.demo(principal.userId(), id, prompt));
    }
}
