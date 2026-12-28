package com.researchos.agent.tool;

import com.researchos.agent.evidence.EvidenceItem;
import com.researchos.knowledge.KnowledgeItem;
import com.researchos.literature.Paper;
import com.researchos.retrieval.dto.RetrievalItem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 工具执行上下文：一次 run 内共享，工具可把检索结果、知识与图谱证据回填给编排器，
 * 避免同一份数据在一次执行中重复查询。
 */
public class ToolContext {

    private static final int MAX_KNOWLEDGE = 20;
    private static final int MAX_EVIDENCE = 80;

    private final Long runId;
    private final Long projectId;
    /** 独立论文会话（未归属项目）时绑定的文献编号，用于放开单篇文献工具访问 */
    private final Long paperId;
    private final Long userId;
    private final String roleCode;
    private final String query;
    private List<RetrievalItem> retrievalItems = List.of();
    private String retrievalContext = "";
    private List<Paper> papers = List.of();
    /** 本轮输入框附加/会话聚焦的论文编号，检索与工具规划优先围绕这些论文 */
    private List<Long> contextPaperIds = List.of();
    private List<KnowledgeItem> knowledgeItems = List.of();
    private List<EvidenceItem> evidenceItems = List.of();
    /** 全局对话（未绑定项目/论文）时当前用户可访问数据的概览文本，供回答数量/清单类问题 */
    private String userOverview = "";
    private boolean toolBudgetExhausted;

    public ToolContext(Long runId, Long projectId, Long userId, String roleCode, String query) {
        this(runId, projectId, null, userId, roleCode, query);
    }

    public ToolContext(Long runId, Long projectId, Long paperId, Long userId, String roleCode,
                       String query) {
        this.runId = runId;
        this.projectId = projectId;
        this.paperId = paperId;
        this.userId = userId;
        this.roleCode = roleCode;
        this.query = query;
    }

    public Long getRunId() {
        return runId;
    }

    public Long getProjectId() {
        return projectId;
    }

    public Long getPaperId() {
        return paperId;
    }

    public Long getUserId() {
        return userId;
    }

    public String getRoleCode() {
        return roleCode;
    }

    public String getQuery() {
        return query;
    }

    public List<RetrievalItem> getRetrievalItems() {
        return retrievalItems;
    }

    public void setRetrievalItems(List<RetrievalItem> retrievalItems) {
        this.retrievalItems = retrievalItems == null ? List.of() : retrievalItems;
    }

    public String getRetrievalContext() {
        return retrievalContext;
    }

    public void setRetrievalContext(String retrievalContext) {
        this.retrievalContext = retrievalContext == null ? "" : retrievalContext;
    }

    public List<Paper> getPapers() {
        return papers;
    }

    public void setPapers(List<Paper> papers) {
        this.papers = papers == null ? List.of() : papers;
    }

    public List<Long> getContextPaperIds() {
        return contextPaperIds;
    }

    public void setContextPaperIds(List<Long> contextPaperIds) {
        this.contextPaperIds = contextPaperIds == null ? List.of() : contextPaperIds;
    }

    public List<KnowledgeItem> getKnowledgeItems() {
        return knowledgeItems;
    }

    /** 合并工具命中的知识条目，按 ID 去重并限制总量 */
    public void addKnowledgeItems(List<KnowledgeItem> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        LinkedHashMap<Long, KnowledgeItem> merged = new LinkedHashMap<>();
        knowledgeItems.forEach(item -> merged.put(item.getId(), item));
        for (KnowledgeItem item : items) {
            if (item != null && item.getId() != null) {
                merged.putIfAbsent(item.getId(), item);
            }
        }
        knowledgeItems = merged.values().stream().limit(MAX_KNOWLEDGE).toList();
    }

    public List<EvidenceItem> getEvidenceItems() {
        return evidenceItems;
    }

    /** 追加图谱与关系证据，超过上限后丢弃，避免一次运行证据无界增长 */
    public void addEvidenceItems(List<EvidenceItem> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        List<EvidenceItem> merged = new ArrayList<>(evidenceItems);
        for (EvidenceItem item : items) {
            if (item != null && merged.size() < MAX_EVIDENCE) {
                merged.add(item);
            }
        }
        evidenceItems = List.copyOf(merged);
    }

    public String getUserOverview() {
        return userOverview;
    }

    public void setUserOverview(String userOverview) {
        this.userOverview = userOverview == null ? "" : userOverview;
    }

    public boolean hasUserOverview() {
        return userOverview != null && !userOverview.isBlank();
    }

    public void setToolBudgetExhausted(boolean toolBudgetExhausted) {
        this.toolBudgetExhausted = toolBudgetExhausted;
    }

    /** 工具调用次数或总耗时超出预算时为 true，证据包据此标记 budgetExhausted */
    public boolean isToolBudgetExhausted() {
        return toolBudgetExhausted;
    }

    /**
     * 工具输入摘要：只保留可审计的键值，不记录完整提示词。
     */
    public Map<String, Object> inputSummary(String toolName, Map<String, Object> args) {
        return Map.of("tool", toolName, "args", args == null ? Map.of() : args);
    }
}
