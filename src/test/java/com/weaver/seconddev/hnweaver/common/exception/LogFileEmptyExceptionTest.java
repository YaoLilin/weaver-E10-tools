package com.weaver.seconddev.hnweaver.common.exception;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 验证当天无日志异常保留可展示的提示。 */
class LogFileEmptyExceptionTest {

    @Test
    @DisplayName("异常保留日志文件为空的提示")
    void keepsMessage() {
        LogFileEmptyException error = new LogFileEmptyException("日志文件内容为空：sys.log");

        assertEquals("日志文件内容为空：sys.log", error.getMessage());
    }
}