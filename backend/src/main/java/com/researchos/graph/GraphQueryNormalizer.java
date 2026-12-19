package com.researchos.graph;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import com.researchos.knowledge.KnowledgeTypes;

import java.util.Locale;
import java.util.Set;

/**
 * 图谱查询参数归一化：MySQL 与 Neo4j 实现共用同一校验口径，避免两套实现参数行为漂移。
 */
public final class GraphQueryNormalizer {

    private static final Set<String> REVIEW_STATUSES = Set.of("PENDING", "APPROVED", "REJECTED");

    private GraphQueryNormalizer() {
    }

    public static GraphViewType resolveView(String raw) {
        if (raw == null || raw.isBlank()) {
            return GraphViewType.OVERVIEW;
        }
        GraphViewType view = GraphViewType.parse(raw);
        if (view == null) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的图谱视图：" + raw);
        }
        return view;
    }

    public static String normalizeKnowledgeTypeFilter(String type) {
        String value = blankToNull(type);
        if (value == null) {
            return null;
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if (!KnowledgeTypes.isValid(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的知识类型：" + type);
        }
        return upper;
    }

    public static String normalizeRelationTypeFilter(String type) {
        String value = blankToNull(type);
        if (value == null) {
            return null;
        }
        String upper = value.toUpperCase(Locale.ROOT);
        // 读取兼容：允许受控六类与历史旧类型作为筛选条件，新写入只允许受控六类
        if (!KnowledgeRelationTypes.isReadable(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的关系类型：" + type);
        }
        return upper;
    }

    public static String normalizeReviewStatusFilter(String status) {
        String value = blankToNull(status);
        if (value == null) {
            return null;
        }
        String upper = value.toUpperCase(Locale.ROOT);
        if (!REVIEW_STATUSES.contains(upper)) {
            throw new BusinessException(ResultCode.PARAM_INVALID, "不支持的审核状态：" + status);
        }
        return upper;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
