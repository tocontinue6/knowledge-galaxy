package com.researchos.learning;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.learning.dto.LearningPathResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * AI 学习与探索路径接口。
 */
@Tag(name = "学习路径")
@RestController
@RequestMapping("/api/v1")
public class LearningPathController {

    private final LearningPathService learningPathService;

    public LearningPathController(LearningPathService learningPathService) {
        this.learningPathService = learningPathService;
    }

    @Operation(summary = "基于项目知识图谱生成学习路径（自动归档报告）")
    @WebLog
    @PostMapping("/projects/{projectId}/learning-paths")
    public Result<LearningPathResponse> generate(@AuthenticationPrincipal AuthPrincipal principal,
                                                 @PathVariable Long projectId) {
        return Result.success(learningPathService.generate(projectId, principal.userId(),
                principal.roleCode()));
    }
}
