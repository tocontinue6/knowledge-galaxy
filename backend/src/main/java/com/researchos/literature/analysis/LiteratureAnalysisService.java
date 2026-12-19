package com.researchos.literature.analysis;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.agent.AgentRun;
import com.researchos.agent.AgentRunService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.literature.Paper;
import com.researchos.literature.PaperChunk;
import com.researchos.literature.PaperSummary;
import com.researchos.literature.PaperService;
import com.researchos.literature.dto.CompareResponse;
import com.researchos.literature.dto.SummaryResponse;
import com.researchos.literature.mapper.PaperChunkMapper;
import com.researchos.literature.mapper.PaperMapper;
import com.researchos.literature.mapper.PaperSummaryMapper;
import com.researchos.memory.dto.MemoryInjection;
import com.researchos.memory.service.MemoryContextService;
import com.researchos.model.EffectiveModelResolver;
import com.researchos.model.ModelClient;
import com.researchos.model.ModelProperties;
import com.researchos.model.PromptTemplates;
import com.researchos.observability.ModelCallContext;
import com.researchos.report.AnalysisReportService;
import com.researchos.task.TaskRecord;
import com.researchos.task.TaskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 文献智能分析：结构化摘要与多文献比较。
 * 模型输出必须是 JSON；不合法时重试一次，仍失败则落库为 PARTIAL 并保留原文，
 * 让用户看到"部分成功"而不是整个任务失败。
 */
@Service
public class LiteratureAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(LiteratureAnalysisService.class);

    private static final String TYPE_STRUCTURED = "STRUCTURED";
    private static final int MAX_CONTEXT_CHARS = 12000;
    private static final int COMPARE_CONTEXT_CHARS = 3500;
    private static final int MAX_CHUNKS = 60;
    private static final List<String> REQUIRED_SUMMARY_FIELDS = List.of(
            "researchProblem", "method", "dataAndMaterials", "experiments", "results",
            "innovations", "limitations", "conclusions", "keywords", "sources");

    private final PaperMapper paperMapper;
    private final PaperChunkMapper paperChunkMapper;
    private final PaperSummaryMapper paperSummaryMapper;
    private final PaperService paperService;
    private final TaskService taskService;
    private final ModelClient modelClient;
    private final PromptTemplates promptTemplates;
    private final ModelProperties modelProperties;
    private final AnalysisReportService reportService;
    private final EffectiveModelResolver modelResolver;
    private final MemoryContextService memoryContextService;
    private final AgentRunService agentRunService;

    public LiteratureAnalysisService(PaperMapper paperMapper, PaperChunkMapper paperChunkMapper,
                                     PaperSummaryMapper paperSummaryMapper, PaperService paperService,
                                     TaskService taskService, ModelClient modelClient,
                                     PromptTemplates promptTemplates, ModelProperties modelProperties,
                                     AnalysisReportService reportService,
                                     EffectiveModelResolver modelResolver,
                                     MemoryContextService memoryContextService,
                                     AgentRunService agentRunService) {
        this.paperMapper = paperMapper;
        this.paperChunkMapper = paperChunkMapper;
        this.paperSummaryMapper = paperSummaryMapper;
        this.paperService = paperService;
        this.taskService = taskService;
        this.modelClient = modelClient;
        this.promptTemplates = promptTemplates;
        this.modelProperties = modelProperties;
        this.reportService = reportService;
        this.modelResolver = modelResolver;
        this.memoryContextService = memoryContextService;
        this.agentRunService = agentRunService;
    }

    /**
     * 发起结构化摘要（异步任务）。
     */
    public TaskRecord requestSummary(Long paperId, Long userId, String roleCode) {
        Paper paper = paperService.requireAccessible(paperId, userId, roleCode);
        if (!"COMPLETED".equals(paper.getParseStatus())) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "文献尚未解析完成，暂不能生成摘要");
        }
        Long modelProfileId = modelResolver.resolveProfileId(userId, null, null, null);
        return taskService.createSummaryTask(userId, paperId, modelProfileId);
    }

    public SummaryResponse latest(Long paperId, Long userId, String roleCode) {
        paperService.requireAccessible(paperId, userId, roleCode);
        PaperSummary summary = findLatest(paperId, TYPE_STRUCTURED);
        if (summary == null) {
            throw new BusinessException(ResultCode.NOT_FOUND, "该文献还没有生成摘要");
        }
        return new SummaryResponse(summary.getId(), summary.getPaperId(), summary.getSummaryType(),
                parseContent(summary.getContent()), summary.getModelName(), summary.getVersion(),
                summary.getStatus(), summary.getCreatedAt());
    }

    /**
     * 任务执行入口：返回最终落库状态与摘要编号（COMPLETED / PARTIAL）。
     */
    public SummaryTaskResult generateSummaryForTask(Long paperId, Long userId, Long modelProfileId) {
        return generateSummaryForTask(paperId, userId, modelProfileId, null, null);
    }

    /**
     * 任务执行入口：返回最终落库状态与摘要编号（COMPLETED / PARTIAL）。
     * 文档动作按策略只注入回答偏好与科研偏好，运行记录只保存使用的记忆 ID。
     */
    public SummaryTaskResult generateSummaryForTask(Long paperId, Long userId, Long modelProfileId,
                                                    Long projectId, Long taskId) {
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "文献不存在或已删除");
        }
        EffectiveModelResolver.ResolvedModel model =
                modelResolver.resolveSnapshot(userId, modelProfileId);
        log.info("摘要生成使用模型 paperId={} profileId={} modelName={} billSource={}",
                paperId, model.profileId(), model.modelName(), model.billSource());
        MemoryInjection memory = memoryContextService.assemble(userId, projectId, "SUMMARIZE");
        if (taskId != null && !memory.memoryIds().isEmpty()) {
            AgentRun run = agentRunService.findByTaskId(taskId);
            if (run != null) {
                agentRunService.saveMemoryIds(run.getId(), memory.memoryIds());
            }
        }
        String memoryBlock = memory.block().isBlank() ? "" : memory.block() + "\n";
        String context = buildPaperContext(paper, MAX_CONTEXT_CHARS);
        String userPrompt = "标题：" + safe(paper.getTitle()) + "\n"
                + "作者：" + safe(paper.getAuthors()) + "\n"
                + "摘要：" + safe(paper.getAbstractText()) + "\n"
                + memoryBlock
                + "正文（含物理页标记）：\n" + context;

        ModelCallContext.open(userId, null, null, "SUMMARIZE");
        String raw;
        Map<String, Object> parsed;
        try {
            raw = model.client().complete(promptTemplates.summary(), userPrompt);
            parsed = tryParseJson(raw);
            if (parsed == null || !parsed.keySet().containsAll(REQUIRED_SUMMARY_FIELDS)) {
                // 重试一次，尽量拿到合法 JSON
                raw = model.client().complete(promptTemplates.summary(), userPrompt);
                parsed = tryParseJson(raw);
            }
        } finally {
            ModelCallContext.clear();
        }
        if (parsed != null && parsed.keySet().containsAll(REQUIRED_SUMMARY_FIELDS)) {
            Long summaryId = insertSummary(paperId, TYPE_STRUCTURED, JsonUtils.toJson(parsed),
                    "COMPLETED", userId, model.modelName(), modelProfileId);
            archiveSummaryReport(paper, userId, parsed, model.modelName());
            return new SummaryTaskResult("COMPLETED", summaryId);
        }
        Map<String, Object> fallback = new LinkedHashMap<>();
        fallback.put("rawText", raw);
        fallback.put("notice", "模型输出不是合法结构化 JSON，已保留原文供人工修正");
        Long summaryId = insertSummary(paperId, TYPE_STRUCTURED, JsonUtils.toJson(fallback),
                "PARTIAL", userId, model.modelName(), modelProfileId);
        archiveSummaryReport(paper, userId, fallback, model.modelName());
        log.warn("摘要输出不合法，已降级为 PARTIAL paperId={}", paperId);
        return new SummaryTaskResult("PARTIAL", summaryId);
    }

    /**
     * 多文献比较。请求少于 2 篇直接拒绝；因权限或未解析被排除的文献会在响应中列出。
     */
    public CompareResponse compare(List<Long> paperIds, Long userId, String roleCode) {
        List<Long> distinct = new ArrayList<>(new LinkedHashSet<>(paperIds == null ? List.of() : paperIds));
        if (distinct.size() < 2) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "至少选择 2 篇文献进行比较");
        }
        if (distinct.size() > 4) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION, "一次最多比较 4 篇文献");
        }

        List<CompareResponse.ExcludedPaper> excluded = new ArrayList<>();
        List<Long> includedIds = new ArrayList<>();
        Map<Long, String> titles = new LinkedHashMap<>();
        StringBuilder contextBuilder = new StringBuilder();

        for (Long paperId : distinct) {
            try {
                Paper paper = paperService.requireAccessible(paperId, userId, roleCode);
                if (!"COMPLETED".equals(paper.getParseStatus())) {
                    excluded.add(new CompareResponse.ExcludedPaper(paperId, "文献尚未解析完成"));
                    continue;
                }
                includedIds.add(paperId);
                titles.put(paperId, paper.getTitle());
                contextBuilder.append("\n=== 文献 ").append(paperId).append(" ===\n")
                        .append("标题：").append(safe(paper.getTitle())).append('\n');
                if (paper.getPublicationYear() != null) {
                    contextBuilder.append("年份：").append(paper.getPublicationYear()).append('\n');
                }
                contextBuilder.append("摘要：").append(truncate(safe(paper.getAbstractText()), 800)).append('\n')
                        .append(buildPaperContext(paper, COMPARE_CONTEXT_CHARS)).append('\n');
            } catch (BusinessException ex) {
                excluded.add(new CompareResponse.ExcludedPaper(paperId, "无权访问或文献不存在"));
            }
        }

        if (includedIds.size() < 2) {
            return new CompareResponse(includedIds, excluded, null, modelLabel(), "INSUFFICIENT");
        }

        String userPrompt = "参与比较的文献 ID：" + includedIds + "\n" + contextBuilder;
        ModelCallContext.open(userId, null, null, "SUMMARIZE");
        String raw;
        Map<String, Object> parsed;
        try {
            raw = modelClient.complete(promptTemplates.compare(), userPrompt);
            parsed = tryParseJson(raw);
            if (parsed == null || !parsed.containsKey("dimensions")) {
                raw = modelClient.complete(promptTemplates.compare(), userPrompt);
                parsed = tryParseJson(raw);
            }
        } finally {
            ModelCallContext.clear();
        }
        if (parsed != null && parsed.containsKey("dimensions")) {
            archiveCompareReport(userId, includedIds, titles, parsed);
            return new CompareResponse(includedIds, excluded, parsed, modelLabel(), "COMPLETED");
        }
        Map<String, Object> fallback = new LinkedHashMap<>();
        fallback.put("rawText", raw);
        fallback.put("notice", "模型输出不是合法结构化 JSON，已保留原文供人工查看");
        archiveCompareReport(userId, includedIds, titles, fallback);
        return new CompareResponse(includedIds, excluded, fallback, modelLabel(), "PARTIAL");
    }

    /**
     * 单篇分析归档失败不影响摘要任务本身：摘要已落库，报告可重新生成。
     */
    private void archiveSummaryReport(Paper paper, Long userId, Object content, String modelName) {
        try {
            reportService.saveAuto(userId, null, "PAPER_ANALYSIS",
                    "《" + safe(paper.getTitle()) + "》结构化分析",
                    List.of(paper.getId()), content, modelName);
        } catch (RuntimeException ex) {
            log.warn("分析报告自动归档失败 paperId={} cause={}", paper.getId(), ex.getMessage());
        }
    }

    private void archiveCompareReport(Long userId, List<Long> paperIds, Map<Long, String> titles,
                                      Object content) {
        try {
            String joined = paperIds.stream()
                    .map(id -> "《" + safe(titles.get(id)) + "》")
                    .reduce((left, right) -> left + "、" + right)
                    .orElse("多篇文献");
            reportService.saveAuto(userId, null, "PAPER_COMPARE",
                    "多文献比较：" + joined, paperIds, content, modelLabel());
        } catch (RuntimeException ex) {
            log.warn("比较报告自动归档失败 papers={} cause={}", paperIds, ex.getMessage());
        }
    }

    /**
     * 拼接文献上下文：带物理页标记的分块文本，控制总长度避免超出模型上下文。
     */
    private String buildPaperContext(Paper paper, int maxChars) {
        List<PaperChunk> chunks = paperChunkMapper.selectList(new LambdaQueryWrapper<PaperChunk>()
                .eq(PaperChunk::getPaperId, paper.getId())
                .eq(PaperChunk::getDeleted, 0L)
                .orderByAsc(PaperChunk::getChunkIndex)
                .last("LIMIT " + MAX_CHUNKS));
        StringBuilder builder = new StringBuilder();
        int lastPage = -1;
        for (PaperChunk chunk : chunks) {
            if (chunk.getPageNumber() != null && chunk.getPageNumber() != lastPage) {
                builder.append("\n[第").append(chunk.getPageNumber()).append("页]\n");
                lastPage = chunk.getPageNumber();
            }
            builder.append(chunk.getChunkText()).append('\n');
            if (builder.length() >= maxChars) {
                break;
            }
        }
        if (builder.length() > maxChars) {
            return builder.substring(0, maxChars);
        }
        return builder.toString();
    }

    /**
     * 供知识抽取复用的上下文构建入口。
     */
    public String contextForPaper(Long paperId, int maxChars) {
        Paper paper = paperMapper.selectById(paperId);
        if (paper == null || (paper.getDeleted() != null && paper.getDeleted() != 0L)) {
            return "";
        }
        return buildPaperContext(paper, maxChars);
    }

    private PaperSummary findLatest(Long paperId, String summaryType) {
        List<PaperSummary> rows = paperSummaryMapper.selectList(new LambdaQueryWrapper<PaperSummary>()
                .eq(PaperSummary::getPaperId, paperId)
                .eq(PaperSummary::getSummaryType, summaryType)
                .eq(PaperSummary::getDeleted, 0L)
                .orderByDesc(PaperSummary::getVersion)
                .last("LIMIT 1"));
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Long insertSummary(Long paperId, String summaryType, String contentJson,
                               String status, Long userId, String modelName,
                               Long modelProfileId) {
        PaperSummary latest = findLatest(paperId, summaryType);
        int nextVersion = latest == null || latest.getVersion() == null ? 1 : latest.getVersion() + 1;

        PaperSummary summary = new PaperSummary();
        summary.setPaperId(paperId);
        summary.setSummaryType(summaryType);
        summary.setContent(contentJson);
        summary.setModelName(modelName);
        summary.setModelProfileId(modelProfileId);
        summary.setVersion(nextVersion);
        summary.setStatus(status);
        summary.setCreatedBy(userId);
        paperSummaryMapper.insert(summary);
        return summary.getId();
    }

    /**
     * 从模型输出中提取 JSON 对象：容忍包裹 markdown 代码块或前后说明文字。
     */
    private Map<String, Object> tryParseJson(String raw) {
        if (raw == null) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        String json = raw.substring(start, end + 1);
        Map<?, ?> map = JsonUtils.fromJson(json, Map.class);
        if (map == null) {
            return null;
        }
        Map<String, Object> normalized = new LinkedHashMap<>();
        map.forEach((key, value) -> normalized.put(String.valueOf(key), value));
        return normalized;
    }

    private Object parseContent(String content) {
        Map<?, ?> map = JsonUtils.fromJson(content, Map.class);
        return map == null ? content : map;
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() > max ? value.substring(0, max) : value;
    }

    /**
     * 记录实际生效的模型标识：Mock 模式必须显式标注，避免演示时被误认为真实模型输出。
     */
    private String modelLabel() {
        return "mock".equalsIgnoreCase(modelProperties.getProvider())
                ? "mock(离线)" : modelProperties.getChatModel();
    }

    /** 摘要任务结果：状态用于任务提示，摘要编号用于回写 Agent 运行产物 */
    public record SummaryTaskResult(String status, Long summaryId) {
    }
}
