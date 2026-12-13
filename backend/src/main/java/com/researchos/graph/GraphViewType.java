package com.researchos.graph;

import java.util.Locale;

/**
 * 知识图谱视图类型。稳定标识同时用于前后端路由与查询参数，
 * 不代表复制一份实体数据：同一实体可同时属于多个视图。
 */
public enum GraphViewType {
    /** 综合探索：跨主题查看全部已发布知识 */
    OVERVIEW,
    /** 文献知识：论文、研究主题、研究问题、背景与贡献 */
    LITERATURE,
    /** 实验过程：数据来源、处理、划分、实验配置、指标与结果 */
    EXPERIMENT,
    /** 技术方法：算法、模型、模块、优化策略及其演进 */
    METHOD,
    /** 结论证据：假设、结论、实验结果与支持/反驳关系 */
    CONCLUSION;

    /** 解析前端传入的视图标识，非法或缺失返回 null */
    public static GraphViewType parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
