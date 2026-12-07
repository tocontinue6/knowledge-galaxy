package com.researchos.research;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.research.dto.AchievementRequest;
import com.researchos.research.dto.AchievementResponse;
import com.researchos.research.dto.DatasetRequest;
import com.researchos.research.dto.DatasetResponse;
import com.researchos.research.dto.ExperimentRequest;
import com.researchos.research.dto.ExperimentResponse;
import com.researchos.research.dto.IdeaRequest;
import com.researchos.research.dto.IdeaResponse;
import com.researchos.research.dto.ModelRequest;
import com.researchos.research.dto.ModelResponse;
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

/**
 * 科研过程管理接口：科研想法、数据集、模型算法、实验记录、科研成果。
 * 项目级接口统一先经 ProjectAccessGuard 校验归属，单条接口从记录反查项目再校验。
 */
@Tag(name = "科研过程管理")
@RestController
@RequestMapping("/api/v1")
public class ResearchAssetController {

    private final ResearchAssetService assetService;

    public ResearchAssetController(ResearchAssetService assetService) {
        this.assetService = assetService;
    }

    // -----------------------------------------------------------------------
    // 科研想法
    // -----------------------------------------------------------------------

    @Operation(summary = "项目科研想法列表")
    @WebLog
    @GetMapping("/projects/{projectId}/ideas")
    public Result<PageResult<IdeaResponse>> listIdeas(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(assetService.listIdeas(projectId, principal.userId(),
                principal.roleCode(), keyword, pageNum, pageSize));
    }

    @Operation(summary = "新建科研想法")
    @WebLog
    @PostMapping("/projects/{projectId}/ideas")
    public Result<IdeaResponse> createIdea(@AuthenticationPrincipal AuthPrincipal principal,
                                           @PathVariable Long projectId,
                                           @Valid @RequestBody IdeaRequest request) {
        return Result.success(assetService.createIdea(projectId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "科研想法详情")
    @WebLog
    @GetMapping("/ideas/{id}")
    public Result<IdeaResponse> getIdea(@AuthenticationPrincipal AuthPrincipal principal,
                                        @PathVariable Long id) {
        return Result.success(assetService.getIdea(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "编辑科研想法")
    @WebLog
    @PutMapping("/ideas/{id}")
    public Result<IdeaResponse> updateIdea(@AuthenticationPrincipal AuthPrincipal principal,
                                           @PathVariable Long id,
                                           @Valid @RequestBody IdeaRequest request) {
        return Result.success(assetService.updateIdea(id, principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "删除科研想法")
    @WebLog
    @DeleteMapping("/ideas/{id}")
    public Result<Void> deleteIdea(@AuthenticationPrincipal AuthPrincipal principal,
                                   @PathVariable Long id) {
        assetService.deleteIdea(id, principal.userId(), principal.roleCode());
        return Result.success();
    }

    // -----------------------------------------------------------------------
    // 数据集
    // -----------------------------------------------------------------------

    @Operation(summary = "项目数据集列表")
    @WebLog
    @GetMapping("/projects/{projectId}/datasets")
    public Result<PageResult<DatasetResponse>> listDatasets(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(assetService.listDatasets(projectId, principal.userId(),
                principal.roleCode(), keyword, pageNum, pageSize));
    }

    @Operation(summary = "新建数据集")
    @WebLog
    @PostMapping("/projects/{projectId}/datasets")
    public Result<DatasetResponse> createDataset(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable Long projectId,
                                                 @Valid @RequestBody DatasetRequest request) {
        return Result.success(assetService.createDataset(projectId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "数据集详情")
    @WebLog
    @GetMapping("/datasets/{id}")
    public Result<DatasetResponse> getDataset(@AuthenticationPrincipal AuthPrincipal principal,
                                              @PathVariable Long id) {
        return Result.success(assetService.getDataset(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "编辑数据集")
    @WebLog
    @PutMapping("/datasets/{id}")
    public Result<DatasetResponse> updateDataset(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable Long id,
                                                 @Valid @RequestBody DatasetRequest request) {
        return Result.success(assetService.updateDataset(id, principal.userId(), principal.roleCode(),
                request));
    }

    @Operation(summary = "删除数据集")
    @WebLog
    @DeleteMapping("/datasets/{id}")
    public Result<Void> deleteDataset(@AuthenticationPrincipal AuthPrincipal principal,
                                      @PathVariable Long id) {
        assetService.deleteDataset(id, principal.userId(), principal.roleCode());
        return Result.success();
    }

    // -----------------------------------------------------------------------
    // 模型与算法
    // -----------------------------------------------------------------------

    @Operation(summary = "项目模型算法列表")
    @WebLog
    @GetMapping("/projects/{projectId}/models")
    public Result<PageResult<ModelResponse>> listModels(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(assetService.listModels(projectId, principal.userId(),
                principal.roleCode(), keyword, pageNum, pageSize));
    }

    @Operation(summary = "新建模型算法")
    @WebLog
    @PostMapping("/projects/{projectId}/models")
    public Result<ModelResponse> createModel(@AuthenticationPrincipal AuthPrincipal principal,
                                             @PathVariable Long projectId,
                                             @Valid @RequestBody ModelRequest request) {
        return Result.success(assetService.createModel(projectId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "模型算法详情")
    @WebLog
    @GetMapping("/models/{id}")
    public Result<ModelResponse> getModel(@AuthenticationPrincipal AuthPrincipal principal,
                                          @PathVariable Long id) {
        return Result.success(assetService.getModel(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "编辑模型算法")
    @WebLog
    @PutMapping("/models/{id}")
    public Result<ModelResponse> updateModel(@AuthenticationPrincipal AuthPrincipal principal,
                                             @PathVariable Long id,
                                             @Valid @RequestBody ModelRequest request) {
        return Result.success(assetService.updateModel(id, principal.userId(), principal.roleCode(),
                request));
    }

    @Operation(summary = "删除模型算法")
    @WebLog
    @DeleteMapping("/models/{id}")
    public Result<Void> deleteModel(@AuthenticationPrincipal AuthPrincipal principal,
                                    @PathVariable Long id) {
        assetService.deleteModel(id, principal.userId(), principal.roleCode());
        return Result.success();
    }

    // -----------------------------------------------------------------------
    // 实验记录
    // -----------------------------------------------------------------------

    @Operation(summary = "项目实验记录列表")
    @WebLog
    @GetMapping("/projects/{projectId}/experiments")
    public Result<PageResult<ExperimentResponse>> listExperiments(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(assetService.listExperiments(projectId, principal.userId(),
                principal.roleCode(), keyword, pageNum, pageSize));
    }

    @Operation(summary = "新建实验记录")
    @WebLog
    @PostMapping("/projects/{projectId}/experiments")
    public Result<ExperimentResponse> createExperiment(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @Valid @RequestBody ExperimentRequest request) {
        return Result.success(assetService.createExperiment(projectId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "实验记录详情")
    @WebLog
    @GetMapping("/experiments/{id}")
    public Result<ExperimentResponse> getExperiment(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @PathVariable Long id) {
        return Result.success(assetService.getExperiment(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "编辑实验记录")
    @WebLog
    @PutMapping("/experiments/{id}")
    public Result<ExperimentResponse> updateExperiment(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody ExperimentRequest request) {
        return Result.success(assetService.updateExperiment(id, principal.userId(), principal.roleCode(),
                request));
    }

    @Operation(summary = "删除实验记录")
    @WebLog
    @DeleteMapping("/experiments/{id}")
    public Result<Void> deleteExperiment(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long id) {
        assetService.deleteExperiment(id, principal.userId(), principal.roleCode());
        return Result.success();
    }

    // -----------------------------------------------------------------------
    // 科研成果
    // -----------------------------------------------------------------------

    @Operation(summary = "项目科研成果列表")
    @WebLog
    @GetMapping("/projects/{projectId}/achievements")
    public Result<PageResult<AchievementResponse>> listAchievements(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(assetService.listAchievements(projectId, principal.userId(),
                principal.roleCode(), keyword, pageNum, pageSize));
    }

    @Operation(summary = "新建科研成果")
    @WebLog
    @PostMapping("/projects/{projectId}/achievements")
    public Result<AchievementResponse> createAchievement(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @Valid @RequestBody AchievementRequest request) {
        return Result.success(assetService.createAchievement(projectId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "科研成果详情")
    @WebLog
    @GetMapping("/achievements/{id}")
    public Result<AchievementResponse> getAchievement(@AuthenticationPrincipal AuthPrincipal principal,
                                                      @PathVariable Long id) {
        return Result.success(assetService.getAchievement(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "编辑科研成果")
    @WebLog
    @PutMapping("/achievements/{id}")
    public Result<AchievementResponse> updateAchievement(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody AchievementRequest request) {
        return Result.success(assetService.updateAchievement(id, principal.userId(), principal.roleCode(),
                request));
    }

    @Operation(summary = "删除科研成果")
    @WebLog
    @DeleteMapping("/achievements/{id}")
    public Result<Void> deleteAchievement(@AuthenticationPrincipal AuthPrincipal principal,
                                          @PathVariable Long id) {
        assetService.deleteAchievement(id, principal.userId(), principal.roleCode());
        return Result.success();
    }
}
