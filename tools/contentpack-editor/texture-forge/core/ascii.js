// ascii.js - 把 spec 渲染成字符矩阵（纯函数；无图环境 / 快速形状对比用）
//
// 每个不透明像素 → 0-9（按 Oklab L 固定分档，跨图可比）；透明 → '.'。
// diff 用来对比两张图的形状/明暗分布（相同 '.'，不同 '#'）。
(function (globalScope) {
'use strict';

const Color = (typeof require === 'function') ? require('./color.js') : globalScope.TFColor;
const Spec = (typeof require === 'function') ? require('./spec.js') : globalScope.TFSpec;

/** spec → string[]（每行一个字符串，0=最暗 9=最亮） */
function toAscii(spec) {
    Spec.validateSpec(spec);
    const table = Spec.symbolTable(spec);
    const [w, h] = spec.canvas;
    const rows = [];
    for (let y = 0; y < h; y++) {
        let row = '';
        for (let x = 0; x < w; x++) {
            const c = table[spec.rows[y][x]];
            if (!c || c.a === 0) { row += '.'; continue; }
            const L = Color.luminance(c);
            row += String(Math.max(0, Math.min(9, Math.round(L * 9))));
        }
        rows.push(row);
    }
    return rows;
}

/**
 * 两张 ascii 图对比。
 * @returns {{rows:string[], changed:number, sameSize:boolean}}
 */
function diff(a, b) {
    const h = Math.max(a.length, b.length);
    const rows = [];
    let changed = 0;
    let sameSize = a.length === b.length && a.every((r, i) => r.length === (b[i] || '').length);
    for (let y = 0; y < h; y++) {
        const ra = a[y] || '';
        const rb = b[y] || '';
        const w = Math.max(ra.length, rb.length);
        let line = '';
        for (let x = 0; x < w; x++) {
            const ca = ra[x] || ' ';
            const cb = rb[x] || ' ';
            if (ca === cb) line += ca === '.' ? '.' : '·';
            else { line += '#'; changed++; }
        }
        rows.push(line);
    }
    return { rows, changed, sameSize };
}

const API = { toAscii, diff };
if (typeof module === 'object' && module.exports) module.exports = API;
if (globalScope) globalScope.TFAscii = API;
})(typeof self !== 'undefined' ? self : (typeof globalThis !== 'undefined' ? globalThis : null));
