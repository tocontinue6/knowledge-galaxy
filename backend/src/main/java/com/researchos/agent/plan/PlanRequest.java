package com.researchos.agent.plan;

import com.researchos.agent.dto.RunContext;

/**
 * 计划请求：只暴露规划所需的项目规模与问句，不携带任何检索结果，避免检索内容提前污染规划。
 */
public record PlanRequest(Long projectId, Long userId, String roleCode, String agentType,
                          String query, RunContext context) {
}
