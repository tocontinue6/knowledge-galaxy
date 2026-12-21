package com.researchos.crosspaper;

import com.researchos.auth.AuthPrincipal;
import com.researchos.common.aspect.WebLog;
import com.researchos.common.result.Result;
import com.researchos.crosspaper.dto.CrossPaperDtos.CompareAnalysisRequest;
import com.researchos.crosspaper.dto.CrossPaperDtos.CompareAnalysisResponse;
import com.researchos.crosspaper.dto.CrossPaperDtos.JointReadingResponse;
import com.researchos.crosspaper.dto.CrossPaperDtos.MatchRequest;
import com.researchos.crosspaper.dto.CrossPaperDtos.MatchTaskResponse;
import com.researchos.crosspaper.dto.CrossPaperDtos.RelatedPapersResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 跨论文知识关联与联合阅读接口（执行步骤阶段五/六）：
 * 节点关联论文查询、多篇论文联合阅读定位数据、AI 原文对照分析与手动触发匹配。
 */
@Tag(name = "跨论文知识关联与联合阅读")
@RestController
@RequestMapping("/api/v1/projects/{projectId}/cross-paper")
public class CrossPaperController {

    private final CrossPaperQueryService queryService;
    private final CrossPaperMatchService matchService;

    public CrossPaperController(CrossPaperQueryService queryService, CrossPaperMatchService matchService) {
        this.queryService = queryService;
        this.matchService = matchService;
    }

    @Operation(summary = "知识节点关联的其他论文与相关度（尚未匹配时自动触发增量匹配）")
    @WebLog
    @GetMapping("/related")
    public Result<RelatedPapersResponse> relatedPapers(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam Long paperId,
            @RequestParam Long nodeId) {
        return Result.success(queryService.relatedPapers(projectId, paperId, nodeId,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "多篇论文联合阅读数据：各论文原文证据页码与位置")
    @WebLog
    @GetMapping("/joint-reading")
    public Result<JointReadingResponse> jointReading(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestParam Long paperId,
            @RequestParam Long nodeId,
            @RequestParam(required = false) List<Long> paperIds) {
        return Result.success(queryService.jointReading(projectId, paperId, nodeId, paperIds,
                principal.userId(), principal.roleCode()));
    }

    @Operation(summary = "AI 多论文原文对照分析（仅基于已定位原文证据）")
    @WebLog
    @PostMapping("/compare-analysis")
    public Result<CompareAnalysisResponse> compareAnalysis(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestBody CompareAnalysisRequest request) {
        return Result.success(queryService.compareAnalysis(projectId, principal.userId(),
                principal.roleCode(), request));
    }

    @Operation(summary = "手动发起跨论文知识关联匹配任务（可只处理指定论文增量）")
    @WebLog
    @PostMapping("/match")
    public Result<MatchTaskResponse> requestMatch(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long projectId,
            @RequestBody(required = false) MatchRequest request) {
        Long paperId = request == null ? null : request.paperId();
        return Result.success(matchService.requestMatch(projectId, principal.userId(),
                principal.roleCode(), paperId));
    }
}
