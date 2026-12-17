package com.researchos.agent.dto;

import java.util.List;

/**
 * 结构化断言：每条实质结论标注来源属性，并记录支撑它的证据编号。
 * downgraded=true 表示模型声明为原文事实但缺少分块依据，已被服务端降级为归纳。
 */
public record ClaimView(String text, String kind, List<Integer> evidenceRefs, boolean downgraded) {

    public ClaimView {
        evidenceRefs = evidenceRefs == null ? List.of() : List.copyOf(evidenceRefs);
    }
}
