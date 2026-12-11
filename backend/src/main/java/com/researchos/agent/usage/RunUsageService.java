package com.researchos.agent.usage;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.agent.usage.mapper.RunUsageMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

/**
 * 运行用量记录：平台与 BYOK 共用。写入失败不应影响主流程，由调用方决定是否吞掉异常。
 */
@Service
public class RunUsageService {

    private final RunUsageMapper mapper;

    public RunUsageService(RunUsageMapper mapper) {
        this.mapper = mapper;
    }

    public void record(Long runId, Long taskId, Long userId, Long projectId, Long modelProfileId,
                       String billSource, Integer multiplierBp, String modelName, boolean fallback,
                       String action, int promptTokens, int completionTokens, long costMicros) {
        RunUsage usage = new RunUsage();
        usage.setRunId(runId);
        usage.setTaskId(taskId);
        usage.setUserId(userId);
        usage.setProjectId(projectId);
        usage.setModelProfileId(modelProfileId);
        usage.setBillSource(billSource);
        usage.setMultiplierBp(multiplierBp == null ? 10_000 : multiplierBp);
        usage.setModelName(modelName);
        usage.setFallback(fallback ? 1 : 0);
        usage.setAction(action);
        usage.setPromptTokens(promptTokens);
        usage.setCompletionTokens(completionTokens);
        usage.setCostMicros(costMicros);
        mapper.insert(usage);
    }

    /** 运行详情用：一次运行可能重试多次，取最近一条用量。 */
    public RunUsage latestByRun(Long runId) {
        List<RunUsage> rows = mapper.selectList(new LambdaQueryWrapper<RunUsage>()
                .eq(RunUsage::getRunId, runId)
                .orderByDesc(RunUsage::getId)
                .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 指定自然月内平台模型消耗的 token 总量，用于免费池提示 */
    public long totalPlatformTokens(Long userId, LocalDate periodStart, LocalDate periodEnd) {
        Long total = mapper.sumPlatformTokens(userId, periodStart.atStartOfDay(),
                periodEnd.plusDays(1).atStartOfDay());
        return total == null ? 0L : total;
    }
}
