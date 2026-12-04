// errText.js - 把各种错误形态变成可读文本（Electron 原生 + DSH 宿主桥共用）
//
// 背景：DSH 的 CPE 插件把 IPC 失败包成 { ok:false, error:{ code, message } }，
// 直接 `'...' + r.error` 会显示成 "[object Object]"（真实发生过）。
// 统一走这里：string / Error / {message} / 任意对象 都能给出一句人话。
(function () {
    'use strict';

    function errText(e) {
        if (e === null || e === undefined) return '';
        if (typeof e === 'string') return e;
        if (typeof e === 'number' || typeof e === 'boolean') return String(e);
        if (e.message) return String(e.message);
        try { return JSON.stringify(e); } catch { return String(e); }
    }

    /** 针对"实例是旧版本 / 宿主桥断了"这类情况给一句可操作的提示；其它情况返回空串 */
    function errHint(e) {
        const code = e && e.code;
        if (code === 'unknown-channel' || code === 'transport') {
            return '（当前编辑器实例没有这个命令：在 DSH 侧栏重启一次 ContentPack Editor 再试）';
        }
        return '';
    }

    window.errText = errText;
    window.errHint = errHint;
})();
