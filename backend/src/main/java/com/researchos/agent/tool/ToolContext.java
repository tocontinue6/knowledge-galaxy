package com.researchos.agent.tool;

import com.researchos.literature.Paper;
import com.researchos.retrieval.dto.RetrievalItem;

import java.util.List;
import java.util.Map;

/**
 * 工具执行上下文：一次 run 内共享，工具可把检索结果与文献列表回填给编排器，
 * 避免同一份数据在一次执行中重复查询。
 */
public class ToolContext {

    private final Long runId;
    private final Long projectId;
    private final Long userId;
    private final String roleCode;
    private final String query;
    private List<RetrievalItem> retrievalItems = List.of();
    private String retrievalContext = "";
    private List<Paper> papers = List.of();

    public ToolContext(Long runId, Long projectId, Long userId, String roleCode, String query) {
        this.runId = runId;
        this.projectId = projectId;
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

    /**
     * 工具输入摘要：只保留可审计的键值，不记录完整提示词。
     */
    public Map<String, Object> inputSummary(String toolName, Map<String, Object> args) {
        return Map.of("tool", toolName, "args", args == null ? Map.of() : args);
    }
}
