package com.researchos.memory.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.researchos.annotation.PaperAnnotation;
import com.researchos.annotation.mapper.PaperAnnotationMapper;
import com.researchos.memory.dto.MemoryInjection;
import com.researchos.memory.mapper.UserMemoryMapper;
import com.researchos.memory.model.UserMemory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 个人记忆上下文装配：按任务类型与项目过滤、按类型权重与优先级排序、预算截断后生成注入块。
 * 注入内容只影响表达与工作习惯，不进入证据包、不参与引用、不改变断言类型；
 * 使用后累加使用次数并追加 USE 反馈记录。
 * 批注作为参考信号单独装配：只取本人、最多 5 条、截断 120 字，并标记为非科研证据。
 */
@Service
public class MemoryContextService {

    private static final Logger log = LoggerFactory.getLogger(MemoryContextService.class);

    /** 最多注入 8 条，每条截断 120 字，总预算约 400 token（800 字） */
    static final int MAX_ITEMS = 8;
    static final int MAX_CHARS = 800;
    static final int MAX_ITEM_CHARS = 120;
    static final int MAX_ANNOTATIONS = 5;
    static final int MAX_ANNOTATION_CHARS = 120;

    static final String MEMORY_HEADER =
            "个人记忆（仅影响表达方式与工作习惯，不得作为科研事实、论文证据或引用依据）：";
    static final String ANNOTATION_HEADER = "个人阅读批注（非科研证据，仅作上下文参考）：";

    private static final Set<String> ALL_TYPES = Set.of(
            "ANSWER_PREFERENCE", "RESEARCH_PREFERENCE", "BEHAVIOR_RULE", "PROJECT_CONTEXT");
    private static final Set<String> PREFERENCE_TYPES = Set.of(
            "ANSWER_PREFERENCE", "RESEARCH_PREFERENCE");
    private static final Set<String> EXPRESSION_TYPES = Set.of("ANSWER_PREFERENCE");
    private static final Set<String> DOCUMENT_ACTION_TYPES = Set.of(
            "SUMMARIZE", "SELECTION_ASK", "COLLECT_LINKS", "LITERATURE_ANALYSIS", "COMPARE", "EXPLAIN");

    private static final Map<String, Integer> TYPE_WEIGHTS = Map.of(
            "PROJECT_CONTEXT", 100,
            "BEHAVIOR_RULE", 80,
            "RESEARCH_PREFERENCE", 60,
            "ANSWER_PREFERENCE", 40);
    private static final Map<String, String> TYPE_LABELS = Map.of(
            "PROJECT_CONTEXT", "项目上下文",
            "BEHAVIOR_RULE", "行为规则",
            "RESEARCH_PREFERENCE", "科研偏好",
            "ANSWER_PREFERENCE", "回答偏好");

    private final UserMemoryMapper memoryMapper;
    private final PersonalMemoryService personalMemoryService;
    private final PaperAnnotationMapper annotationMapper;

    public MemoryContextService(UserMemoryMapper memoryMapper,
                                PersonalMemoryService personalMemoryService,
                                PaperAnnotationMapper annotationMapper) {
        this.memoryMapper = memoryMapper;
        this.personalMemoryService = personalMemoryService;
        this.annotationMapper = annotationMapper;
    }

    /**
     * 装配当前任务可用的个人记忆：过滤本人 ACTIVE 且与项目匹配的记忆，按任务策略选择并截断，
     * 返回注入块与使用过的记忆 ID 列表；无可用记忆时返回空结果。
     */
    public MemoryInjection assemble(Long userId, Long projectId, String taskType) {
        if (userId == null) {
            return MemoryInjection.EMPTY;
        }
        try {
            List<UserMemory> candidates = loadActive(userId, projectId);
            List<UserMemory> selected = selectForTask(candidates, taskType, projectId);
            if (selected.isEmpty()) {
                return MemoryInjection.EMPTY;
            }
            String block = buildBlock(selected);
            recordUsage(userId, selected, taskType);
            List<Long> ids = selected.stream().map(UserMemory::getId).toList();
            return new MemoryInjection(block, ids);
        } catch (RuntimeException ex) {
            // 记忆装配失败不影响主流程，降级为不注入记忆
            log.warn("记忆装配失败 userId={} taskType={} cause={}", userId, taskType, ex.getMessage());
            return MemoryInjection.EMPTY;
        }
    }

    /**
     * 文献范围问答与选区提问的个人批注参考块：只取当前用户在当前文献下的批注，
     * 最多 5 条，quote/comment 各截断 120 字，加载失败不影响主流程。
     */
    public String annotationBlock(Long userId, Long paperId) {
        if (userId == null || paperId == null) {
            return "";
        }
        try {
            List<PaperAnnotation> rows = annotationMapper.selectList(
                    new LambdaQueryWrapper<PaperAnnotation>()
                            .eq(PaperAnnotation::getPaperId, paperId)
                            .eq(PaperAnnotation::getUserId, userId)
                            .eq(PaperAnnotation::getDeleted, 0L)
                            .orderByAsc(PaperAnnotation::getPageNumber)
                            .orderByAsc(PaperAnnotation::getId)
                            .last("LIMIT " + MAX_ANNOTATIONS));
            return buildAnnotationBlock(rows);
        } catch (RuntimeException ex) {
            log.warn("个人批注上下文加载失败 userId={} paperId={} cause={}", userId, paperId,
                    ex.getMessage());
            return "";
        }
    }

    /** 过滤：本人、已生效、未删除，且项目为空或等于当前项目（跨项目记忆不参与装配） */
    private List<UserMemory> loadActive(Long userId, Long projectId) {
        LambdaQueryWrapper<UserMemory> wrapper = new LambdaQueryWrapper<UserMemory>()
                .eq(UserMemory::getUserId, userId)
                .eq(UserMemory::getStatus, "ACTIVE")
                .eq(UserMemory::getDeleted, 0L);
        if (projectId == null) {
            wrapper.isNull(UserMemory::getProjectId);
        } else {
            wrapper.and(scope -> scope.isNull(UserMemory::getProjectId)
                    .or().eq(UserMemory::getProjectId, projectId));
        }
        return memoryMapper.selectList(wrapper);
    }

    /**
     * 纯规则选择：任务类型策略 → 项目与作用范围过滤 → 优先级排序 → 相似去重 → 预算截断。
     * 超出预算时按优先级丢弃后续条目，保证高优先级记忆优先注入。
     */
    static List<UserMemory> selectForTask(List<UserMemory> candidates, String taskType,
                                          Long projectId) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        Set<String> allowed = allowedTypes(taskType);
        List<UserMemory> eligible = new ArrayList<>();
        for (UserMemory memory : candidates) {
            if (memory == null || !allowed.contains(memory.getMemoryType())) {
                continue;
            }
            // 绑定项目的记忆只允许在当前项目使用，防止跨项目污染
            if (memory.getProjectId() != null && !memory.getProjectId().equals(projectId)) {
                continue;
            }
            String scope = memory.getScope() == null ? "GLOBAL" : memory.getScope();
            if ("PROJECT".equals(scope)
                    && (projectId == null || !projectId.equals(memory.getProjectId()))) {
                continue;
            }
            if ("TASK_TYPE".equals(scope) && (taskType == null || memory.getTaskType() == null
                    || !memory.getTaskType().equalsIgnoreCase(taskType))) {
                continue;
            }
            eligible.add(memory);
        }
        eligible.sort(comparator());

        List<UserMemory> selected = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        int chars = 0;
        for (UserMemory memory : eligible) {
            if (selected.size() >= MAX_ITEMS) {
                break;
            }
            String normalized = normalize(memory.getContent());
            if (normalized.isEmpty() || isSimilar(normalized, seen)) {
                continue;
            }
            String content = truncate(safe(memory.getContent()), MAX_ITEM_CHARS);
            int lineChars = lineFor(memory.getMemoryType(), content).length() + 1;
            if (!selected.isEmpty() && chars + lineChars > MAX_CHARS) {
                break;
            }
            selected.add(memory);
            seen.add(normalized);
            chars += lineChars;
        }
        return selected;
    }

    static String buildBlock(List<UserMemory> selected) {
        if (selected == null || selected.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder(MEMORY_HEADER);
        for (UserMemory memory : selected) {
            String content = truncate(safe(memory.getContent()), MAX_ITEM_CHARS);
            builder.append('\n').append(lineFor(memory.getMemoryType(), content));
        }
        return builder.toString();
    }

    static String buildAnnotationBlock(List<PaperAnnotation> rows) {
        if (rows == null || rows.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder(ANNOTATION_HEADER);
        int count = 0;
        for (PaperAnnotation row : rows) {
            if (count >= MAX_ANNOTATIONS) {
                break;
            }
            String quote = truncate(safe(row.getQuote()), MAX_ANNOTATION_CHARS);
            String comment = truncate(safe(row.getComment()), MAX_ANNOTATION_CHARS);
            if (quote.isEmpty() && comment.isEmpty()) {
                continue;
            }
            builder.append("\n- 第").append(row.getPageNumber() == null ? 0 : row.getPageNumber())
                    .append("页");
            if (!quote.isEmpty()) {
                builder.append("「").append(quote).append("」");
            }
            if (!comment.isEmpty()) {
                builder.append("：").append(comment);
            }
            count++;
        }
        return count == 0 ? "" : builder.toString();
    }

    /** 注入边界：Agent 问答注入全部类型；文档动作只注入回答与科研偏好；翻译只注入表达偏好 */
    static Set<String> allowedTypes(String taskType) {
        if (taskType == null || taskType.isBlank()) {
            return ALL_TYPES;
        }
        String normalized = taskType.trim().toUpperCase(Locale.ROOT);
        if ("TRANSLATE".equals(normalized)) {
            return EXPRESSION_TYPES;
        }
        if (DOCUMENT_ACTION_TYPES.contains(normalized)) {
            return PREFERENCE_TYPES;
        }
        return ALL_TYPES;
    }

    private static Comparator<UserMemory> comparator() {
        return Comparator
                .comparingInt((UserMemory memory) -> -TYPE_WEIGHTS.getOrDefault(memory.getMemoryType(), 0))
                .thenComparingInt(memory -> -(memory.getPriority() == null ? 50 : memory.getPriority()))
                .thenComparing((UserMemory memory) -> memory.getLastUsedAt() == null
                        ? LocalDateTime.MIN : memory.getLastUsedAt(), Comparator.reverseOrder())
                .thenComparingLong(memory -> -(memory.getId() == null ? 0L : memory.getId()));
    }

    private static boolean isSimilar(String normalized, List<String> seen) {
        for (String existing : seen) {
            if (existing.equals(normalized)) {
                return true;
            }
            String shorter = existing.length() <= normalized.length() ? existing : normalized;
            String longer = existing.length() <= normalized.length() ? normalized : existing;
            if (shorter.length() >= 4 && longer.contains(shorter)) {
                return true;
            }
        }
        return false;
    }

    /** 使用记录：累加使用次数与最近使用时间，并追加 USE 反馈，失败不阻断回答 */
    private void recordUsage(Long userId, List<UserMemory> selected, String taskType) {
        try {
            LocalDateTime now = LocalDateTime.now();
            String note = taskType == null || taskType.isBlank() ? "QA" : taskType;
            for (UserMemory memory : selected) {
                memoryMapper.update(null, new LambdaUpdateWrapper<UserMemory>()
                        .eq(UserMemory::getId, memory.getId())
                        .eq(UserMemory::getUserId, userId)
                        .setSql("use_count = use_count + 1")
                        .set(UserMemory::getLastUsedAt, now));
                personalMemoryService.recordFeedback(userId, memory.getId(), null, "USE",
                        null, memory.getContent(), note);
            }
        } catch (RuntimeException ex) {
            log.warn("记忆使用记录失败 userId={} cause={}", userId, ex.getMessage());
        }
    }

    private static String lineFor(String memoryType, String content) {
        return "- [" + TYPE_LABELS.getOrDefault(memoryType, "个人偏好") + "] " + content;
    }

    private static String normalize(String content) {
        return safe(content).replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
