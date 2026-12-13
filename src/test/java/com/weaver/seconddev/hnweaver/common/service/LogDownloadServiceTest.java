package com.weaver.seconddev.hnweaver.common.service;

import com.weaver.seconddev.hnweaver.common.exception.LogFileEmptyException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import javax.servlet.ServletOutputStream;
import javax.servlet.WriteListener;
import javax.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Collections;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 验证当天日志筛选、下载格式和文件名限制。 */
@ResourceLock(Resources.SYSTEM_PROPERTIES)
class LogDownloadServiceTest {
    @TempDir
    Path application;

    private final LocalDate today = LocalDate.of(2026, 11, 22);
    private final LogDownloadService service = new LogDownloadService(
            Clock.fixed(today.atStartOfDay().toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
    private final HttpServletResponse response = mock(HttpServletResponse.class);
    private final ByteArrayOutputStream content = new ByteArrayOutputStream();
    private String originalBase;
    private String originalLogPath;

    @BeforeEach
    void setup() throws IOException {
        originalBase = System.setProperty("catalina.base", application.toString());
        originalLogPath = System.clearProperty("log.path");
        Files.createDirectory(application.resolve("logs"));
    }

    @AfterEach
    void restoreApplicationPath() {
        restoreProperty("catalina.base", originalBase);
        restoreProperty("log.path", originalLogPath);
    }

    private void restoreProperty(String name, String value) {
        if (value == null) {
            System.clearProperty(name);
        } else {
            System.setProperty(name, value);
        }
    }

    @Test
    @DisplayName("单选直接下载当天日志并保留异常续行")
    void downloadsOneLog() throws IOException, LogFileEmptyException {
        captureOutput();
        String expected = entry(today, "异常") + "\tat sample.Example.run(Example.java:1)\n";
        writeLog("sys-seconddev-err.log", "无时间戳的前一条记录续行\n"
                + entry(today.minusDays(1), "昨天") + "\t昨天的异常续行\n"
                + expected + entry(today.plusDays(1), "明天"));

        service.download(Collections.singletonList("sys-seconddev-err.log"), response);

        verify(response).setHeader("Content-Disposition", "attachment; filename=\"sys-seconddev-err.log\"");
        assertEquals(expected, content.toString("UTF-8"));
    }

    @Test
    @DisplayName("多选以 ZIP 返回有内容的日志，跳过当天没有记录的日志")
    void downloadsZip() throws IOException, LogFileEmptyException {
        captureOutput();
        writeLog("sys.log", entry(today, "系统日志"));
        writeLog("sys-err.log", entry(today.minusDays(1), "昨天的错误") + entry(today, "系统错误"));
        writeLog("sys-seconddev.log", entry(today.minusDays(1), "昨天没有新增记录"));

        service.download(Arrays.asList("sys.log", "sys-err.log", "sys.log", "sys-seconddev.log"), response);

        verify(response).setContentType("application/zip");
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content.toByteArray()))) {
            assertEquals("sys.log", zip.getNextEntry().getName());
            ByteArrayOutputStream entry = new ByteArrayOutputStream();
            org.apache.commons.io.IOUtils.copy(zip, entry);
            assertEquals(entry(today, "系统日志"), entry.toString("UTF-8"));
            assertEquals("sys-err.log", zip.getNextEntry().getName());
            ByteArrayOutputStream secondEntry = new ByteArrayOutputStream();
            org.apache.commons.io.IOUtils.copy(zip, secondEntry);
            assertEquals(entry(today, "系统错误"), secondEntry.toString("UTF-8"));
            assertNull(zip.getNextEntry());
        }
    }

    @Test
    @DisplayName("所选日志当天没有记录时提示日志文件内容为空")
    void reportsEmptyLog() throws IOException {
        writeLog("sys.log", entry(today.minusDays(1), "昨天的系统日志"));

        LogFileEmptyException error = assertThrows(LogFileEmptyException.class,
                () -> service.download(Collections.singletonList("sys.log"), response));

        assertEquals("日志文件内容为空：sys.log", error.getMessage());
        verifyNoInteractions(response);
    }

    @Test
    @DisplayName("多选时跳过当天没有记录的日志，仅下载有内容的文件")
    void skipsEmptyLogAmongSelection() throws IOException, LogFileEmptyException {
        captureOutput();
        String expected = entry(today, "系统日志");
        writeLog("sys.log", expected);
        writeLog("sys-err.log", entry(today.minusDays(1), "昨天的系统错误"));

        service.download(Arrays.asList("sys.log", "sys-err.log"), response);

        verify(response).setHeader("Content-Disposition", "attachment; filename=\"sys.log\"");
        assertEquals(expected, content.toString("UTF-8"));
    }

    @Test
    @DisplayName("拒绝白名单以外的文件及不存在的日志")
    void rejectsUnavailableFiles() {
        assertThrows(IllegalArgumentException.class,
                () -> service.download(Collections.singletonList("../sys.log"), response));
        assertThrows(NoSuchFileException.class,
                () -> service.download(Collections.singletonList("sys.log"), response));
        verifyNoInteractions(response);
    }

    @Test
    @DisplayName("按归档序号拼接当天日志并追加活跃日志")
    void shouldMergeSameDayArchivesInRolloverOrder() throws IOException, LogFileEmptyException {
        captureOutput();
        Path directory = application.resolve("logs");
        String earlier = entry(today, "第一段归档") + "\t异常续行\n";
        String later = entry(today, "第二段归档");
        String active = entry(today, "当前记录");
        writeArchive(directory.resolve("sys-seconddev-" + today + "-10.log.gz"), later);
        writeArchive(directory.resolve("sys-seconddev-" + today + "-2.log.gz"),
                entry(today.minusDays(1), "昨天") + earlier);
        writeArchive(directory.resolve("sys-seconddev-" + today.minusDays(1) + "-1.log.gz"),
                entry(today.minusDays(1), "昨天的归档"));
        writeLog("sys-seconddev.log", active);

        service.download(Collections.singletonList("sys-seconddev.log"), response);

        assertEquals(earlier + later + active, content.toString("UTF-8"));
    }

    @Test
    @DisplayName("自定义日志目录优先，活跃文件不存在时仍下载当天归档")
    void shouldDownloadArchiveFromConfiguredLogDirectory() throws IOException, LogFileEmptyException {
        captureOutput();
        Path directory = Files.createDirectory(application.resolve("custom"));
        System.setProperty("log.path", directory.toString());
        writeLog("sys.log", entry(today, "默认目录"));
        String expected = entry(today, "自定义目录的归档");
        writeArchive(directory.resolve("sys-" + today + "-1.log.gz"), expected);

        service.download(Collections.singletonList("sys.log"), response);

        assertEquals(expected, content.toString("UTF-8"));
    }

    @Test
    @DisplayName("发送附件前活跃日志轮转时，仍发送已提取的记录")
    void shouldSendPreparedSnapshotWhenActiveLogRotates() throws IOException, LogFileEmptyException {
        captureOutput();
        String expected = entry(today, "轮转前的记录");
        writeLog("sys.log", expected);
        Path active = application.resolve("logs/sys.log");
        doAnswer(invocation -> {
            Files.move(active, active.resolveSibling("sys.log.rotated"));
            writeLog("sys.log", entry(today, "轮转后的记录"));
            return null;
        }).when(response).setHeader("Content-Disposition", "attachment; filename=\"sys.log\"");

        service.download(Collections.singletonList("sys.log"), response);

        assertEquals(expected, content.toString("UTF-8"));
    }

    @Test
    @DisplayName("同日归档无法读取时在开始附件响应前返回错误")
    void shouldPropagateInvalidArchiveBeforeSendingResponse() throws IOException {
        writeLog("sys-" + today + "-1.log.gz", "无法解压的数据");

        assertThrows(IOException.class, () -> service.download(Collections.singletonList("sys.log"), response));

        verifyNoInteractions(response);
    }

    private void captureOutput() throws IOException {
        when(response.getOutputStream()).thenReturn(new ServletOutputStream() {
            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setWriteListener(WriteListener listener) {
                throw new UnsupportedOperationException("测试使用同步输出");
            }

            @Override
            public void write(int value) {
                content.write(value);
            }
        });
    }

    private void writeLog(String file, String data) throws IOException {
        Files.write(application.resolve("logs").resolve(file), data.getBytes(StandardCharsets.UTF_8));
    }

    private void writeArchive(Path path, String data) throws IOException {
        try (GZIPOutputStream output = new GZIPOutputStream(Files.newOutputStream(path))) {
            output.write(data.getBytes(StandardCharsets.UTF_8));
        }
    }

    private String entry(LocalDate date, String message) {
        return "[" + date + " 12:13:14.567] " + message + "\n";
    }
}
