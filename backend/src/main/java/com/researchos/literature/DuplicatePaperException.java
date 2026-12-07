package com.researchos.literature;

import com.researchos.common.exception.BusinessException;
import com.researchos.common.result.ResultCode;

/**
 * 重复文献异常：携带已存在文献的 ID 与标题，
 * 由 DuplicatePaperExceptionHandler 转成 40900 并在 data 中下发线索。
 */
public class DuplicatePaperException extends BusinessException {

    private final Long duplicatePaperId;
    private final String duplicateTitle;

    public DuplicatePaperException(Long duplicatePaperId, String duplicateTitle) {
        super(ResultCode.STATE_CONFLICT,
                "该项目已存在相同 DOI 或标题的文献：" + (duplicateTitle == null ? "ID " + duplicatePaperId : duplicateTitle));
        this.duplicatePaperId = duplicatePaperId;
        this.duplicateTitle = duplicateTitle;
    }

    public Long getDuplicatePaperId() {
        return duplicatePaperId;
    }

    public String getDuplicateTitle() {
        return duplicateTitle;
    }
}
