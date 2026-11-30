package com.fyf.handler;

import com.fyf.exception.BaseException;
import com.fyf.result.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 仅对 Servlet（MVC）服务生效。
 * 网关是 WebFlux，classpath 里没有 spring-webmvc，
 * 若在这里引用 NoResourceFoundException，网关启动时会因找不到类而失败。
 * <p>
 * 约定：
 * <ul>
 *   <li>业务异常（BaseException）→ HTTP 400，返回原始提示（业务文案本来就是给用户看的）</li>
 *   <li>参数校验/格式错误 → HTTP 400</li>
 *   <li>上传超限 → HTTP 413</li>
 *   <li>静态资源不存在 → HTTP 404</li>
 *   <li>未预期异常 → HTTP 500 + 统一文案，堆栈只写日志，不返回给前端</li>
 * </ul>
 */
@RestControllerAdvice
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 业务异常：文案是给用户看的，记一条 warn 即可 */
    @ExceptionHandler(BaseException.class)
    public ResponseEntity<Result<Void>> handlerBaseException(BaseException e) {
        log.warn("业务异常：{}", e.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Result.fail(HttpStatus.BAD_REQUEST.value(), e.getMessage()));
    }

    /**
     * @Valid 参数校验失败：只返回第一条中文提示，
     * 否则前端会收到 "Validation failed for argument [0] ... rejected value [...]" 这种长串英文
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> handlerMethodArgumentNotValid(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(FieldError::getDefaultMessage)
                .orElse("参数校验失败");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Result.fail(HttpStatus.BAD_REQUEST.value(), message));
    }

    /** JSON 解析失败 / 路径参数类型不对 / 缺少必填 query 参数：统一按 400 处理 */
    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class
    })
    public ResponseEntity<Result<Void>> handlerBadRequest(Exception e) {
        log.warn("请求参数不合法：{}", e.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Result.fail(HttpStatus.BAD_REQUEST.value(), "请求参数格式不正确"));
    }

    /**
     * 静态资源（如相册图片 /album/file/xxx.jpg）不存在时返回真正的 404。
     * 否则会被下面的兜底 handler 包成 HTTP 200 + code 500，浏览器 &lt;img&gt; 无法正确判断加载失败。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Result<Void>> handlerNoResourceFound(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Result.fail(HttpStatus.NOT_FOUND.value(), "资源不存在：" + e.getResourcePath()));
    }

    /** 上传文件超过 spring.servlet.multipart.max-file-size 限制时的友好提示 */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Void>> handlerMaxUploadSize(MaxUploadSizeExceededException e) {
        log.warn("上传文件过大：{}", e.getMessage());
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(Result.fail(HttpStatus.PAYLOAD_TOO_LARGE.value(), "上传文件过大，请压缩后重试"));
    }

    /** 数据库访问异常：只记日志，对外给通用提示，避免泄露表名/SQL */
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Result<Void>> handlerDataAccess(DataAccessException e) {
        log.error("数据库访问异常", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.fail(HttpStatus.INTERNAL_SERVER_ERROR.value(), "数据服务暂不可用，请稍后重试"));
    }

    /** 兜底：未知异常不把 e.getMessage() 返回前端（可能包含 SQL / 路径等内部信息） */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handlerException(Exception e) {
        log.error("未处理的异常", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.fail(HttpStatus.INTERNAL_SERVER_ERROR.value(), "服务器开小差了，请稍后重试"));
    }
}

