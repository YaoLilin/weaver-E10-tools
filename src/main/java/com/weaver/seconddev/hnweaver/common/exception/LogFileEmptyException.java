package com.weaver.seconddev.hnweaver.common.exception;

/**
 * @author 姚礼林
 * @desc 所选日志文件在当天没有记录时抛出的异常，消息可直接展示给用户
 * @date 2026/11/22
 **/
public class LogFileEmptyException extends Exception {

    private static final long serialVersionUID = 1L;

    /**
     * 创建当天无日志记录的异常。
     * @param message 前端可展示的文件提示
     */
    public LogFileEmptyException(String message) {
        super(message);
    }
}