package com.fyf.handler;

import com.fyf.result.Result;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 唯一键冲突的友好提示。
 * <p>
 * 注意：{@link DataIntegrityViolationException} 是 {@code DataAccessException} 的子类，
 * 公共的 GlobalExceptionHandler 里也有 DataAccessException 的兜底处理。
 * 这里加 {@link Order}(HIGHEST_PRECEDENCE)，保证用户名/邮箱冲突能走到本类，
 * 而不是被兜底成「数据服务暂不可用」。
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DataExceptionHandler {

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Result<Void>> handleDuplicateKey(DataIntegrityViolationException e) {
        String detail = e.getMostSpecificCause() == null ? "" : e.getMostSpecificCause().getMessage();
        String message;
        if (detail != null && detail.contains("uk_user_email")) {
            message = "该邮箱已被注册";
        } else if (detail != null && (detail.contains("user_pk") || detail.contains("'username'"))) {
            message = "用户名已存在";
        } else {
            message = "数据已存在，请勿重复提交";
        }
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Result.fail(HttpStatus.CONFLICT.value(), message));
    }
}

