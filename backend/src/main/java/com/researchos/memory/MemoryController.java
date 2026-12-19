package com.researchos.memory;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.memory.dto.MemoryAcceptRequest;
import com.researchos.memory.dto.MemoryCandidateResponse;
import com.researchos.memory.dto.MemoryCreateRequest;
import com.researchos.memory.dto.MemoryFeedbackResponse;
import com.researchos.memory.dto.MemoryRejectRequest;
import com.researchos.memory.dto.MemoryResponse;
import com.researchos.memory.dto.MemoryUpdateRequest;
import com.researchos.memory.service.MemoryCandidateService;
import com.researchos.memory.service.PersonalMemoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
 * 个人记忆接口（仅本人）：记忆管理、变更历史、候选记忆确认与拒绝。
 * 所有操作只按当前登录用户的 user_id 隔离，任何接口都不返回他人记忆内容。
 */
@Tag(name = "个人记忆")
@RestController
@RequestMapping("/api/v1/memories")
public class MemoryController {

    private final PersonalMemoryService personalMemoryService;
    private final MemoryCandidateService candidateService;

    public MemoryController(PersonalMemoryService personalMemoryService,
                            MemoryCandidateService candidateService) {
        this.personalMemoryService = personalMemoryService;
        this.candidateService = candidateService;
    }

    @Operation(summary = "个人记忆列表（可按类型、作用范围、项目过滤）")
    @WebLog
    @GetMapping
    public Result<List<MemoryResponse>> list(@AuthenticationPrincipal AuthPrincipal principal,
                                             @RequestParam(required = false) String memoryType,
                                             @RequestParam(required = false) String scope,
                                             @RequestParam(required = false) Long projectId) {
        return Result.success(personalMemoryService.list(principal.userId(), memoryType, scope, projectId));
    }

    @Operation(summary = "手动新增记忆")
    @WebLog
    @PostMapping
    public Result<MemoryResponse> create(@AuthenticationPrincipal AuthPrincipal principal,
                                         @RequestBody MemoryCreateRequest request) {
        return Result.success(personalMemoryService.create(principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "编辑记忆内容与作用范围")
    @WebLog
    @PutMapping("/{id}")
    public Result<MemoryResponse> update(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long id,
                                         @RequestBody MemoryUpdateRequest request) {
        return Result.success(personalMemoryService.update(id, principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "停用记忆")
    @WebLog
    @PostMapping("/{id}/disable")
    public Result<MemoryResponse> disable(@AuthenticationPrincipal AuthPrincipal principal,
                                          @PathVariable Long id) {
        return Result.success(personalMemoryService.disable(id, principal.userId()));
    }

    @Operation(summary = "重新启用记忆")
    @WebLog
    @PostMapping("/{id}/enable")
    public Result<MemoryResponse> enable(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long id) {
        return Result.success(personalMemoryService.enable(id, principal.userId()));
    }

    @Operation(summary = "删除记忆（软删除）")
    @WebLog
    @DeleteMapping("/{id}")
    public Result<Void> delete(@AuthenticationPrincipal AuthPrincipal principal,
                               @PathVariable Long id) {
        personalMemoryService.delete(id, principal.userId());
        return Result.success();
    }

    @Operation(summary = "记忆变更历史")
    @WebLog
    @GetMapping("/{id}/feedbacks")
    public Result<List<MemoryFeedbackResponse>> feedbacks(@AuthenticationPrincipal AuthPrincipal principal,
                                                          @PathVariable Long id) {
        return Result.success(personalMemoryService.feedbacks(id, principal.userId()));
    }

    @Operation(summary = "待确认候选记忆列表")
    @WebLog
    @GetMapping("/candidates")
    public Result<List<MemoryCandidateResponse>> candidates(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(candidateService.listPending(principal.userId()));
    }

    @Operation(summary = "确认候选记忆（可先修改内容）")
    @WebLog
    @PostMapping("/candidates/{id}/accept")
    public Result<MemoryResponse> accept(@AuthenticationPrincipal AuthPrincipal principal,
                                         @PathVariable Long id,
                                         @RequestBody(required = false) MemoryAcceptRequest request) {
        return Result.success(candidateService.accept(id, principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "拒绝候选记忆")
    @WebLog
    @PostMapping("/candidates/{id}/reject")
    public Result<MemoryCandidateResponse> reject(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable Long id,
                                                  @RequestBody(required = false) MemoryRejectRequest request) {
        return Result.success(candidateService.reject(id, principal.userId(), request));
    }
}
