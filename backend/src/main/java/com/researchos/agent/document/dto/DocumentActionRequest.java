package com.researchos.agent.document.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 文档动作请求。当前切片只实现选区提问（SELECTION_ASK），
 * 其余动作（总结/翻译/收集链接）在后续切片开放。
 */
public record DocumentActionRequest(
        @NotNull(message = "项目编号不能为空")
        Long projectId,

        @NotNull(message = "文献编号不能为空")
        Long paperId,

        @NotBlank(message = "动作类型不能为空")
        String action,

        /** 为空时自动新建一个绑定当前项目的会话，保证助手页可见 */
        Long conversationId,

        Long modelProfileId,
        Boolean confirmOverBudget,
        @Valid Selection selection,
        String targetLang,

        /** 选区提问的问题；为空时使用默认提问 */
        @Size(max = 2000, message = "提问不能超过 2000 字")
        String question
) {

    /**
     * 选区：PDF 用页码区间与归一化坐标；DOCX 用标题路径、段落序号与字符偏移。
     */
    public record Selection(
            Integer pageFrom,
            Integer pageTo,
            @NotBlank(message = "选中文本不能为空")
            @Size(max = 4000, message = "选中文本不能超过 4000 个字符")
            String text,
            List<List<Double>> rects,
            Integer paragraphIndex,
            Integer charOffset,
            String titlePath
    ) {
    }
}
