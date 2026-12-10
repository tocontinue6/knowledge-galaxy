package com.researchos.agent.document;

import com.researchos.agent.document.dto.DocumentActionRequest;
import com.researchos.agent.document.dto.DocumentActionResponse;
import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 文档动作接口：阅读器与助手页共同发起，返回 runId 后沿用运行事件流订阅。
 */
@Tag(name = "文档动作")
@RestController
@RequestMapping("/api/v1/agent")
public class DocumentActionController {

    private final DocumentActionService service;

    public DocumentActionController(DocumentActionService service) {
        this.service = service;
    }

    @Operation(summary = "发起文档动作（当前支持选区提问）")
    @WebLog
    @PostMapping("/document-actions")
    public Result<DocumentActionResponse> execute(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @Valid @RequestBody DocumentActionRequest request) {
        return Result.success(service.execute(principal.userId(), principal.roleCode(), request));
    }
}
