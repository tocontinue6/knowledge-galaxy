package com.researchos.literature;

import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.TraceIdHolder;
import com.researchos.literature.dto.PaperDuplicateResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 重复文献的专用异常处理：比全局处理器优先级更高，
 * 使 40900 响应体带上 duplicatePaperId，前端可提示并跳转已存在的文献。
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DuplicatePaperExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(DuplicatePaperExceptionHandler.class);

    @ExceptionHandler(DuplicatePaperException.class)
    public ResponseEntity<Result<PaperDuplicateResponse>> handleDuplicate(DuplicatePaperException ex) {
        log.warn("文献重复 traceId={} duplicatePaperId={}", TraceIdHolder.get(), ex.getDuplicatePaperId());
        Result<PaperDuplicateResponse> body = Result.failure(ResultCode.STATE_CONFLICT, ex.getMessage());
        body.setData(new PaperDuplicateResponse(ex.getDuplicatePaperId(), ex.getDuplicateTitle()));
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }
}
