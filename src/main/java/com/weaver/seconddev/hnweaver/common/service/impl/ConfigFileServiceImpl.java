package com.weaver.seconddev.hnweaver.common.service.impl;

import com.weaver.common.component.exception.WeaException;
import com.weaver.seconddev.hnweaver.common.exception.ApiParamInvalidException;
import com.weaver.seconddev.hnweaver.common.exception.ConfigurationException;
import com.weaver.seconddev.hnweaver.common.service.ConfigFileService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 读取和修改二开服务属性文件中的日志级别。
 */
@Service
@Slf4j
public class ConfigFileServiceImpl implements ConfigFileService {
    private static final String CONFIG_PATH =
            "webapps/ROOT/WEB-INF/classes/weaver/config/config-center/weaver-secondev-service.properties";
    private static final String LOG_LEVEL_KEY = "logging.level.com.weaver.seconddev";
    private static final List<String> LOG_LEVELS = Arrays.asList("DEBUG", "INFO", "WARN", "ERROR");
    private static final Pattern LINE = Pattern.compile("([^\\r\\n]*)(\\r\\n|[\\r\\n]|$)");

    private final Path configFile;

    /**
     * 根据二开服务的临时目录定位属性文件。
     */
    public ConfigFileServiceImpl() {
        this(Paths.get(System.getProperty("java.io.tmpdir")).toAbsolutePath()
                .resolve("..").normalize().resolve(CONFIG_PATH));
    }

    ConfigFileServiceImpl(Path configFile) {
        this.configFile = configFile;
    }

    @Override
    public synchronized String updateLogLevel(String logLevel) {
        String level = logLevel == null || logLevel.trim().isEmpty() ? "INFO" : normalizeLevel(logLevel);
        if (!LOG_LEVELS.contains(level)) {
            throw new ApiParamInvalidException("无效的日志级别，支持 DEBUG、INFO、WARN、ERROR");
        }

        try {
            Path target = resolveConfigFile();
            String content = new String(Files.readAllBytes(target), StandardCharsets.ISO_8859_1);
            String updated = replaceLogLevel(content, level);
            writeAtomically(target, updated);
            log.info("已保存二开服务日志级别，level={}", level);
            return "日志级别修改成功: " + level;
        } catch (IOException | IllegalArgumentException e) {
            throw new WeaException("无法保存二开服务日志级别配置", e);
        }
    }

    @Override
    public String getCurrentLogLevel() {
        try (InputStream input = Files.newInputStream(resolveConfigFile())) {
            Properties properties = new Properties();
            properties.load(input);
            return properties.getProperty(LOG_LEVEL_KEY);
        } catch (IOException | IllegalArgumentException e) {
            throw new WeaException("无法读取二开服务日志级别配置", e);
        }
    }

    @Override
    public boolean isValidLogLevel(String level) {
        return level != null && LOG_LEVELS.contains(normalizeLevel(level));
    }

    private String normalizeLevel(String level) {
        return level.trim().toUpperCase(Locale.ROOT);
    }

    private Path resolveConfigFile() throws IOException {
        try {
            // 解析已部署的配置软链接，以便原子替换实际文件时保留链接本身。
            return configFile.toRealPath();
        } catch (NoSuchFileException e) {
            throw new ConfigurationException("找不到二开服务属性文件");
        }
    }

    /**
     * 逐条解析逻辑属性行，保留其它属性、注释和它们原有的换行符。
     */
    private String replaceLogLevel(String content, String level) throws IOException {
        String replacement = LOG_LEVEL_KEY + "=" + level;
        Matcher lines = LINE.matcher(content);
        StringBuilder updated = new StringBuilder(content.length());
        StringBuilder property = new StringBuilder();
        boolean replaced = false;
        String lineEnding = "";
        while (lines.find() && lines.start() < lines.end()) {
            String line = lines.group(1);
            String ending = lines.group(2);
            if (lineEnding.isEmpty() && !ending.isEmpty()) {
                lineEnding = ending;
            }
            boolean startsProperty = property.length() == 0;
            property.append(lines.group());
            if (lines.end() < content.length() && continuesProperty(line, startsProperty)) {
                continue;
            }
            if (!isLogLevelProperty(property)) {
                updated.append(property);
            } else if (!replaced) {
                updated.append(replacement).append(ending);
                replaced = true;
            }
            property.setLength(0);
        }
        if (!replaced) {
            appendLogLevel(updated, replacement, lineEnding.isEmpty() ? System.lineSeparator() : lineEnding);
        }
        return updated.toString();
    }

    private boolean continuesProperty(String line, boolean startsProperty) {
        if (startsProperty && (line.trim().startsWith("#") || line.trim().startsWith("!"))) {
            return false;
        }
        int index = line.length() - 1;
        while (index >= 0 && line.charAt(index) == '\\') {
            index--;
        }
        return (line.length() - index - 1) % 2 == 1;
    }

    private boolean isLogLevelProperty(StringBuilder property) throws IOException {
        Properties parsed = new Properties();
        parsed.load(new StringReader(property.toString()));
        return parsed.containsKey(LOG_LEVEL_KEY);
    }

    private void appendLogLevel(StringBuilder content, String replacement, String lineEnding) {
        if (content.length() > 0) {
            char lastCharacter = content.charAt(content.length() - 1);
            if (lastCharacter != '\n' && lastCharacter != '\r') {
                content.append(lineEnding);
            }
            // 最后一项可能以续行符结束，空行用来终止该项。
            content.append(lineEnding);
        }
        content.append(replacement).append(lineEnding);
    }

    private void writeAtomically(Path target, String content) throws IOException {
        Path stagingDirectory = Files.createTempDirectory(target.getParent(), ".e10-log-level-");
        Path staged = stagingDirectory.resolve(target.getFileName());
        try {
            Files.copy(target, staged, StandardCopyOption.COPY_ATTRIBUTES);
            Files.write(staged, content.getBytes(StandardCharsets.ISO_8859_1));
            Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            deleteStagedFile(staged);
            deleteStagedFile(stagingDirectory);
        }
    }

    private void deleteStagedFile(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("清理日志级别临时文件失败，文件名={}", path.getFileName(), e);
        }
    }
}
