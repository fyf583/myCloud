package com.fyf.handler;

import com.fyf.exception.UserException;
import com.fyf.result.Result;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 统一异常处理单测：把 S1「HTTP 状态码正确 + 不泄露内部信息」的验收固化成回归网。
 * 不启动 Spring 容器，直接调用 handler 方法。
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void businessExceptionMapsTo400WithOriginalMessage() {
        ResponseEntity<Result<Void>> resp = handler.handlerBaseException(new UserException("用户名已存在"));

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getCode()).isEqualTo(400);
        assertThat(resp.getBody().getMsg()).isEqualTo("用户名已存在");
    }

    @Test
    void uploadTooLargeMapsTo413() {
        ResponseEntity<Result<Void>> resp = handler.handlerMaxUploadSize(new MaxUploadSizeExceededException(1024 * 1024));

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getCode()).isEqualTo(413);
        assertThat(resp.getBody().getMsg()).contains("上传文件过大");
    }

    @Test
    void missingStaticResourceMapsTo404() {
        ResponseEntity<Result<Void>> resp =
                handler.handlerNoResourceFound(new NoResourceFoundException(HttpMethod.GET, "album/file/none.png"));

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getCode()).isEqualTo(404);
        assertThat(resp.getBody().getMsg()).startsWith("资源不存在：");
    }

    @Test
    void dataAccessExceptionHidesConnectionDetails() {
        ResponseEntity<Result<Void>> resp = handler.handlerDataAccess(
                new DataAccessResourceFailureException("jdbc:mysql://localhost:3306/my_cloud 连接失败"));

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getCode()).isEqualTo(500);
        assertThat(resp.getBody().getMsg()).isEqualTo("数据服务暂不可用，请稍后重试");
        assertThat(resp.getBody().getMsg()).doesNotContain("jdbc");
    }

    @Test
    void unexpectedExceptionHidesInternalMessage() {
        ResponseEntity<Result<Void>> resp =
                handler.handlerException(new IllegalStateException("表 my_cloud.user 不存在"));

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().getMsg()).isEqualTo("服务器开小差了，请稍后重试");
        assertThat(resp.getBody().getMsg()).doesNotContain("my_cloud");
    }
}
