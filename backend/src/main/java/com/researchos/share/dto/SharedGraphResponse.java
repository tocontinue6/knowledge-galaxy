package com.researchos.share.dto;

import java.util.List;

/**
 * 共享知识图谱详情：editable 由分享权限决定，VIEW 时前端只读展示。
 */
public record SharedGraphResponse(
        Long shareId,
        Long projectId,
        String projectName,
        String permission,
        boolean editable,
        List<SharedGraphNodeItem> nodes,
        List<SharedGraphEdgeItem> edges
) {
}
