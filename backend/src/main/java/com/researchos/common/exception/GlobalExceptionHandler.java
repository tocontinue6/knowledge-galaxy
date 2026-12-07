package com.researchos.common.exception;

import com.researchos.common.i18n.MessageResolver;
import com.researchos.common.result.Result;
import com.researchos.common.result.ResultCode;
import com.researchos.common.util.TraceIdHolder;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.stream.Collectors;

/**
 * 全局异常处理：对外只暴露泛化文案，堆栈仅进日志。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final MessageResolver messageResolver;

    public GlobalExceptionHandler(MessageResolver messageResolver) {
        this.messageResolver = messageResolver;
    }

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<Void>> handleBusiness(BusinessException ex) {
        ResultCode rc = ex.getResultCode();
        log.warn("业务异常 traceId={} code={} message={}", TraceIdHolder.get(), rc.getCode(), ex.getMessage());
        String message = ex.getMessage();
        // 使用错误码默认文案时走 i18n 解析，自定义业务提示保持原样
        if (message == null || message.isBlank() || message.equals(rc.getMessage())) {
            message = messageResolver.resolve(rc);
        }
        return ResponseEntity.status(rc.getHttpStatus()).body(Result.failure(rc, message));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> handleValidation(MethodArgumentNotValidException ex) {
        String detail = ex.getBindingResult().getFieldErrors().stream()
                .map(this::formatFieldError)
                .collect(Collectors.joining("；"));
        return ResponseEntity.badRequest().body(Result.failure(ResultCode.PARAM_VALIDATION_FAILED, detail));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Result<Void>> handleConstraint(ConstraintViolationException ex) {
        String detail = ex.getConstraintViolations().stream()
                .map(v -> v.getPropertyPath() + " " + v.getMessage())
                .collect(Collectors.joining("；"));
        return ResponseEntity.badRequest().body(Result.failure(ResultCode.PARAM_VALIDATION_FAILED, detail));
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class, HttpRequestMethodNotSupportedException.class})
    public ResponseEntity<Result<Void>> handleBadRequest(Exception ex) {
        log.warn("请求格式错误 traceId={} message={}", TraceIdHolder.get(), ex.getMessage());
        return ResponseEntity.badRequest()
                .body(Result.failure(ResultCode.PARAM_INVALID, messageResolver.resolve(ResultCode.PARAM_INVALID)));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Result<Void>> handleNotFound(NoResourceFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Result.failure(ResultCode.NOT_FOUND, messageResolver.resolve(ResultCode.NOT_FOUND)));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Void>> handleUploadSize(MaxUploadSizeExceededException ex) {
        log.warn("上传文件超过限制 traceId={} message={}", TraceIdHolder.get(), ex.getMessage());
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(Result.failure(ResultCode.BUSINESS_RULE_VIOLATION, "文件大小超过限制"));
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<Result<Void>> handleMissingPart(MissingServletRequestPartException ex) {
        return ResponseEntity.badRequest()
                .body(Result.failure(ResultCode.PARAM_INVALID, "缺少上传文件字段：" + ex.getRequestPartName()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleUnknown(Exception ex) {
        log.error("未预期异常 traceId={}", TraceIdHolder.get(), ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.failure(ResultCode.INTERNAL_ERROR,
                        messageResolver.resolve(ResultCode.INTERNAL_ERROR)));
    }

    private String formatFieldError(FieldError error) {
        return error.getField() + " " + error.getDefaultMessage();
    }
}
