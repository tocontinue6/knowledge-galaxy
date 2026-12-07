package com.researchos.search.dto;

import java.util.List;

/**
 * 一类资源的搜索结果分组。type 为机器可读标识，label 为中文分组名。
 */
public record SearchGroup(
        String type,
        String label,
        List<SearchItem> items
) {
}
