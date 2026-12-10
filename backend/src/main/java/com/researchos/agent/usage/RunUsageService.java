package com.researchos.agent.usage;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.agent.usage.mapper.RunUsageMapper;
import org.springframework.stereotype.Service;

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

    public void record(Long runId, Long taskId, Long userId, Long modelProfileId, String billSource,
                       String modelName, String action, int promptTokens, int completionTokens,
                       long costMicros) {
        RunUsage usage = new RunUsage();
        usage.setRunId(runId);
        usage.setTaskId(taskId);
        usage.setUserId(userId);
        usage.setModelProfileId(modelProfileId);
        usage.setBillSource(billSource);
        usage.setModelName(modelName);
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
}
