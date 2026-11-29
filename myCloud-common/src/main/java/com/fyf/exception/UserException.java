package com.fyf.exception;

/**
 * 用户资料（/user/**）相关异常：未登录、用户不存在、头像校验失败等
 */
public class UserException extends BaseException {
    public UserException(String message) {
        super(message);
    }
}
