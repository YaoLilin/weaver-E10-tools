/** 验证下载接口的 HTTP 失败与无日志业务提示使用各自的错误信息。 */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

const file = path.resolve(__dirname, '../../main/ecode/开发者工具/utils/logApi.js');

async function loadDownloadApi(response) {
    const context = vm.createContext({URLSearchParams, fetch: async () => response});
    const module = new vm.SourceTextModule(fs.readFileSync(file, 'utf8'), {context});
    const platformUtils = new vm.SyntheticModule(['appInfo'], function () {
        this.setExport('appInfo', () => ({publicUrl: ''}));
    }, {context});
    const platformSdk = new vm.SyntheticModule(['devRequest'], function () {
        this.setExport('devRequest', async () => {});
    }, {context});
    await module.link(name => name === '@weapp/utils' ? platformUtils : platformSdk);
    await module.evaluate();
    return module.namespace.downloadLogs;
}

test('下载接口返回 404 时提示文件或路由不可用', async () => {
    const download = await loadDownloadApi(new Response(
        JSON.stringify({message: '网关通用错误'}), {status: 404}));
    await assert.rejects(download(['sys.log']), /未找到所选日志文件/);
});

test('下载接口返回 200 JSON 时展示无记录的业务提示', async () => {
    const download = await loadDownloadApi(new Response(
        JSON.stringify({message: '日志文件内容为空：sys.log'}), {
            status: 200,
            headers: {'Content-Type': 'application/json;charset=UTF-8'},
        }));
    await assert.rejects(download(['sys.log']), /日志文件内容为空：sys\.log/);
});
