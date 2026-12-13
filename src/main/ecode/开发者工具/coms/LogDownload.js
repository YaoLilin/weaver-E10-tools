import React, {useState} from 'react';
import {Button, Checkbox} from '@weapp/ui';
import {downloadLogs} from '../utils/logApi';
import {styles} from '../styles/layout';

const LOG_FILE_OPTIONS = ['sys-seconddev.log', 'sys-seconddev-err.log', 'sys.log', 'sys-err.log']
    .map(file => ({id: file, value: file, content: file}));

/**
 * 选择并下载当天的日志文件。
 * @returns {React.ReactElement} 日志文件选项和下载操作。
 */
export default function LogDownload() {
    const [files, setFiles] = useState([]);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState('');

    /** 保存复选框组当前勾选的文件，并清除上次下载错误。 */
    function selectFiles(selectedFiles) {
        setFiles(selectedFiles);
        setError('');
    }

    /** 请求所选文件，并显示下载失败的原因。 */
    async function submit() {
        setBusy(true);
        setError('');
        try {
            await downloadLogs(files);
        } catch (requestError) {
            console.error('ecodeId:${appId}，开发者工具获取日志失败', requestError);
            setError(requestError.message || '获取日志失败，请稍后重试');
        } finally {
            setBusy(false);
        }
    }

    return (
        <section className="appid-${appId} seconddev-ecode" style={styles.download} aria-busy={busy}>
            <h2 id="dev-tools-download-heading">当天日志</h2>
            <div role="group" aria-labelledby="dev-tools-download-heading">
                <Checkbox
                    className="appid-${appId} seconddev-ecode"
                    groupClassName="appid-${appId} seconddev-ecode"
                    groupStyle={styles.logFiles}
                    data={LOG_FILE_OPTIONS}
                    value={files}
                    onChange={selectFiles}
                    disabled={busy}
                />
            </div>
            <Button
                className="appid-${appId} seconddev-ecode"
                type="primary"
                disabled={busy || files.length === 0}
                onClick={submit}
            >
                {busy ? '正在获取日志…' : '获取日志'}
            </Button>
            {error && <p role="alert" style={styles.error}>{error}</p>}
        </section>
    );
}
