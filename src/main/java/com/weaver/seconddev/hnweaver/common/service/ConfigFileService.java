package com.weaver.seconddev.hnweaver.common.service;

import com.weaver.common.component.exception.WeaException;
import com.weaver.seconddev.hnweaver.common.exception.ConfigurationException;

/**
 * @author 姚礼林
 * @desc 配置文件服务接口
 * @date 2025/9/11
 **/
public interface ConfigFileService {

    /**
     * 修改日志级别配置。
     *
     * @param logLevel 日志级别（DEBUG、INFO、WARN、ERROR），留空时使用 INFO
     * @return 修改结果
     * @throws ConfigurationException 配置文件不存在
     * @throws WeaException           配置文件无法解析或保存
     */
    String updateLogLevel(String logLevel) throws WeaException;

    /**
     * 获取当前日志级别配置。
     *
     * @return 当前日志级别，配置文件中没有对应属性时返回 null
     * @throws ConfigurationException 配置文件不存在
     * @throws WeaException           配置文件无法读取或解析
     */
    String getCurrentLogLevel();

    /**
     * 验证日志级别是否有效
     * @param level 日志级别
     * @return 是否有效
     */
    boolean isValidLogLevel(String level);
}
