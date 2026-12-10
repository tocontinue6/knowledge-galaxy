package com.researchos.agent.document;

import com.researchos.agent.document.dto.DocumentActionRequest;
import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 选区提问参数校验单元测试：空/超长返回 40001，docx 选区返回 40004，页码区间必须合法。
 */
class DocumentActionServiceTest {

    @Test
    void blankSelectionShouldFailWithParamValidation() {
        assertCode(selection("   ", 1, null, null), ResultCode.PARAM_VALIDATION_FAILED);
        assertCode(null, ResultCode.PARAM_VALIDATION_FAILED);
    }

    @Test
    void tooLongSelectionShouldFailWithParamValidation() {
        String text = "选".repeat(4001);
        assertCode(selection(text, 1, null, null), ResultCode.PARAM_VALIDATION_FAILED);
    }

    @Test
    void docxSelectionShouldPassWithParagraphIndex() {
        assertThatCode(() -> DocumentActionService.validateSelection(
                new DocumentActionRequest.Selection(null, null, "段落文本", List.of(), 3, 12,
                        "2 方法 > 2.1 数据"))).doesNotThrowAnyException();
        // DOCX 段落序号必须从 1 开始
        assertCode(new DocumentActionRequest.Selection(null, null, "段落文本", List.of(), 0, null,
                null), ResultCode.PARAM_VALIDATION_FAILED);
        // 字符偏移不能为负数
        assertCode(new DocumentActionRequest.Selection(null, null, "段落文本", List.of(), 2, -1,
                null), ResultCode.PARAM_VALIDATION_FAILED);
    }

    @Test
    void missingOrReversedPageRangeShouldFail() {
        assertCode(selection("选中文本", null, null, null), ResultCode.PARAM_VALIDATION_FAILED);
        assertCode(new DocumentActionRequest.Selection(5, 3, "选中文本", List.of(), null, null,
                null), ResultCode.PARAM_VALIDATION_FAILED);
    }

    @Test
    void validPdfSelectionShouldPass() {
        assertThatCode(() -> DocumentActionService.validateSelection(
                selection("检索增强生成的方法", 3, null, null))).doesNotThrowAnyException();
        assertThatCode(() -> DocumentActionService.validateSelection(
                selection("跨页选区", 3, null, null))).doesNotThrowAnyException();
    }

    private void assertCode(DocumentActionRequest.Selection selection, ResultCode expected) {
        assertThatThrownBy(() -> DocumentActionService.validateSelection(selection))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> org.assertj.core.api.Assertions.assertThat(
                        ((BusinessException) error).getResultCode()).isEqualTo(expected));
    }

    private DocumentActionRequest.Selection selection(String text, Integer pageFrom,
                                                      Integer paragraphIndex, Integer charOffset) {
        return new DocumentActionRequest.Selection(pageFrom, null, text, List.of(), paragraphIndex,
                charOffset, null);
    }
}
