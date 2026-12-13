import {devRequest} from '@weapp/ecodesdk';
import {appInfo} from '@weapp/utils';

const LOG_API = '/api/secondev/dev-tools/log-level';
export const LOG_LEVELS = ['DEBUG', 'INFO', 'WARN', 'ERROR'];

/**
 * 调用日志配置接口，统一处理 WeaResult 业务失败与异常响应。
 * @param {Object} options devRequest 请求参数。
 * @returns {Promise<string>} 接口返回的配置说明或保存结果。
 */
async function requestLogLevel(options) {
    console.debug('ecodeId:${appId}，开发者工具日志接口请求', options);
    const result = await devRequest({url: LOG_API, ...options});
    console.debug('ecodeId:${appId}，开发者工具日志接口响应', result);
    const succeeded = result && result.status === true;
    if (!succeeded) {
        throw new Error((result && result.msg) || '日志接口请求失败');
    }
    const validData = typeof result.data === 'string' && result.data.trim().length > 0;
    if (!validData) {
        throw new Error('日志接口返回的数据格式不正确');
    }
    return result.data;
}

/** @returns {Promise<string>} 当前日志级别配置说明。 */
export function getLogLevel() {
    return requestLogLevel({method: 'GET'});
}

/**
 * 保存日志级别配置。
 * @param {string} level 后端支持的日志级别。
 * @returns {Promise<string>} 保存结果。
 */
export function saveLogLevel(level) {
    if (!LOG_LEVELS.includes(level)) {
        return Promise.reject(new Error('请选择有效的日志级别'));
    }
    return requestLogLevel({method: 'POST', data: {level}});
}

/**
 * 下载服务端返回的日志附件，并将 HTTP 错误转换为页面提示。
 * @param {string[]} files 所选日志文件名。
 * @returns {Promise<void>} 浏览器已收到下载内容。
 */
export async function downloadLogs(files) {
    const {publicUrl} = appInfo('@weapp/ecodesdk');
    const params = new URLSearchParams();
    files.forEach(file => params.append('files', file));
    const response = await fetch(`${publicUrl}/api/secondev/dev-tools/logs/download?${params}`);
    const messages = {
        400: '请选择有效的日志文件',
        401: '请登录后重试',
        403: '请使用系统管理员账号获取日志',
        404: '未找到所选日志文件，请检查文件是否存在及下载接口是否已部署',
    };
    const disposition = response.headers.get('Content-Disposition') || '';
    const fileName = disposition.match(/^attachment;\s*filename="([\w.-]+)"$/i);
    if (!response.ok || !fileName) {
        // 网关可能覆盖 HTTP 错误响应。当天无记录的业务提示通过 200 JSON 返回。
        const message = response.ok ? await readMessage(response) : messages[response.status];
        throw new Error(message || '日志下载失败，请稍后重试');
    }

    const objectUrl = URL.createObjectURL(await response.blob());
    const link = document.createElement('a');
    link.href = objectUrl;
    link.download = fileName[1];
    document.body.appendChild(link);
    try {
        link.click();
    } finally {
        link.remove();
        window.setTimeout(() => URL.revokeObjectURL(objectUrl), 1000);
    }
}

/**
 * 从 Controller 返回的说明文字解析可选日志级别。
 * @param {string} description 当前配置说明。
 * @returns {string} 支持的日志级别；未配置或不支持时返回空字符串。
 */
export function parseLogLevel(description) {
    const match = description.match(/^当前日志级别:\s*(DEBUG|INFO|WARN|ERROR)\s*$/i);
    return match ? match[1].toUpperCase() : '';
}

/**
 * 读取接口返回的 JSON 提示文字。
 * @param {Response} response 下载接口响应。
 * @returns {Promise<string>} 可展示的提示；非 JSON 响应返回空字符串。
 */
async function readMessage(response) {
    const contentType = response.headers.get('Content-Type') || '';
    if (!contentType.includes('application/json')) {
        return '';
    }
    try {
        const result = await response.json();
        return result.message || '';
    } catch (error) {
        return '';
    }
}
