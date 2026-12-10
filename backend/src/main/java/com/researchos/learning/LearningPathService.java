package com.researchos.learning;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.graph.KnowledgeRelation;
import com.researchos.graph.mapper.KnowledgeRelationMapper;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.knowledge.mapper.KnowledgeItemMapper;
import com.researchos.learning.dto.LearningPathResponse;
import com.researchos.learning.dto.LearningPathStep;
import com.researchos.model.ModelClient;
import com.researchos.model.ModelProperties;
import com.researchos.model.PromptTemplates;
import com.researchos.project.ProjectAccessGuard;
import com.researchos.quota.QuotaService;
import com.researchos.report.AnalysisReport;
import com.researchos.report.AnalysisReportService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 学习与探索路径：以项目已审核知识及关系为约束，生成有序学习步骤。
 * 模型只能引用输入中的 knowledgeId，越界节点直接丢弃；结果自动归档为报告。
 */
@Service
public class LearningPathService {

    private static final Logger log = LoggerFactory.getLogger(LearningPathService.class);
    private static final int KNOWLEDGE_LIMIT = 40;
    private static final int RELATION_LIMIT = 80;
    private static final int MAX_STEPS = 10;
    private static final int CONTENT_PREVIEW = 160;

    private final KnowledgeItemMapper knowledgeItemMapper;
    private final KnowledgeRelationMapper relationMapper;
    private final ProjectAccessGuard accessGuard;
    private final ModelClient modelClient;
    private final PromptTemplates promptTemplates;
    private final ModelProperties modelProperties;
    private final QuotaService quotaService;
    private final AnalysisReportService reportService;

    public LearningPathService(KnowledgeItemMapper knowledgeItemMapper,
                               KnowledgeRelationMapper relationMapper,
                               ProjectAccessGuard accessGuard, ModelClient modelClient,
                               PromptTemplates promptTemplates, ModelProperties modelProperties,
                               QuotaService quotaService, AnalysisReportService reportService) {
        this.knowledgeItemMapper = knowledgeItemMapper;
        this.relationMapper = relationMapper;
        this.accessGuard = accessGuard;
        this.modelClient = modelClient;
        this.promptTemplates = promptTemplates;
        this.modelProperties = modelProperties;
        this.quotaService = quotaService;
        this.reportService = reportService;
    }

    public LearningPathResponse generate(Long projectId, Long userId, String roleCode) {
        accessGuard.require(projectId, userId, roleCode);
        List<KnowledgeItem> knowledge = knowledgeItemMapper.selectList(new LambdaQueryWrapper<KnowledgeItem>()
                .eq(KnowledgeItem::getProjectId, projectId)
                .eq(KnowledgeItem::getDeleted, 0L)
                .eq(KnowledgeItem::getReviewStatus, "APPROVED")
                .orderByAsc(KnowledgeItem::getId)
                .last("LIMIT " + KNOWLEDGE_LIMIT));
        if (knowledge.size() < 2) {
            throw new BusinessException(ResultCode.BUSINESS_RULE_VIOLATION,
                    "项目已审核知识不足 2 条，请先审核知识后再生成学习路径");
        }
        Map<Long, KnowledgeItem> items = new LinkedHashMap<>();
        knowledge.forEach(item -> items.put(item.getId(), item));
        List<KnowledgeRelation> relations = relationMapper.selectList(
                new LambdaQueryWrapper<KnowledgeRelation>()
                        .eq(KnowledgeRelation::getProjectId, projectId)
                        .eq(KnowledgeRelation::getDeleted, 0L)
                        .eq(KnowledgeRelation::getReviewStatus, "APPROVED")
                        .orderByAsc(KnowledgeRelation::getId)
                        .last("LIMIT " + RELATION_LIMIT));

        quotaService.consume(userId, "LEARNING_PATH", 2, "学习路径生成");
        String raw;
        try {
            raw = modelClient.complete(promptTemplates.learningPath(),
                    buildPrompt(items, relations));
        } catch (RuntimeException ex) {
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED, "模型调用失败，请稍后重试");
        }
        return parseAndArchive(projectId, userId, items, raw);
    }

    private String buildPrompt(Map<Long, KnowledgeItem> items, List<KnowledgeRelation> relations) {
        StringBuilder prompt = new StringBuilder("项目已审核知识节点：\n");
        items.values().forEach(item -> prompt.append("- knowledgeId=").append(item.getId())
                .append(" | 标题=").append(safe(item.getTitle()))
                .append(" | 类型=").append(safe(item.getKnowledgeType()))
                .append(" | 摘要=").append(truncate(safe(item.getContent()).replaceAll("\\s+", " "),
                        CONTENT_PREVIEW))
                .append('\n'));
        prompt.append("\n知识关系：\n");
        if (relations.isEmpty()) {
            prompt.append("（暂无已审核关系，可按知识类型自行组织顺序）\n");
        }
        relations.forEach(relation -> prompt.append("- ").append(relation.getSourceKnowledgeId())
                .append(" -> ").append(relation.getTargetKnowledgeId())
                .append(" | 类型=").append(safe(relation.getRelationType()))
                .append(" | 说明=").append(truncate(relation.getLabel() == null
                        ? safe(relation.getDescription()) : relation.getLabel(), 120))
                .append('\n'));
        prompt.append("\n请按前述 JSON 约定输出学习路径。");
        return prompt.toString();
    }

    private LearningPathResponse parseAndArchive(Long projectId, Long userId,
                                                 Map<Long, KnowledgeItem> items, String raw) {
        Map<?, ?> parsed = parseJson(raw);
        if (parsed == null || !(parsed.get("steps") instanceof List<?> list)) {
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED,
                    "模型未返回有效的学习路径，请稍后重试");
        }
        String goal = truncate(stringValue(parsed.get("goal")), 200);
        if (goal == null) {
            goal = "围绕项目知识图谱的学习路径";
        }
        List<LearningPathStep> steps = new ArrayList<>();
        for (Object element : list) {
            if (!(element instanceof Map<?, ?> node)) {
                continue;
            }
            Long knowledgeId = toLong(node.get("knowledgeId"));
            KnowledgeItem item = knowledgeId == null ? null : items.get(knowledgeId);
            if (item == null) {
                continue;
            }
            String title = stringValue(node.get("title"));
            steps.add(new LearningPathStep(knowledgeId,
                    truncate(title == null ? item.getTitle() : title, 255),
                    truncate(stringValue(node.get("reason")), 400),
                    truncate(stringValue(node.get("action")), 200)));
            if (steps.size() >= MAX_STEPS) {
                break;
            }
        }
        if (steps.isEmpty()) {
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED,
                    "模型未返回有效的学习步骤，请稍后重试");
        }
        String suggestion = truncate(stringValue(parsed.get("suggestion")), 1000);

        Map<String, Object> content = new LinkedHashMap<>();
        content.put("goal", goal);
        content.put("steps", steps);
        content.put("suggestion", suggestion);
        List<Long> stepIds = steps.stream().map(LearningPathStep::knowledgeId).distinct().toList();
        AnalysisReport report = reportService.saveAuto(userId, projectId, "LEARNING_PATH",
                "学习路径：" + truncate(goal, 80), stepIds, content, modelLabel());
        log.info("学习路径生成完成 projectId={} steps={} reportId={}", projectId, steps.size(),
                report.getId());
        return new LearningPathResponse(report.getId(), goal, steps, suggestion, modelLabel());
    }

    private Map<?, ?> parseJson(String raw) {
        if (raw == null) {
            return null;
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        return JsonUtils.fromJson(raw.substring(start, end + 1), Map.class);
    }

    private Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() > max ? value.substring(0, max) : value;
    }

    private String modelLabel() {
        return "mock".equalsIgnoreCase(modelProperties.getProvider())
                ? "mock(离线)" : modelProperties.getChatModel();
    }
}
