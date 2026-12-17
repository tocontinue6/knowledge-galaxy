package com.researchos.model;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 提示词模板加载：模板外置到 resources/prompts，便于评审与迭代，不把长提示词写进代码。
 */
@Component
public class PromptTemplates {

    private final String summaryTemplate;
    private final String compareTemplate;
    private final String knowledgeTemplate;
    private final String dedupTemplate;
    private final String qaTemplate;
    private final String relationsTemplate;
    private final String researchGapTemplate;
    private final String selectionTemplate;
    private final String learningPathTemplate;
    private final String citationIntentTemplate;
    private final String translateTemplate;
    private final String plannerTemplate;

    public PromptTemplates() {
        this.summaryTemplate = load("prompts/literature-summary.md");
        this.compareTemplate = load("prompts/compare.md");
        this.knowledgeTemplate = load("prompts/knowledge-extract.md");
        this.dedupTemplate = load("prompts/knowledge-dedup.md");
        this.qaTemplate = load("prompts/qa-system.md");
        this.relationsTemplate = load("prompts/knowledge-relations.md");
        this.researchGapTemplate = load("prompts/research-gap.md");
        this.selectionTemplate = load("prompts/paper-selection.md");
        this.learningPathTemplate = load("prompts/learning-path.md");
        this.citationIntentTemplate = load("prompts/citation-intent.md");
        this.translateTemplate = load("prompts/paper-translate.md");
        this.plannerTemplate = load("prompts/agent-planner.md");
    }

    public String summary() {
        return summaryTemplate;
    }

    public String compare() {
        return compareTemplate;
    }

    public String knowledge() {
        return knowledgeTemplate;
    }

    /** 知识去重判定，输出 JSON */
    public String dedup() {
        return dedupTemplate;
    }

    public String qa() {
        return qaTemplate;
    }

    public String relations() {
        return relationsTemplate;
    }

    public String researchGap() {
        return researchGapTemplate;
    }

    /** 阅读器选中文本处理（解释 / 总结 / 翻译 / 追问），输出纯文本 */
    public String selection() {
        return selectionTemplate;
    }

    /** 基于知识图谱的学习/研究探索路径，输出 JSON */
    public String learningPath() {
        return learningPathTemplate;
    }

    /** 参考文献引用意图分析，输出 JSON */
    public String citationIntent() {
        return citationIntentTemplate;
    }

    /** 全文翻译（段落级），输出纯文本译文 */
    public String translate() {
        return translateTemplate;
    }

    /** 工具计划器，输出严格 JSON 计划 */
    public String planner() {
        return plannerTemplate;
    }

    private String load(String path) {
        try {
            ClassPathResource resource = new ClassPathResource(path);
            return new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("提示词模板缺失：" + path, ex);
        }
    }
}
