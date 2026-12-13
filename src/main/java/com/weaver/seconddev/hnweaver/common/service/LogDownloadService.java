package com.weaver.seconddev.hnweaver.common.service;

import com.weaver.seconddev.hnweaver.common.exception.LogFileEmptyException;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.input.BoundedInputStream;
import org.springframework.stereotype.Service;

import javax.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 从活跃日志和同日归档提取当天记录，并下载日志文件或 ZIP。
 */
@Service
@Slf4j
public class LogDownloadService {
    private static final List<String> ALLOWED_FILES = Arrays.asList(
            "sys-seconddev.log", "sys-seconddev-err.log", "sys.log", "sys-err.log");
    private static final Pattern RECORD_START = Pattern.compile(
            "^\\[?(\\d{4}-\\d{2}-\\d{2})[ T]\\d{2}:\\d{2}:\\d{2}");

    private final Clock clock;

    /**
     * 使用服务器时钟确定下载日期。
     */
    public LogDownloadService() {
        this(Clock.systemDefaultZone());
    }

    LogDownloadService(Clock clock) {
        this.clock = clock;
    }

    /**
     * 按服务器日期生成下载快照，再发送有内容的日志。
     *
     * @param requestedFiles 所选日志文件名
     * @param response       文件下载响应
     * @throws IOException          所选日志不存在、不可读或响应写入失败
     * @throws LogFileEmptyException 所选日志均没有当天记录
     */
    public void download(List<String> requestedFiles, HttpServletResponse response)
            throws IOException, LogFileEmptyException {
        if (requestedFiles == null || requestedFiles.isEmpty() || !ALLOWED_FILES.containsAll(requestedFiles)) {
            throw new IllegalArgumentException("请选择支持的日志文件");
        }

        Set<String> names = new LinkedHashSet<>(requestedFiles);
        String today = LocalDate.now(clock).toString();
        Path logDirectory = resolveLogDirectory();
        Path snapshotDirectory = Files.createTempDirectory("e10-log-download-");
        try {
            List<String> available = new ArrayList<>(names.size());
            List<String> empty = new ArrayList<>(names.size());
            for (String name : names) {
                Path snapshot = snapshotDirectory.resolve(name);
                createSnapshot(logDirectory, name, today, snapshot);
                if (Files.size(snapshot) > 0) {
                    available.add(name);
                } else {
                    empty.add(name);
                }
            }
            if (available.isEmpty()) {
                throw new LogFileEmptyException("日志文件内容为空：" + String.join("、", empty));
            }
            writeDownload(response, snapshotDirectory, available, today);
        } finally {
            for (String name : names) {
                deleteSnapshot(snapshotDirectory.resolve(name));
            }
            deleteSnapshot(snapshotDirectory);
        }
    }

    private Path resolveLogDirectory() {
        String configuredPath = System.getProperty("log.path");
        if (configuredPath != null && !configuredPath.isEmpty()) {
            return Paths.get(configuredPath);
        }
        // 保留现有 E10 实例通过 catalina.base 定位应用日志目录的方式。
        String catalinaBase = System.getProperty("catalina.base");
        if (catalinaBase != null) {
            return Paths.get(catalinaBase, "logs");
        }
        Path workingDirectory = Paths.get(System.getProperty("user.dir"));
        Path platformDefault = workingDirectory.resolve("..").resolve("logs").normalize();
        return Files.isDirectory(platformDefault) ? platformDefault : workingDirectory.resolve("logs");
    }

    private void createSnapshot(Path directory, String name, String today, Path snapshot) throws IOException {
        List<Path> archives = findArchives(directory, name, today);
        try (SeekableByteChannel activeLog = openActiveLog(directory.resolve(name));
             BufferedWriter writer = Files.newBufferedWriter(snapshot, StandardCharsets.UTF_8)) {
            if (archives.isEmpty() && activeLog == null) {
                throw new NoSuchFileException(name);
            }
            long activeLength = activeLog == null ? 0 : activeLog.size();
            for (Path archive : archives) {
                try (SeekableByteChannel archiveLog = Files.newByteChannel(archive, LinkOption.NOFOLLOW_LINKS)) {
                    appendToday(archiveLog, archiveLog.size(), true, today, writer);
                }
            }
            if (activeLength > 0) {
                appendToday(activeLog, activeLength, false, today, writer);
            }
        }
    }

    private SeekableByteChannel openActiveLog(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        try {
            return Files.newByteChannel(path, LinkOption.NOFOLLOW_LINKS);
        } catch (NoSuchFileException e) {
            return null;
        }
    }

    private List<Path> findArchives(Path directory, String name, String today) throws IOException {
        String prefix = name.substring(0, name.length() - ".log".length()) + "-" + today + "-";
        Pattern archiveName = Pattern.compile(Pattern.quote(prefix) + "[1-9][0-9]*\\.log\\.gz");
        List<Path> archives = new ArrayList<>();
        try (DirectoryStream<Path> paths = Files.newDirectoryStream(directory, prefix + "*.log.gz")) {
            for (Path path : paths) {
                boolean matches = archiveName.matcher(path.getFileName().toString()).matches();
                if (matches && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    archives.add(path);
                }
            }
        } catch (NoSuchFileException e) {
            throw new NoSuchFileException(name);
        } catch (DirectoryIteratorException e) {
            throw e.getCause();
        }
        // 索引是无前导零的十进制数。先比较长度，再比较名称，确保 2 在 10 前。
        archives.sort(Comparator.comparingInt((Path path) -> path.getFileName().toString().length())
                .thenComparing(path -> path.getFileName().toString()));
        return archives;
    }

    private void appendToday(SeekableByteChannel channel, long length, boolean compressed, String today,
                             BufferedWriter writer) throws IOException {
        InputStream bounded = new BoundedInputStream(Channels.newInputStream(channel), length);
        InputStream content = compressed ? new GZIPInputStream(bounded) : bounded;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(content, StandardCharsets.UTF_8))) {
            copyTodayRecords(reader, today, writer);
        }
    }

    private void copyTodayRecords(BufferedReader reader, String today, BufferedWriter writer) throws IOException {
        boolean includeRecord = false;
        String line;
        while ((line = reader.readLine()) != null) {
            Matcher timestamp = RECORD_START.matcher(line);
            if (timestamp.find()) {
                includeRecord = today.equals(timestamp.group(1));
            }
            if (includeRecord) {
                writer.write(line);
                writer.write('\n');
            }
        }
    }

    private void writeDownload(HttpServletResponse response, Path snapshotDirectory, List<String> names, String today)
            throws IOException {
        boolean singleFile = names.size() == 1;
        String fileName = singleFile ? names.get(0) : "logs-" + today + ".zip";
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Content-Disposition", "attachment; filename=\"" + fileName + "\"");
        response.setContentType(singleFile ? "application/octet-stream" : "application/zip");
        if (singleFile) {
            Path snapshot = snapshotDirectory.resolve(fileName);
            response.setContentLengthLong(Files.size(snapshot));
            Files.copy(snapshot, response.getOutputStream());
            return;
        }
        try (ZipOutputStream zip = new ZipOutputStream(response.getOutputStream())) {
            for (String name : names) {
                zip.putNextEntry(new ZipEntry(name));
                Files.copy(snapshotDirectory.resolve(name), zip);
                zip.closeEntry();
            }
        }
    }

    private void deleteSnapshot(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("清理日志下载临时文件失败，文件名={}", path.getFileName(), e);
        }
    }
}
