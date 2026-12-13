package com.weaver.seconddev.hnweaver.common.service.impl;

import com.weaver.common.component.exception.WeaException;
import com.weaver.seconddev.hnweaver.common.exception.ApiParamInvalidException;
import com.weaver.seconddev.hnweaver.common.exception.ConfigurationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 验证日志级别读写遵循属性文件语义，并保留其它服务配置。
 */
class ConfigFileServiceImplTest {
    private static final String LOG_LEVEL_KEY = "logging.level.com.weaver.seconddev";

    @TempDir
    Path directory;

    @Test
    @DisplayName("按 Properties 语义回显和合并重复键，保留注释、续行和其它属性")
    void shouldReplaceDuplicateEntriesWhenSavingLogLevel() throws IOException {
        String preserved = "# 服务配置\\\r\nother.key=one\\\r\n  two\r\n";
        Path file = writeConfig(preserved + "  " + LOG_LEVEL_KEY + " : WARN\r\n"
                + "logging.level.com.weaver.secondde\\u0076 = ER\\\r\n  ROR\r\n"
                + "local.name=测试\r\n");
        ConfigFileServiceImpl service = new ConfigFileServiceImpl(file);

        assertEquals("ERROR", service.getCurrentLogLevel());
        assertEquals("日志级别修改成功: DEBUG", service.updateLogLevel(" debug "));

        assertEquals("DEBUG", service.getCurrentLogLevel());
        assertEquals("DEBUG", readProperties(file).getProperty(LOG_LEVEL_KEY));
        assertEquals("onetwo", readProperties(file).getProperty("other.key"));
        assertEquals(preserved + LOG_LEVEL_KEY + "=DEBUG\r\nlocal.name=测试\r\n", readConfig(file));
    }

    @Test
    @DisplayName("追加新键时完整保留末尾带续行符的原有属性")
    void shouldAppendLogLevelWhenPreviousPropertyEndsWithContinuation() throws IOException {
        Path file = writeConfig("other.key=one\\");
        ConfigFileServiceImpl service = new ConfigFileServiceImpl(file);

        service.updateLogLevel(null);

        Properties properties = readProperties(file);
        assertEquals("INFO", properties.getProperty(LOG_LEVEL_KEY));
        assertEquals("one", properties.getProperty("other.key"));
    }

    @Test
    @DisplayName("原子替换配置时，旧文件内容和文件权限仍可读取")
    void shouldReplaceFileWithoutTruncatingOriginalInode() throws IOException {
        assumeTrue(Files.getFileStore(directory).supportsFileAttributeView("posix"));
        String original = LOG_LEVEL_KEY + "=WARN\nother.key=enabled\n";
        Path file = writeConfig(original);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r-----"));
        Path previous = Files.createLink(directory.resolve("previous.properties"), file);
        ConfigFileServiceImpl service = new ConfigFileServiceImpl(file);

        service.updateLogLevel("DEBUG");

        assertEquals("DEBUG", readProperties(file).getProperty(LOG_LEVEL_KEY));
        assertEquals(original, readConfig(previous));
        assertEquals(Files.getPosixFilePermissions(previous), Files.getPosixFilePermissions(file));
    }

    @Test
    @DisplayName("配置无法解析时保留原文件，并报告读写失败")
    void shouldKeepConfigurationWhenPropertyCannotBeParsed() throws IOException {
        String original = "other.key=\\uINVALID\n";
        Path file = writeConfig(original);
        ConfigFileServiceImpl service = new ConfigFileServiceImpl(file);

        assertThrows(WeaException.class, service::getCurrentLogLevel);
        assertThrows(WeaException.class, () -> service.updateLogLevel("DEBUG"));
        assertEquals(original, readConfig(file));
    }

    @Test
    @DisplayName("拒绝无效日志级别并报告配置文件缺失")
    void shouldRejectInvalidLevelAndReportMissingConfiguration() {
        ConfigFileServiceImpl service = new ConfigFileServiceImpl(directory.resolve("missing.properties"));

        assertThrows(ApiParamInvalidException.class, () -> service.updateLogLevel("TRACE"));
        assertThrows(ConfigurationException.class, service::getCurrentLogLevel);
    }

    private Path writeConfig(String original) throws IOException {
        Path file = directory.resolve("weaver-secondev-service.properties");
        return Files.write(file, original.getBytes(StandardCharsets.UTF_8));
    }

    private String readConfig(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private Properties readProperties(Path file) throws IOException {
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            properties.load(input);
        }
        return properties;
    }
}
