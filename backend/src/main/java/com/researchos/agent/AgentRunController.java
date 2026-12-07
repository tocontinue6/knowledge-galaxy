package com.researchos.agent;

import com.researchos.agent.dto.AgentRunResponse;
import com.researchos.agent.dto.ConfirmRunResponse;
import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.Result;
import com.researchos.conversation.ChatService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Agent 运行接口：状态查询（断线恢复）、SSE 订阅、停止生成、确认写操作。
 */
@Tag(name = "Agent 运行")
@RestController
@RequestMapping("/api/v1")
public class AgentRunController {

    private final AgentRunService agentRunService;
    private final ChatService chatService;
    private final AgentEventPublisher eventPublisher;

    public AgentRunController(AgentRunService agentRunService, ChatService chatService,
                              AgentEventPublisher eventPublisher) {
        this.agentRunService = agentRunService;
        this.chatService = chatService;
        this.eventPublisher = eventPublisher;
    }

    @Operation(summary = "运行详情（含已生成内容、引用与工具明细）")
    @WebLog
    @GetMapping("/agent/runs/{runId}")
    public Result<AgentRunResponse> get(@AuthenticationPrincipal AuthPrincipal principal,
                                        @PathVariable Long runId) {
        return Result.success(agentRunService.detail(runId, principal.userId()));
    }

    @Operation(summary = "订阅运行事件流")
    @GetMapping(value = "/agent/runs/{runId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter events(@AuthenticationPrincipal AuthPrincipal principal,
                             @PathVariable Long runId) {
        try {
            agentRunService.requireOwned(runId, principal.userId());
        } catch (BusinessException ex) {
            // SSE 响应头已确定为 text/event-stream，这里用事件告知客户端，避免内容协商失败
            SseEmitter emitter = new SseEmitter(1000L);
            try {
                emitter.send(SseEmitter.event().name("run_failed")
                        .data("{\"code\":40300,\"message\":\"无权访问该运行\",\"retryable\":false}",
                                MediaType.TEXT_PLAIN));
            } catch (Exception ignored) {
                // 连接无法写入时直接结束
            }
            emitter.complete();
            return emitter;
        }
        return eventPublisher.subscribe(runId);
    }

    @Operation(summary = "停止生成（保留已生成内容）")
    @WebLog
    @PostMapping("/agent/runs/{runId}/cancel")
    public Result<AgentRunResponse> cancel(@AuthenticationPrincipal AuthPrincipal principal,
                                           @PathVariable Long runId) {
        return Result.success(agentRunService.cancel(runId, principal.userId()));
    }

    @Operation(summary = "确认写操作（保存为待审核知识）")
    @WebLog
    @PostMapping("/agent/runs/{runId}/confirm")
    public Result<ConfirmRunResponse> confirm(@AuthenticationPrincipal AuthPrincipal principal,
                                              @PathVariable Long runId) {
        return Result.success(chatService.confirmRun(runId, principal.userId(), principal.roleCode()));
    }
}
