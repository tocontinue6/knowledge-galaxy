package com.researchos.search.dto;

/**
 * 单条搜索结果。route 为前端可直接跳转的前端路由（不含后端域名），
 * 由后端统一生成，避免前端为每类资源各自拼路径。
 */
public record SearchItem(
        Long id,
        String title,
        String subtitle,
        Long projectId,
        String route
) {
}
