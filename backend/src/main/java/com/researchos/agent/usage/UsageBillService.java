package com.researchos.agent.usage;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.researchos.agent.usage.dto.UsageModelAggRow;
import com.researchos.agent.usage.dto.UsageModelStat;
import com.researchos.agent.usage.dto.UsageProjectAggRow;
import com.researchos.agent.usage.dto.UsageProjectStat;
import com.researchos.agent.usage.dto.UsageRunItem;
import com.researchos.agent.usage.dto.UsageSummaryResponse;
import com.researchos.agent.usage.mapper.RunUsageMapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.PageResult;
import com.researchos.common.result.ResultCode;
import com.researchos.project.Project;
import com.researchos.project.mapper.ProjectMapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 用量账单：按时间/项目/模型聚合与明细查询，并导出 CSV。
 * 账单只读 biz_run_usage；BYOK 不计费但保留 tokens 记录，供用户核对消耗。
 */
@Service
public class UsageBillService {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_EXPORT_ROWS = 5000;
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final RunUsageMapper usageMapper;
    private final ProjectMapper projectMapper;

    public UsageBillService(RunUsageMapper usageMapper, ProjectMapper projectMapper) {
        this.usageMapper = usageMapper;
        this.projectMapper = projectMapper;
    }

    public UsageSummaryResponse summary(Long userId, LocalDate from, LocalDate to,
                                        Long projectId, String modelName) {
        LocalDateTime start = startOf(from);
        LocalDateTime end = endOf(to);
        List<UsageModelAggRow> modelRows = usageMapper.groupByModel(
                userId, start, end, projectId, trimToNull(modelName));
        List<UsageProjectAggRow> projectRows = usageMapper.groupByProject(
                userId, start, end, projectId, trimToNull(modelName));

        List<UsageModelStat> byModel = new ArrayList<>();
        long totalRuns = 0;
        long totalPrompt = 0;
        long totalCompletion = 0;
        long totalCost = 0;
        long platformCost = 0;
        long byokCost = 0;
        long platformRuns = 0;
        long byokRuns = 0;
        for (UsageModelAggRow row : modelRows) {
            long runs = nvl(row.getRuns());
            long prompt = nvl(row.getPromptTokens());
            long completion = nvl(row.getCompletionTokens());
            long cost = nvl(row.getCostMicros());
            byModel.add(new UsageModelStat(row.getModelName(), row.getBillSource(), runs,
                    prompt, completion, prompt + completion, cost));
            totalRuns += runs;
            totalPrompt += prompt;
            totalCompletion += completion;
            totalCost += cost;
            if ("PLATFORM".equals(row.getBillSource())) {
                platformCost += cost;
                platformRuns += runs;
            } else {
                byokCost += cost;
                byokRuns += runs;
            }
        }
        List<UsageProjectStat> byProject = projectRows.stream()
                .map(row -> new UsageProjectStat(row.getProjectId(), row.getProjectName(),
                        nvl(row.getRuns()), nvl(row.getTotalTokens()), nvl(row.getCostMicros())))
                .toList();
        return new UsageSummaryResponse(from, to, totalRuns, totalPrompt, totalCompletion,
                totalPrompt + totalCompletion, totalCost, platformCost, byokCost,
                platformRuns, byokRuns, byModel, byProject);
    }

    public PageResult<UsageRunItem> runs(Long userId, LocalDate from, LocalDate to,
                                         Long projectId, String modelName, String billSource,
                                         int pageNum, int pageSize) {
        int safePageNum = Math.max(pageNum, 1);
        int safePageSize = Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        Page<RunUsage> page = usageMapper.selectPage(new Page<>(safePageNum, safePageSize),
                filter(userId, from, to, projectId, modelName, billSource));
        Map<Long, String> projectNames = projectNames(page.getRecords());
        List<UsageRunItem> records = page.getRecords().stream()
                .map(row -> toItem(row, projectNames.get(row.getProjectId())))
                .toList();
        return new PageResult<>(records, page.getTotal(), safePageNum, safePageSize);
    }

    /** 导出 CSV：UTF-8 BOM + 逗号转义，最多 5000 行，避免一次拉爆内存 */
    public byte[] exportCsv(Long userId, LocalDate from, LocalDate to,
                            Long projectId, String modelName, String billSource) {
        List<RunUsage> rows = usageMapper.selectList(filter(userId, from, to, projectId,
                modelName, billSource).last("LIMIT " + MAX_EXPORT_ROWS));
        Map<Long, String> projectNames = projectNames(rows);
        StringBuilder builder = new StringBuilder("\uFEFF");
        builder.append("时间,运行编号,项目,模型,计费来源,倍率,提示tokens,补全tokens,总tokens,费用(元),是否回退,动作\n");
        for (RunUsage row : rows) {
            int prompt = nvl(row.getPromptTokens());
            int completion = nvl(row.getCompletionTokens());
            int multiplierBp = row.getMultiplierBp() == null ? 10_000 : row.getMultiplierBp();
            builder.append(csv(row.getCreatedAt() == null ? "" : row.getCreatedAt().format(TIME_FORMAT)))
                    .append(',').append(csv(String.valueOf(row.getRunId())))
                    .append(',').append(csv(projectNames.getOrDefault(row.getProjectId(), "未绑定项目")))
                    .append(',').append(csv(row.getModelName()))
                    .append(',').append(csv(row.getBillSource()))
                    .append(',').append(BigDecimal.valueOf(multiplierBp).movePointLeft(4).toPlainString())
                    .append(',').append(prompt)
                    .append(',').append(completion)
                    .append(',').append(prompt + completion)
                    .append(',').append(BigDecimal.valueOf(nvl(row.getCostMicros())).movePointLeft(6).toPlainString())
                    .append(',').append(row.getFallback() != null && row.getFallback() == 1 ? "是" : "否")
                    .append(',').append(csv(row.getAction()))
                    .append('\n');
        }
        return builder.toString().getBytes(StandardCharsets.UTF_8);
    }

    private LambdaQueryWrapper<RunUsage> filter(Long userId, LocalDate from, LocalDate to,
                                                Long projectId, String modelName, String billSource) {
        String normalizedModel = trimToNull(modelName);
        String normalizedSource = trimToNull(billSource);
        return new LambdaQueryWrapper<RunUsage>()
                .eq(RunUsage::getUserId, userId)
                .ge(RunUsage::getCreatedAt, startOf(from))
                .lt(RunUsage::getCreatedAt, endOf(to))
                .eq(projectId != null, RunUsage::getProjectId, projectId)
                .eq(normalizedModel != null, RunUsage::getModelName, normalizedModel)
                .eq(normalizedSource != null, RunUsage::getBillSource, normalizedSource)
                .orderByDesc(RunUsage::getId);
    }

    private Map<Long, String> projectNames(List<RunUsage> rows) {
        List<Long> projectIds = rows.stream()
                .map(RunUsage::getProjectId)
                .filter(id -> id != null)
                .distinct()
                .toList();
        if (projectIds.isEmpty()) {
            return Map.of();
        }
        return projectMapper.selectList(new LambdaQueryWrapper<Project>()
                        .in(Project::getId, projectIds)
                        .eq(Project::getDeleted, 0L))
                .stream()
                .collect(Collectors.toMap(Project::getId, Project::getName,
                        (first, second) -> first));
    }

    private UsageRunItem toItem(RunUsage row, String projectName) {
        int prompt = nvl(row.getPromptTokens());
        int completion = nvl(row.getCompletionTokens());
        return new UsageRunItem(row.getId(), row.getRunId(), row.getTaskId(), row.getProjectId(),
                projectName, row.getModelName(), row.getBillSource(),
                row.getMultiplierBp() == null ? 10_000 : row.getMultiplierBp(),
                row.getFallback() != null && row.getFallback() == 1, row.getAction(),
                prompt, completion, prompt + completion, nvl(row.getCostMicros()),
                row.getCreatedAt());
    }

    private LocalDateTime startOf(LocalDate date) {
        return requireRange(date).atStartOfDay();
    }

    private LocalDateTime endOf(LocalDate date) {
        return requireRange(date).plusDays(1).atStartOfDay();
    }

    private LocalDate requireRange(LocalDate date) {
        if (date == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "缺少时间范围");
        }
        return date;
    }

    private String csv(String value) {
        if (value == null) {
            return "";
        }
        String text = value.replace("\"", "\"\"");
        return text.contains(",") || text.contains("\"") || text.contains("\n")
                ? "\"" + text + "\"" : text;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private long nvl(Long value) {
        return value == null ? 0L : value;
    }

    private int nvl(Integer value) {
        return value == null ? 0 : value;
    }
}
