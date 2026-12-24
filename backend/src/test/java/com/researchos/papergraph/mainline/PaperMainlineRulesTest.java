package com.researchos.papergraph.mainline;

import com.researchos.papergraph.PaperGraphFormalNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaperMainlineRulesTest {

    @Test
    void normalizeStageOnlyAcceptsFixedFiveStages() {
        assertEquals("PROBLEM", PaperMainlineRules.normalizeStage(" problem "));
        assertEquals("EXPERIMENT_DESIGN", PaperMainlineRules.normalizeStage("experiment_design"));
        assertNull(PaperMainlineRules.normalizeStage("UNKNOWN"));
        assertNull(PaperMainlineRules.normalizeStage(" "));
    }

    @Test
    void methodMarkOnlyAllowedOnMethodStage() {
        assertNull(PaperMainlineRules.normalizeMethodMark("INNOVATIVE", "PROBLEM"));
        assertNull(PaperMainlineRules.normalizeMethodMark(null, "METHOD"));
        assertEquals("IMPROVED", PaperMainlineRules.normalizeMethodMark("improved", "METHOD"));
        assertEquals("COMBINED", PaperMainlineRules.normalizeMethodMark("COMBINED", "METHOD"));
        // 非法标记不默认为创新，归为待确认
        assertEquals("UNCONFIRMED", PaperMainlineRules.normalizeMethodMark("BRAND_NEW", "METHOD"));
    }

    @Test
    void edgeTypeFallsBackToFlow() {
        assertEquals("FLOW", PaperMainlineRules.normalizeEdgeType(null));
        assertEquals("VERIFY", PaperMainlineRules.normalizeEdgeType("verify"));
        assertEquals("FLOW", PaperMainlineRules.normalizeEdgeType("RANDOM"));
    }

    @Test
    void verifyEdgeOnlyFromResultToMethod() {
        assertTrue(PaperMainlineRules.verifyAllowed("RESULT", "METHOD"));
        assertFalse(PaperMainlineRules.verifyAllowed("METHOD", "RESULT"));
        assertFalse(PaperMainlineRules.verifyAllowed("EXPERIMENT_DESIGN", "METHOD"));
        assertFalse(PaperMainlineRules.verifyAllowed("RESULT", "CONCLUSION"));
    }

    @Test
    void missingStagesIgnoresPaperAndBoardNodes() {
        List<PaperGraphFormalNode> nodes = new ArrayList<>();
        nodes.add(node("BACKGROUND", "PAPER"));
        nodes.add(node("BACKGROUND", "BOARD"));
        List<String> missing = PaperMainlineRules.missingStages(nodes);
        assertEquals(List.of("PROBLEM", "METHOD", "EXPERIMENT_DESIGN", "RESULT", "CONCLUSION"), missing);

        nodes.add(node("BACKGROUND", "PROBLEM"));
        nodes.add(node("METHOD", "MODEL"));
        nodes.add(node("EXPERIMENT", "EXPERIMENT"));
        nodes.add(node("EXPERIMENT", "FINDING"));
        nodes.add(node("EXPERIMENT", "CONCLUSION"));
        assertTrue(PaperMainlineRules.missingStages(nodes).isEmpty());
    }

    private PaperGraphFormalNode node(String board, String knowledgeType) {
        PaperGraphFormalNode node = new PaperGraphFormalNode();
        node.setBoard(board);
        node.setKnowledgeType(knowledgeType);
        return node;
    }
}
