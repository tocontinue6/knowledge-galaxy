package com.researchos.conversation;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.ratelimit.RateLimiter;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.Result;
import com.researchos.conversation.dto.ConversationResponse;
import com.researchos.conversation.dto.CreateConversationRequest;
import com.researchos.conversation.dto.ImportReaderHistoryRequest;
import com.researchos.conversation.dto.ImportReaderHistoryResponse;
import com.researchos.conversation.dto.LockConversationModelRequest;
import com.researchos.conversation.dto.RecentConversationResponse;
import com.researchos.conversation.dto.MessageResponse;
import com.researchos.conversation.dto.MoveConversationProjectRequest;
import com.researchos.conversation.dto.RegenerateResponse;
import com.researchos.conversation.dto.SaveKnowledgeRequest;
import com.researchos.conversation.dto.SendMessageRequest;
import com.researchos.conversation.dto.SendMessageResponse;
import com.researchos.conversation.dto.UpdateConversationRequest;
import com.researchos.knowledge.dto.KnowledgeResponse;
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

import java.time.Duration;
import java.util.List;

/**
 * 会话与消息接口。发送消息立即返回 runId，正文通过 SSE 订阅。
 */
@Tag(name = "对话")
@RestController
@RequestMapping("/api/v1")
public class ConversationController {

    private final ConversationService conversationService;
    private final ChatService chatService;
    private final RateLimiter rateLimiter;

    public ConversationController(ConversationService conversationService, ChatService chatService,
                                  RateLimiter rateLimiter) {
        this.conversationService = conversationService;
        this.chatService = chatService;
        this.rateLimiter = rateLimiter;
    }

    @Operation(summary = "会话列表")
    @WebLog
    @GetMapping("/conversations")
    public Result<PageResult<ConversationResponse>> list(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) Long paperId,
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean favoriteOnly,
            @RequestParam(required = false) Boolean archived,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "20") int pageSize) {
        return Result.success(conversationService.list(principal.userId(), principal.roleCode(),
                projectId, paperId, scope, keyword, favoriteOnly, archived, category, pageNum, pageSize));
    }

    @Operation(summary = "会话分类列表")
    @WebLog
    @GetMapping("/conversations/categories")
    public Result<List<String>> categories(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(conversationService.categories(principal.userId()));
    }

    @Operation(summary = "最近活跃会话（优先论文会话，否则通用会话）")
    @WebLog
    @GetMapping("/conversations/recent")
    public Result<RecentConversationResponse> recent(@AuthenticationPrincipal AuthPrincipal principal) {
        return Result.success(conversationService.recent(principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "导入阅读器本地历史为论文会话（幂等）")
    @WebLog
    @PostMapping("/conversations/import-reader-history")
    public Result<ImportReaderHistoryResponse> importReaderHistory(
            @AuthenticationPrincipal AuthPrincipal principal,
            @Valid @RequestBody ImportReaderHistoryRequest request) {
        return Result.success(conversationService.importReaderHistory(principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "新建会话")
    @WebLog
    @PostMapping("/conversations")
    public Result<ConversationResponse> create(@AuthenticationPrincipal AuthPrincipal principal,
                                               @Valid @RequestBody CreateConversationRequest request) {
        return Result.success(conversationService.create(principal.userId(), principal.roleCode(),
                request));
    }

    @Operation(summary = "会话详情")
    @WebLog
    @GetMapping("/conversations/{id}")
    public Result<ConversationResponse> get(@AuthenticationPrincipal AuthPrincipal principal,
                                            @PathVariable Long id) {
        return Result.success(conversationService.get(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "更新会话设置")
    @WebLog
    @PutMapping("/conversations/{id}")
    public Result<ConversationResponse> update(@AuthenticationPrincipal AuthPrincipal principal,
                                               @PathVariable Long id,
                                               @Valid @RequestBody UpdateConversationRequest request) {
        return Result.success(conversationService.updateSettings(id, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "迁移会话的项目归属（projectId 为空表示移出项目）")
    @WebLog
    @PutMapping("/conversations/{id}/project")
    public Result<ConversationResponse> moveProject(@AuthenticationPrincipal AuthPrincipal principal,
                                                    @PathVariable Long id,
                                                    @RequestBody MoveConversationProjectRequest request) {
        return Result.success(conversationService.moveProject(id, principal.userId(),
                principal.roleCode(), request == null ? null : request.projectId()));
    }

    @Operation(summary = "锁定/解除会话模型")
    @WebLog
    @PutMapping("/conversations/{id}/model")
    public Result<ConversationResponse> lockModel(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @PathVariable Long id,
                                                  @RequestBody LockConversationModelRequest request) {
        return Result.success(conversationService.lockModel(id, principal.userId(),
                principal.roleCode(), request.modelProfileId()));
    }

    @Operation(summary = "删除会话")
    @WebLog
    @DeleteMapping("/conversations/{id}")
    public Result<Void> delete(@AuthenticationPrincipal AuthPrincipal principal,
                               @PathVariable Long id) {
        conversationService.delete(id, principal.userId(), principal.roleCode());
        return Result.success();
    }

    @Operation(summary = "会话消息列表")
    @WebLog
    @GetMapping("/conversations/{id}/messages")
    public Result<PageResult<MessageResponse>> messages(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long id,
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "100") int pageSize) {
        return Result.success(conversationService.messages(id, principal.userId(),
                principal.roleCode(), pageNum, pageSize));
    }

    @Operation(summary = "发送消息（立即返回 runId）")
    @WebLog
    @PostMapping("/conversations/{id}/messages")
    public Result<SendMessageResponse> send(@AuthenticationPrincipal AuthPrincipal principal,
                                            @PathVariable Long id,
                                            @Valid @RequestBody SendMessageRequest request) {
        rateLimiter.check("rate:chat:" + principal.userId(), 30, Duration.ofMinutes(1));
        return Result.success(chatService.send(id, principal.userId(), principal.roleCode(), request));
    }

    @Operation(summary = "重新生成回答")
    @WebLog
    @PostMapping("/messages/{id}/regenerate")
    public Result<RegenerateResponse> regenerate(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable Long id) {
        return Result.success(chatService.regenerate(id, principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "保存回答为知识（待审核）")
    @WebLog
    @PostMapping("/messages/{id}/save-knowledge")
    public Result<KnowledgeResponse> saveKnowledge(@AuthenticationPrincipal AuthPrincipal principal,
                                                   @PathVariable Long id,
                                                   @RequestBody(required = false) SaveKnowledgeRequest request) {
        return Result.success(chatService.saveKnowledge(id, principal.userId(),
                principal.roleCode(), request));
    }
}
