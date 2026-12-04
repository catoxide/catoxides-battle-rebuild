// render.js - spec → RGBA 的纯函数渲染器（零 DOM 零 Electron，Node 可测）
// 纯函数：同 spec 两次渲染逐字节相同；不做插值、不读时间、不做 I/O。
// 复用 texture-editor 的字节 shim（Node=Buffer / 浏览器=Uint8Array），不复制第二份实现。
(function (globalScope) {
'use strict';

const Spec = (typeof require === 'function') ? require('./spec.js') : globalScope.TFSpec;
const Bytes = (typeof require === 'function') ? require('../../texture-editor/core/bytes.js') : globalScope.Bytes;

/** 渲染。spec 须已通过 Spec.validateSpec。返回 {width, height, data: RGBA} */
function render(spec) {
    const [w, h] = spec.canvas;
    const table = Spec.symbolTable(spec);
    const data = Bytes.alloc(w * h * 4);
    for (let y = 0; y < h; y++) {
        const row = spec.rows[y];
        for (let x = 0; x < w; x++) {
            const c = table[row[x]];
            if (!c || c.a === 0) continue; // 透明：Buffer 已清零
            const i = (y * w + x) * 4;
            data[i] = c.r; data[i + 1] = c.g; data[i + 2] = c.b; data[i + 3] = c.a;
        }
    }
    return { width: w, height: h, data };
}

const API = { render };
if (typeof module === 'object' && module.exports) module.exports = API;
if (globalScope) globalScope.TFRender = API;
})(typeof self !== 'undefined' ? self : (typeof globalThis !== 'undefined' ? globalThis : null));
