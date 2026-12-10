package com.researchos.agent.usage;

import com.researchos.agent.usage.dto.UsageEstimateRequest;
import com.researchos.agent.usage.dto.UsageEstimateResponse;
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
 * Agent 用量预估接口：文档动作执行前调用，超过阈值时前端必须二次确认。
 */
@Tag(name = "Agent 用量")
@RestController
@RequestMapping("/api/v1/agent/usage")
public class UsageController {

    private final UsageEstimator usageEstimator;

    public UsageController(UsageEstimator usageEstimator) {
        this.usageEstimator = usageEstimator;
    }

    @Operation(summary = "预估文档动作的 token 与费用")
    @WebLog
    @PostMapping("/estimate")
    public Result<UsageEstimateResponse> estimate(@AuthenticationPrincipal AuthPrincipal principal,
                                                  @Valid @RequestBody UsageEstimateRequest request) {
        return Result.success(usageEstimator.estimate(principal.userId(), request));
    }
}
