package com.researchos.search.dto;

import java.util.List;

/**
 * 全局搜索响应。分组只返回有命中的类型，空分组不下发，前端无需过滤。
 */
public record SearchResponse(
        String keyword,
        List<SearchGroup> groups
) {
}
