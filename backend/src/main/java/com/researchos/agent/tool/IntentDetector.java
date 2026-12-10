package com.researchos.agent.tool;

import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * 轻量意图识别：MVP 用关键词规则，不额外消耗模型调用。
 * 规则只影响"调用哪些工具"和"是否需要用户确认写操作"，不影响安全边界。
 */
@Component
public class IntentDetector {

    public static final String QA = "QA";
    public static final String LITERATURE_ANALYSIS = "LITERATURE_ANALYSIS";
    public static final String COMPARE = "COMPARE";
    public static final String KNOWLEDGE_WRITE = "KNOWLEDGE_WRITE";
    public static final String TASK_STATUS = "TASK_STATUS";
    /** 选区提问：由阅读器文档动作显式指定，不走关键词识别 */
    public static final String SELECTION_ASK = "SELECTION_ASK";

    private static final Set<String> WRITE_WORDS = Set.of("保存为知识", "创建知识", "写入知识", "保存这条", "记笔记");
    private static final Set<String> COMPARE_WORDS = Set.of("对比", "比较", "差异", "区别", "异同");
    private static final Set<String> ANALYSIS_WORDS = Set.of("分析", "总结", "综述", "梳理", "归纳");
    private static final Set<String> TASK_WORDS = Set.of("任务状态", "任务进度", "解析进度", "任务列表");

    public String detect(String input) {
        String text = input == null ? "" : input;
        if (containsAny(text, WRITE_WORDS)) {
            return KNOWLEDGE_WRITE;
        }
        if (containsAny(text, TASK_WORDS)) {
            return TASK_STATUS;
        }
        if (containsAny(text, COMPARE_WORDS)) {
            return COMPARE;
        }
        if (containsAny(text, ANALYSIS_WORDS)) {
            return LITERATURE_ANALYSIS;
        }
        return QA;
    }

    private boolean containsAny(String text, Set<String> words) {
        for (String word : words) {
            if (text.contains(word)) {
                return true;
            }
        }
        return false;
    }
}
