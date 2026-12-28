package com.researchos.agent.dto;

import com.researchos.glossary.dto.GlossaryHitResponse;

import java.util.List;

/**
 * 运行上下文快照，随 biz_agent_run.context_json 持久化：
 * 术语重述结果用于回答下方标注；选区信息用于选区提问与断线恢复；
 * 后台文档动作记录 taskId、产物编号与术语表版本，供运行详情回显产物。
 * 新增字段必须保持向后兼容，历史数据缺字段时按空值处理。
 */
public record RunContext(
        List<GlossaryHitResponse> glossary,
        Long paperId,
        Integer pageFrom,
        Integer pageTo,
        String selectionText,
        Long taskId,
        Long summaryId,
        Integer glossaryVersion,
        String summaryStatus,
        String artifactType,
        Long artifactId,
        String artifactStatus,
        Integer paragraphIndex,
        Integer charOffset,
        String titlePath,
        /** 计划、证据融合与结论依据的 JSON 快照，用于运行详情回放 */
        String agentTrace,
        /** 本次注入使用的记忆编号列表；只保存 ID，不保存记忆全文 */
        List<Long> memoryIds,
        /** 本轮输入框「+」附加的论文编号（结构化，供检索与工具规划聚焦） */
        List<Long> contextPaperIds,
        /** 本轮附加参考资料说明文本，仅进入回答提示词，不参与检索词 */
        String contextNote,
        /** 任务分类快照 JSON（可选，历史数据缺字段按 null 处理） */
        String taskClassification
) {

    /** 兼容旧调用方的 19 参数构造器（新增任务分类快照前） */
    public RunContext(List<GlossaryHitResponse> glossary, Long paperId, Integer pageFrom, Integer pageTo,
                      String selectionText, Long taskId, Long summaryId, Integer glossaryVersion,
                      String summaryStatus, String artifactType, Long artifactId, String artifactStatus,
                      Integer paragraphIndex, Integer charOffset, String titlePath, String agentTrace,
                      List<Long> memoryIds, List<Long> contextPaperIds, String contextNote) {
        this(glossary, paperId, pageFrom, pageTo, selectionText, taskId, summaryId, glossaryVersion,
                summaryStatus, artifactType, artifactId, artifactStatus, paragraphIndex, charOffset,
                titlePath, agentTrace, memoryIds, contextPaperIds, contextNote, null);
    }

    /** 兼容旧调用方的 17 参数构造器 */
    public RunContext(List<GlossaryHitResponse> glossary, Long paperId, Integer pageFrom, Integer pageTo,
                      String selectionText, Long taskId, Long summaryId, Integer glossaryVersion,
                      String summaryStatus, String artifactType, Long artifactId, String artifactStatus,
                      Integer paragraphIndex, Integer charOffset, String titlePath, String agentTrace,
                      List<Long> memoryIds) {
        this(glossary, paperId, pageFrom, pageTo, selectionText, taskId, summaryId, glossaryVersion,
                summaryStatus, artifactType, artifactId, artifactStatus, paragraphIndex, charOffset,
                titlePath, agentTrace, memoryIds, null, null, null);
    }

    public static final RunContext EMPTY = new RunContext(null, null, null, null, null, null, null,
            null, null, null, null, null, null, null, null, null, null);

    /** 合并术语重述结果，保留选区、任务、产物与附加参考资料信息 */
    public RunContext withGlossary(List<GlossaryHitResponse> hits) {
        return new RunContext(hits, paperId, pageFrom, pageTo, selectionText, taskId, summaryId,
                glossaryVersion, summaryStatus, artifactType, artifactId, artifactStatus,
                paragraphIndex, charOffset, titlePath, agentTrace, memoryIds, contextPaperIds,
                contextNote, taskClassification);
    }

    /** 合并后台任务产物，保留其余上下文；type 取值 SUMMARY / TRANSLATION / LINKS */
    public RunContext withArtifact(String type, Long id, String status) {
        return new RunContext(glossary, paperId, pageFrom, pageTo, selectionText, taskId, summaryId,
                glossaryVersion, summaryStatus, type, id, status, paragraphIndex, charOffset,
                titlePath, agentTrace, memoryIds, contextPaperIds, contextNote, taskClassification);
    }

    /** 合并运行轨迹快照，保留其余上下文 */
    public RunContext withAgentTrace(String trace) {
        return new RunContext(glossary, paperId, pageFrom, pageTo, selectionText, taskId, summaryId,
                glossaryVersion, summaryStatus, artifactType, artifactId, artifactStatus,
                paragraphIndex, charOffset, titlePath, trace, memoryIds, contextPaperIds,
                contextNote, taskClassification);
    }

    /** 合并本次使用的记忆编号列表，保留其余上下文 */
    public RunContext withMemories(List<Long> ids) {
        return new RunContext(glossary, paperId, pageFrom, pageTo, selectionText, taskId, summaryId,
                glossaryVersion, summaryStatus, artifactType, artifactId, artifactStatus,
                paragraphIndex, charOffset, titlePath, agentTrace, ids, contextPaperIds,
                contextNote, taskClassification);
    }

    /** 合并任务分类快照，保留其余上下文 */
    public RunContext withTaskClassification(String classificationJson) {
        return new RunContext(glossary, paperId, pageFrom, pageTo, selectionText, taskId, summaryId,
                glossaryVersion, summaryStatus, artifactType, artifactId, artifactStatus,
                paragraphIndex, charOffset, titlePath, agentTrace, memoryIds, contextPaperIds,
                contextNote, classificationJson);
    }

    /** 是否为 DOCX 段落级选区 */
    public boolean paragraphSelection() {
        return paragraphIndex != null;
    }
}
