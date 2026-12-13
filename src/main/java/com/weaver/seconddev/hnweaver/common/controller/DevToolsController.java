package com.weaver.seconddev.hnweaver.common.controller;

import cn.hutool.core.text.CharSequenceUtil;
import cn.hutool.json.JSONUtil;
import com.weaver.common.authority.annotation.WeaPermission;
import com.weaver.common.base.entity.result.WeaResult;
import com.weaver.seconddev.hnweaver.common.domain.param.LogLevelParam;
import com.weaver.seconddev.hnweaver.common.exception.LogFileEmptyException;
import com.weaver.seconddev.hnweaver.common.service.ConfigFileService;
import com.weaver.seconddev.hnweaver.common.service.LogDownloadService;
import com.weaver.teams.domain.user.SimpleEmployee;
import com.weaver.teams.security.context.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.util.List;


/**
 * @author 姚礼林
 * @desc 开发者工具接口
 * @date 2025/9/11
 **/
@RestController
@RequestMapping({"/api/secondev/dev-tools"})
@WeaPermission(publicPermission = true)
@RequiredArgsConstructor
@Slf4j
public class DevToolsController {

    private final ConfigFileService configFileService;
    private final LogDownloadService logDownloadService;

    /**
     * 供系统管理员下载所选文件的当天日志。
     *
     * @param files    所选日志文件名
     * @param response 文件下载响应
     * @throws IOException 无法写入错误响应时抛出
     */
    @GetMapping("/logs/download")
    public void downloadLogs(@RequestParam("files") List<String> files, HttpServletResponse response)
            throws IOException {
        SimpleEmployee user = UserContext.getCurrentUser();
        if (user == null || !user.isAdmin()) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        try {
            logDownloadService.download(files, response);
        } catch (IllegalArgumentException e) {
            log.warn("拒绝无效的日志下载请求");
            response.sendError(HttpServletResponse.SC_BAD_REQUEST);
        } catch (NoSuchFileException e) {
            log.warn("所选日志文件不可用: {}", e.getFile());
            if (!response.isCommitted()) {
                response.reset();
                response.sendError(HttpServletResponse.SC_NOT_FOUND);
            } else {
                throw e;
            }
        } catch (LogFileEmptyException e) {
            log.info("所选日志当天没有记录：{}", e.getMessage());
            // 网关会覆盖 4xx 响应体，业务提示需用 200 返回
            writeMessage(response, HttpServletResponse.SC_OK, e.getMessage());
        } catch (IOException e) {
            log.error("读取或传输当天日志失败", e);
            if (!response.isCommitted()) {
                response.reset();
                response.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            } else {
                throw e;
            }
        }
    }

    /**
     * 供系统管理员修改二开服务的日志级别。
     *
     * @param param  日志级别，留空时使用 INFO
     * @return 修改结果，当前用户无权限时返回业务错误
     */
    @PostMapping("/log-level")
    public WeaResult<String> changeLogLevel(@RequestBody(required = false) LogLevelParam  param) {
        SimpleEmployee user = UserContext.getCurrentUser();
        if (user == null || !user.isAdmin()) {
            return WeaResult.fail("仅系统管理员可以修改二开服务日志级别", true);
        }
        try {
            String logLevel;
            if (param == null) {
                logLevel = "INFO";
            }else {
                // 如果没有传入日志级别，默认为INFO
                logLevel = CharSequenceUtil.isBlank(param.getLevel()) ? "INFO" : param.getLevel();
            }
            String result = configFileService.updateLogLevel(logLevel);
            return WeaResult.success(result);
        } catch (Throwable throwable) {
            log.error("修改日志级别失败，level={}", param == null ? null : param.getLevel(), throwable);
            return WeaResult.fail(throwable.getMessage(), throwable);
        }
    }

    /**
     * 查询属性文件中的二开服务日志级别。
     *
     * @return 日志级别说明，读取失败时返回业务响应中的错误信息
     */
    @GetMapping("/log-level")
    public WeaResult<String> getCurrentLogLevel() {
        try {
            String currentLevel = configFileService.getCurrentLogLevel();
            if (currentLevel != null) {
                return WeaResult.success("当前日志级别: " + currentLevel);
            } else {
                return WeaResult.success("当前日志级别未配置");
            }
        } catch (Throwable throwable) {
            log.error("获取当前日志级别失败", throwable);
            return WeaResult.fail(throwable.getMessage(), throwable);
        }
    }

    /** 以 JSON 返回可展示的提示，供下载脚本读取。 */
    private void writeMessage(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(JSONUtil.createObj().set("message", message).toString());
    }
}
