package com.researchos.literature;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.researchos.audit.AuditService;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.JsonUtils;
import com.researchos.literature.dto.CitationIntentCorrectRequest;
import com.researchos.literature.dto.CitationIntentHistoryResponse;
import com.researchos.literature.dto.CitationIntentResult;
import com.researchos.literature.dto.PaperReferenceResponse;
import com.researchos.literature.mapper.PaperPageMapper;
import com.researchos.literature.mapper.PaperReferenceAnalysisHistoryMapper;
import com.researchos.literature.mapper.PaperReferenceMapper;
import com.researchos.model.ModelClient;
import com.researchos.model.PromptTemplates;
import com.researchos.quota.QuotaService;
import com.researchos.user.SysUser;
import com.researchos.user.mapper.SysUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 引用意图语义分析：把"本文引用了哪些文献"升级为"为什么引用、以什么关系引用"。
 * 模型只能分析本次传入的 referenceId，越界结果丢弃；分析结果标注为 AI 归纳并保留证据页码。
 */
@Service
public class CitationIntentService {

    private static final Logger log = LoggerFactory.getLogger(CitationIntentService.class);
    private static final Set<String> INTENTS = Set.of("BACKGROUND", "PROBLEM", "METHOD", "COMPARISON",
            "DATASET", "SUPPORT", "CRITIQUE");
    private static final Set<String> RELATIONS = Set.of("BUILDS_ON", "EXTENDS", "IMPROVES", "USES",
            "VALIDATES", "CONTRASTS", "CRITIQUES", "NO_CLEAR_RELATION");
    private static final int MAX_ANALYZE = 20;
    private static final int MAX_CONTEXT_CHARS = 9000;
    private static final int MAX_PAGE_COUNT = 12;

    private final PaperService paperService;
    private final PaperPageMapper pageMapper;
    private final PaperReferenceMapper referenceMapper;
    private final PaperReferenceAnalysisHistoryMapper historyMapper;
    private final PaperEnhancementService enhancementService;
    private final SysUserMapper userMapper;
    private final ModelClient modelClient;
    private final PromptTemplates promptTemplates;
    private final QuotaService quotaService;
    private final AuditService auditService;

    public CitationIntentService(PaperService paperService, PaperPageMapper pageMapper,
                                 PaperReferenceMapper referenceMapper,
                                 PaperReferenceAnalysisHistoryMapper historyMapper,
                                 PaperEnhancementService enhancementService,
                                 SysUserMapper userMapper, ModelClient modelClient,
                                 PromptTemplates promptTemplates, QuotaService quotaService,
                                 AuditService auditService) {
        this.paperService = paperService;
        this.pageMapper = pageMapper;
        this.referenceMapper = referenceMapper;
        this.historyMapper = historyMapper;
        this.enhancementService = enhancementService;
        this.userMapper = userMapper;
        this.modelClient = modelClient;
        this.promptTemplates = promptTemplates;
        this.quotaService = quotaService;
        this.auditService = auditService;
    }

    @Transactional(rollbackFor = Exception.class)
    public CitationIntentResult analyze(Long paperId, Long userId, String roleCode) {
        Paper paper = paperService.requireAccessible(paperId, userId, roleCode);
        List<PaperReference> pending = referenceMapper.selectList(new LambdaQueryWrapper<PaperReference>()
                .eq(PaperReference::getPaperId, paperId)
                .eq(PaperReference::getDeleted, 0L)
                .and(wrapper -> wrapper.eq(PaperReference::getAnalysisStatus, "PENDING")
                        .or().isNull(PaperReference::getAnalysisStatus))
                .orderByAsc(PaperReference::getId)
                .last("LIMIT " + MAX_ANALYZE));
        if (pending.isEmpty()) {
            return new CitationIntentResult(0, 0, "没有待分析的引用记录");
        }
        Map<Long, PaperReference> pendingById = new LinkedHashMap<>();
        pending.forEach(reference -> pendingById.put(reference.getId(), reference));

        quotaService.consume(userId, "CITATION_INTENT_ANALYZE", 1, "引用目的分析");
        String raw;
        try {
            raw = modelClient.complete(promptTemplates.citationIntent(),
                    buildPrompt(paper, pending));
        } catch (BusinessException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED, "模型调用失败，请稍后重试");
        }
        int analyzed = applyAnalysis(userId, raw, pendingById, paper);
        if (analyzed == 0) {
            throw new BusinessException(ResultCode.MODEL_CALL_FAILED,
                    "模型未返回有效的引用意图分析，请稍后重试");
        }
        long remaining = referenceMapper.selectCount(new LambdaQueryWrapper<PaperReference>()
                .eq(PaperReference::getPaperId, paperId)
                .eq(PaperReference::getDeleted, 0L)
                .and(wrapper -> wrapper.eq(PaperReference::getAnalysisStatus, "PENDING")
                        .or().isNull(PaperReference::getAnalysisStatus)));
        auditService.record(userId, "CITATION_INTENT_ANALYZE", "PAPER", paperId,
                Map.of("analyzed", analyzed, "remaining", remaining));
        log.info("引用意图分析完成 paperId={} analyzed={} remaining={}", paperId, analyzed, remaining);
        return new CitationIntentResult(analyzed, (int) remaining,
                remaining > 0 ? "已完成本批分析，可再次分析剩余引用" : "全部引用已完成分析");
    }

    /**
     * 人工纠错：覆盖 AI 结果并标记为 CORRECTED，同时记录修改前后快照。
     * 纠错后的记录不再进入自动分析队列（队列只取 PENDING）。
     */
    @Transactional(rollbackFor = Exception.class)
    public PaperReferenceResponse correct(Long paperId, Long referenceId, Long userId, String roleCode,
                                          CitationIntentCorrectRequest request) {
        Paper paper = paperService.requireAccessible(paperId, userId, roleCode);
        PaperReference reference = requireReference(paperId, referenceId);
        if (request == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请提供纠错内容");
        }
        String intent = normalizeEnum(request.citationIntent(), INTENTS);
        if (intent == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "请选择有效的引用意图");
        }
        String relation = null;
        if (request.relationType() != null && !request.relationType().isBlank()) {
            String normalized = normalizeEnum(request.relationType(), RELATIONS);
            if (normalized == null) {
                throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的引用关系");
            }
            relation = "NO_CLEAR_RELATION".equals(normalized) ? null : normalized;
        }
        Integer evidencePage = request.evidencePage();
        if (evidencePage != null && (evidencePage < 1
                || (paper.getPageCount() != null && evidencePage > paper.getPageCount()))) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "证据页码超出文献范围");
        }
        Map<String, Object> before = analysisSnapshot(reference);

        PaperReference patch = new PaperReference();
        patch.setId(referenceId);
        patch.setCitationIntent(intent);
        patch.setRelationType(relation);
        patch.setAnalysisText(truncate(trimToNull(request.analysisText()), 2000));
        patch.setEvidencePage(evidencePage);
        patch.setEvidenceText(truncate(trimToNull(request.evidenceText()), 2000));
        patch.setConfidence(clampConfidence(request.confidence()));
        patch.setAnalysisStatus("CORRECTED");
        patch.setCorrectedFlag(1);
        patch.setCorrectedBy(userId);
        patch.setCorrectedAt(LocalDateTime.now());
        patch.setCorrectionNote(truncate(trimToNull(request.note()), 500));
        referenceMapper.updateById(patch);
        PaperReference updated = referenceMapper.selectById(referenceId);

        PaperReferenceAnalysisHistory history = new PaperReferenceAnalysisHistory();
        history.setPaperId(paperId);
        history.setReferenceId(referenceId);
        history.setBeforeJson(JsonUtils.toJson(before));
        history.setAfterJson(JsonUtils.toJson(analysisSnapshot(updated)));
        history.setNote(patch.getCorrectionNote());
        history.setOperatorId(userId);
        historyMapper.insert(history);

        auditService.record(userId, "CITATION_INTENT_CORRECT", "PAPER_REFERENCE", referenceId,
                Map.of("paperId", paperId, "intent", intent));
        return enhancementService.toReferenceResponse(updated);
    }

    public List<CitationIntentHistoryResponse> history(Long paperId, Long referenceId, Long userId,
                                                       String roleCode) {
        paperService.requireAccessible(paperId, userId, roleCode);
        requireReference(paperId, referenceId);
        List<PaperReferenceAnalysisHistory> rows = historyMapper.selectList(
                new LambdaQueryWrapper<PaperReferenceAnalysisHistory>()
                        .eq(PaperReferenceAnalysisHistory::getReferenceId, referenceId)
                        .orderByDesc(PaperReferenceAnalysisHistory::getId));
        Map<Long, String> names = new HashMap<>();
        if (!rows.isEmpty()) {
            List<Long> operatorIds = rows.stream().map(PaperReferenceAnalysisHistory::getOperatorId)
                    .filter(java.util.Objects::nonNull).distinct().toList();
            if (!operatorIds.isEmpty()) {
                userMapper.selectList(new LambdaQueryWrapper<SysUser>().in(SysUser::getId, operatorIds))
                        .forEach(user -> names.put(user.getId(), user.getDisplayName()));
            }
        }
        return rows.stream()
                .map(row -> new CitationIntentHistoryResponse(row.getId(),
                        toMap(row.getBeforeJson()), toMap(row.getAfterJson()), row.getNote(),
                        row.getOperatorId(), names.getOrDefault(row.getOperatorId(), "未知用户"),
                        row.getCreatedAt()))
                .toList();
    }

    private PaperReference requireReference(Long paperId, Long referenceId) {
        PaperReference reference = referenceMapper.selectById(referenceId);
        if (reference == null || !paperId.equals(reference.getPaperId())
                || (reference.getDeleted() != null && reference.getDeleted() != 0L)) {
            throw new BusinessException(ResultCode.NOT_FOUND, "引用记录不存在或已删除");
        }
        return reference;
    }

    /** 纠错历史只比较语义字段，避免把引用元数据写进快照 */
    private Map<String, Object> analysisSnapshot(PaperReference reference) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("citationIntent", reference.getCitationIntent());
        snapshot.put("relationType", reference.getRelationType());
        snapshot.put("analysisText", reference.getAnalysisText());
        snapshot.put("evidencePage", reference.getEvidencePage());
        snapshot.put("evidenceText", reference.getEvidenceText());
        snapshot.put("confidence", reference.getConfidence());
        snapshot.put("analysisStatus", reference.getAnalysisStatus());
        return snapshot;
    }

    private Map<String, Object> toMap(String json) {
        Map<?, ?> parsed = JsonUtils.fromJson(json, Map.class);
        if (parsed == null) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        parsed.forEach((key, value) -> result.put(String.valueOf(key), value));
        return result;
    }

    private BigDecimal clampConfidence(BigDecimal value) {
        if (value == null) {
            return null;
        }
        double raw = Math.max(0d, Math.min(1d, value.doubleValue()));
        return BigDecimal.valueOf(raw).setScale(2, RoundingMode.HALF_UP);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String buildPrompt(Paper paper, List<PaperReference> references) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("文献标题：").append(safe(paper.getTitle())).append('\n');
        prompt.append("摘要：").append(truncate(safe(paper.getAbstractText()), 1200)).append('\n');
        prompt.append("正文片段：\n");
        List<PaperPage> pages = pageMapper.selectList(new LambdaQueryWrapper<PaperPage>()
                .eq(PaperPage::getPaperId, paper.getId())
                .eq(PaperPage::getDeleted, 0L)
                .orderByAsc(PaperPage::getPageNumber)
                .last("LIMIT " + MAX_PAGE_COUNT));
        int length = 0;
        for (PaperPage page : pages) {
            String text = page.getPageText();
            if (text == null || text.isBlank()) {
                continue;
            }
            String block = "\n[第" + page.getPageNumber() + "页]\n" + truncate(text, 1500);
            if (length + block.length() > MAX_CONTEXT_CHARS) {
                break;
            }
            prompt.append(block);
            length += block.length();
        }
        prompt.append("\n\n参考文献条目：\n");
        for (PaperReference reference : references) {
            prompt.append("- referenceId=").append(reference.getId())
                    .append(" | 标题=").append(safe(reference.getCitedTitle()))
                    .append(" | DOI=").append(safe(reference.getCitedDoi()))
                    .append(" | 年份=").append(reference.getCitedYear() == null ? "" : reference.getCitedYear())
                    .append(" | 原文=").append(truncate(safe(reference.getRawText()), 300))
                    .append('\n');
        }
        prompt.append("\n请按前述 JSON 约定分析这些参考文献的引用目的。");
        return prompt.toString();
    }

    private int applyAnalysis(Long userId, String raw, Map<Long, PaperReference> pendingById,
                              Paper paper) {
        Map<?, ?> parsed = parseJson(raw);
        if (parsed == null || !(parsed.get("citations") instanceof List<?> list)) {
            return 0;
        }
        Integer pageCount = paper.getPageCount();
        int analyzed = 0;
        for (Object element : list) {
            if (!(element instanceof Map<?, ?> node)) {
                continue;
            }
            Long referenceId = toLong(node.get("referenceId"));
            PaperReference reference = referenceId == null ? null : pendingById.get(referenceId);
            if (reference == null) {
                continue;
            }
            String intent = normalizeEnum(stringValue(node.get("intent")), INTENTS);
            if (intent == null) {
                continue;
            }
            BigDecimal confidence = toConfidence(node.get("confidence"));
            // 提示词要求引用意图无法确认（低于 0.5）的条目不要输出，这里做入库兜底
            if (confidence != null && confidence.compareTo(BigDecimal.valueOf(0.5)) < 0) {
                continue;
            }
            String analysisText = truncate(stringValue(node.get("analysisText")), 2000);
            if (analysisText == null) {
                analysisText = "AI 归纳：该引用与本文研究主题相关，具体目的需结合原文核验。";
            }
            Integer evidencePage = toInteger(node.get("evidencePage"));
            if (evidencePage != null && (evidencePage < 1
                    || (pageCount != null && evidencePage > pageCount))) {
                evidencePage = null;
            }
            PaperReference patch = new PaperReference();
            patch.setId(reference.getId());
            patch.setCitationIntent(intent);
            patch.setRelationType(normalizeRelation(stringValue(node.get("relation"))));
            patch.setAnalysisText(analysisText);
            patch.setEvidencePage(evidencePage);
            patch.setEvidenceText(truncate(stringValue(node.get("evidenceText")), 2000));
            patch.setConfidence(confidence);
            patch.setAnalysisStatus("ANALYZED");
            patch.setAnalyzedAt(LocalDateTime.now());
            patch.setAnalyzedBy(userId);
            referenceMapper.updateById(patch);
            analyzed++;
        }
        return analyzed;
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

    private String normalizeEnum(String value, Set<String> allowed) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String upper = value.trim().toUpperCase(Locale.ROOT);
        return allowed.contains(upper) ? upper : null;
    }

    /** NO_CLEAR_RELATION 表示无法确认关系，落库时按“无关系”处理，避免前端展示无效标签 */
    private String normalizeRelation(String value) {
        String relation = normalizeEnum(value, RELATIONS);
        return "NO_CLEAR_RELATION".equals(relation) ? null : relation;
    }

    private BigDecimal toConfidence(Object value) {
        if (value instanceof Number number) {
            double raw = Math.max(0d, Math.min(1d, number.doubleValue()));
            return BigDecimal.valueOf(raw).setScale(2, RoundingMode.HALF_UP);
        }
        return null;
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

    private Integer toInteger(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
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
}
