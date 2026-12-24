package com.researchos.papergraph.mainline;

import com.researchos.papergraph.PaperGraphFormalNode;
import com.researchos.papergraph.PaperGraphSchema;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 研究主线流程图的结构规则（纯函数，便于校验与单元测试）：
 * 固定五阶段、方法标记、连接类型以及验证关联的方向约束。
 */
public final class PaperMainlineRules {

    private static final List<String> STAGES = List.of(
            PaperMainlineService.STAGE_PROBLEM,
            PaperMainlineService.STAGE_METHOD,
            PaperMainlineService.STAGE_EXPERIMENT_DESIGN,
            PaperMainlineService.STAGE_RESULT,
            PaperMainlineService.STAGE_CONCLUSION);

    private static final Set<String> METHOD_MARKS = Set.of(
            PaperMainlineService.MARK_EXISTING,
            PaperMainlineService.MARK_IMPROVED,
            PaperMainlineService.MARK_INNOVATIVE,
            PaperMainlineService.MARK_COMBINED,
            PaperMainlineService.MARK_UNCONFIRMED);

    private static final Set<String> EDGE_TYPES = Set.of(
            PaperMainlineService.EDGE_FLOW,
            PaperMainlineService.EDGE_BRANCH,
            PaperMainlineService.EDGE_MERGE,
            PaperMainlineService.EDGE_VERIFY);

    private PaperMainlineRules() {
    }

    /** 仅接受固定五阶段，其余返回 null */
    public static String normalizeStage(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        return STAGES.contains(upper) ? upper : null;
    }

    /** 仅 METHOD 阶段允许方法标记；空值视为未标记；非法值归为待确认 */
    public static String normalizeMethodMark(String raw, String stage) {
        if (!PaperMainlineService.STAGE_METHOD.equals(stage)) {
            return null;
        }
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if ("NULL".equals(upper)) {
            return null;
        }
        return METHOD_MARKS.contains(upper) ? upper : PaperMainlineService.MARK_UNCONFIRMED;
    }

    /** 连接类型缺省视为流程顺序，非法值回退为 FLOW */
    public static String normalizeEdgeType(String raw) {
        if (raw == null || raw.isBlank()) {
            return PaperMainlineService.EDGE_FLOW;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        return EDGE_TYPES.contains(upper) ? upper : PaperMainlineService.EDGE_FLOW;
    }

    /** 验证关联只能由实验结果指向核心研究方法（方法/模块节点位于 METHOD 阶段） */
    public static boolean verifyAllowed(String sourceStage, String targetStage) {
        return PaperMainlineService.STAGE_RESULT.equals(sourceStage)
                && PaperMainlineService.STAGE_METHOD.equals(targetStage);
    }

    /**
     * 检查正式图谱中缺失关键内容的阶段，只有缺失阶段才补充读取论文原文。
     * 论文/板块容器节点不参与判断。
     */
    public static List<String> missingStages(List<PaperGraphFormalNode> formalNodes) {
        Set<String> boards = new HashSet<>();
        Set<String> types = new HashSet<>();
        if (formalNodes != null) {
            for (PaperGraphFormalNode node : formalNodes) {
                if (PaperGraphSchema.TYPE_PAPER.equals(node.getKnowledgeType())
                        || PaperGraphSchema.TYPE_BOARD.equals(node.getKnowledgeType())) {
                    continue;
                }
                if (node.getBoard() != null) {
                    boards.add(node.getBoard().trim().toUpperCase(Locale.ROOT));
                }
                if (node.getKnowledgeType() != null) {
                    types.add(node.getKnowledgeType().trim().toUpperCase(Locale.ROOT));
                }
            }
        }
        List<String> missing = new ArrayList<>();
        if (!boards.contains(PaperGraphSchema.BOARD_BACKGROUND)) {
            missing.add(PaperMainlineService.STAGE_PROBLEM);
        }
        if (!boards.contains(PaperGraphSchema.BOARD_METHOD)) {
            missing.add(PaperMainlineService.STAGE_METHOD);
        }
        if (!types.contains(PaperGraphSchema.TYPE_EXPERIMENT)
                && !types.contains(PaperGraphSchema.TYPE_DATASET)
                && !types.contains(PaperGraphSchema.TYPE_METRIC)) {
            missing.add(PaperMainlineService.STAGE_EXPERIMENT_DESIGN);
        }
        if (!types.contains(PaperGraphSchema.TYPE_FINDING)) {
            missing.add(PaperMainlineService.STAGE_RESULT);
        }
        if (!types.contains(PaperGraphSchema.TYPE_CONCLUSION)) {
            missing.add(PaperMainlineService.STAGE_CONCLUSION);
        }
        return missing;
    }
}
