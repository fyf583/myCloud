package com.fyf.exception;

/** 搜索模块业务异常（关键词为空、索引不可用等），由全局处理器映射成 400 */
public class SearchException extends BaseException {

    public SearchException(String message) {
        super(message);
    }
}