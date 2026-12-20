package com.researchos.projectgraph;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.projectgraph.dto.KnowledgeBaseOverviewResponse;
import com.researchos.projectgraph.service.KnowledgeBaseOverviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "知识库积累")
@RestController
@RequestMapping("/api/v1")
public class KnowledgeBaseController {

    private final KnowledgeBaseOverviewService overviewService;

    public KnowledgeBaseController(KnowledgeBaseOverviewService overviewService) {
        this.overviewService = overviewService;
    }

    @Operation(summary = "项目知识库积累统计与状态")
    @WebLog
    @GetMapping("/projects/{projectId}/knowledge-base/overview")
    public Result<KnowledgeBaseOverviewResponse> overview(
            @AuthenticationPrincipal AuthPrincipal principal, @PathVariable Long projectId) {
        return Result.success(overviewService.overview(projectId, principal.userId(),
                principal.roleCode()));
    }
}
