package com.researchos.feedback;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import com.researchos.feedback.dto.AnswerFeedbackRequest;
import com.researchos.feedback.dto.AnswerFeedbackResponse;
import com.researchos.feedback.dto.FeedbackSummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 回答质量反馈接口：用户提交/取消评价，管理员导出评价数据。
 */
@Tag(name = "回答反馈")
@RestController
@RequestMapping("/api/v1")
public class AnswerFeedbackController {

    private final AnswerFeedbackService service;

    public AnswerFeedbackController(AnswerFeedbackService service) {
        this.service = service;
    }

    @Operation(summary = "提交或修改回答评价")
    @WebLog
    @PutMapping("/messages/{messageId}/feedback")
    public Result<AnswerFeedbackResponse> submit(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long messageId,
            @Valid @RequestBody AnswerFeedbackRequest request) {
        return Result.success(service.submit(principal.userId(), messageId, request));
    }

    @Operation(summary = "取消回答评价")
    @WebLog
    @DeleteMapping("/messages/{messageId}/feedback")
    public Result<Void> cancel(@AuthenticationPrincipal AuthPrincipal principal,
                               @PathVariable Long messageId) {
        service.cancel(principal.userId(), messageId);
        return Result.success();
    }

    @Operation(summary = "会话内已评价消息")
    @WebLog
    @GetMapping("/conversations/{conversationId}/feedback")
    public Result<List<FeedbackSummary>> list(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long conversationId) {
        return Result.success(service.listByConversation(principal.userId(), conversationId));
    }

    @Operation(summary = "导出回答反馈 CSV（ADMIN）")
    @WebLog
    @GetMapping("/admin/feedback/export")
    public ResponseEntity<byte[]> export(
            @AuthenticationPrincipal AuthPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        requireAdmin(principal);
        LocalDate end = to == null ? LocalDate.now() : to;
        LocalDate start = from == null ? end.minusDays(6) : from;
        if (start.isAfter(end)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "开始日期不能晚于结束日期");
        }
        byte[] content = service.exportCsv(start, end);
        String fileName = "answer-feedback-" + start + "-" + end + ".csv";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(fileName).build().toString())
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(content);
    }

    private void requireAdmin(AuthPrincipal principal) {
        if (!"ADMIN".equals(principal.roleCode())) {
            throw new BusinessException(ResultCode.FORBIDDEN, "仅管理员可导出反馈数据");
        }
    }
}
