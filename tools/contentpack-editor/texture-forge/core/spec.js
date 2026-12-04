// spec.js - 像素贴图 spec 的解析 + 响亮校验（纯函数，零 DOM 零 Electron）
//
// 设计：AI 逐像素决定颜色/透明度，但产物是**文档**不是 PNG。
//   canvas  = [宽,高]
//   palette = { 单字符: "#RRGGBB" | "#RRGGBBAA" | null }
//   rows    = 高条字符串，每条宽个字符；字符必须出现在 palette 里
// 渲染是纯函数（render.js），同 spec 两次渲染逐字节相同；PNG 只是派生物。
//
// 为什么用字符画：一张 16×16 贴图 ≈ 300~500 字节（≈150~400 token），可 diff、可评审、可回退；
// 直接让 AI 吐 PNG/base64 则不可评审，且违反仓库「AI 改文档不改画面」的纪律。
(function (globalScope) {
'use strict';

const Color = (typeof require === 'function') ? require('./color.js') : globalScope.TFColor;

const MAX_SIDE = 256;          // 单边上限（字符画再大就不适合当文档了）
const MAX_PIXELS = 65536;      // 总像素上限
const MAX_PALETTE = 94;        // 可打印 ASCII 单字符上限（实际 import 只用 62 色 + 透明）
// 合法符号：可打印 ASCII，排除空格、双引号、反斜杠（避免 JSON 转义歧义与行内对齐困难）
const SYMBOL_RE = /^[!\x23-\x5B\x5D-\x7E]$/;
const NS_RE = /^[a-z0-9_.-]+$/;
const PATH_RE = /^[a-z0-9_.\/-]+$/;
const SHA1_RE = /^[0-9a-f]{40}$/;
const ALPHA_MODES = ['binary', 'translucent'];
const KINDS = ['item', 'block', 'gui'];

function fail(msg) { throw new Error('spec: ' + msg); }
const isInt = (v) => Number.isInteger(v);

/** 解析（字符串→JSON）+ 基本形状校验。返回 spec 对象（未做深度校验）。 */
function parseSpec(input) {
    let spec = input;
    if (typeof input === 'string') {
        try { spec = JSON.parse(input); } catch (e) { fail('JSON 解析失败: ' + e.message); }
    }
    if (!spec || typeof spec !== 'object' || Array.isArray(spec)) fail('须为对象');
    if (spec.schema !== 1) fail('schema 必须为 1');
    if (!Array.isArray(spec.canvas) || spec.canvas.length !== 2 || !spec.canvas.every((v) => isInt(v) && v > 0)) {
        fail('canvas 须为 [正整数宽, 正整数高]');
    }
    if (spec.canvas[0] > MAX_SIDE || spec.canvas[1] > MAX_SIDE) fail('canvas 单边不能超过 ' + MAX_SIDE + '（得到 ' + spec.canvas.join('×') + '）');
    if (spec.canvas[0] * spec.canvas[1] > MAX_PIXELS) fail('canvas 总像素不能超过 ' + MAX_PIXELS);
    if (!spec.palette || typeof spec.palette !== 'object' || Array.isArray(spec.palette)) fail('palette 须为 {符号: 颜色} 对象');
    if (!Array.isArray(spec.rows)) fail('rows 须为字符串数组');
    return spec;
}

/** 完整校验；非法直接抛错（错误带 rows[i][j] / palette["x"] 定位）。返回 spec。 */
function validateSpec(spec) {
    parseSpec(spec);
    const [w, h] = spec.canvas;

    // ---- palette ----
    const keys = Object.keys(spec.palette);
    if (keys.length === 0) fail('palette 不能为空');
    if (keys.length > MAX_PALETTE) fail('palette 最多 ' + MAX_PALETTE + ' 个符号（得到 ' + keys.length + '）');
    for (const k of keys) {
        if (!SYMBOL_RE.test(k)) fail('palette 键 "' + k + '" 非法：须为单个可打印字符，且不能是空格/双引号/反斜杠');
        Color.parseColor(spec.palette[k], 'palette["' + k + '"]');
    }

    // ---- rows ----
    if (spec.rows.length !== h) fail('rows 有 ' + spec.rows.length + ' 行，canvas 高为 ' + h);
    spec.rows.forEach((row, y) => {
        if (typeof row !== 'string') fail('rows[' + y + '] 须为字符串');
        if (row.length !== w) fail('rows[' + y + '] 长度 ' + row.length + '，应为 ' + w);
        for (let x = 0; x < w; x++) {
            const ch = row[x];
            if (!(ch in spec.palette)) fail('rows[' + y + '][' + x + '] 符号 "' + ch + '" 不在 palette 中');
        }
    });

    // ---- alpha 策略 ----
    if (spec.alpha !== undefined && !ALPHA_MODES.includes(spec.alpha)) {
        fail('alpha 只能是 ' + ALPHA_MODES.join(' / ') + '（得到 ' + JSON.stringify(spec.alpha) + '）');
    }
    const alphaMode = spec.alpha || 'binary';
    if (alphaMode === 'binary') {
        for (const k of keys) {
            const c = Color.parseColor(spec.palette[k]);
            if (c && c.a !== 0 && c.a !== 255) {
                fail('palette["' + k + '"]=' + spec.palette[k] + ' 是半透明色，但 alpha="binary"。'
                    + '需要半透明请写 "alpha": "translucent"，并给方块模型加 render_type=translucent'
                    + '（cutout 会把 a>=0.1 压成不透明，见 1.21.1 rendertype_cutout.fsh）');
            }
        }
    }

    // ---- target（可选：写进包时的落点） ----
    if (spec.target !== undefined) {
        const t = spec.target;
        if (!t || typeof t !== 'object' || Array.isArray(t)) fail('target 须为对象');
        if (t.namespace !== undefined && !NS_RE.test(String(t.namespace))) fail('target.namespace 非法（小写字母/数字/_/-/.）: ' + t.namespace);
        if (t.kind !== undefined && !KINDS.includes(t.kind)) fail('target.kind 只能是 ' + KINDS.join(' / ') + '（得到 ' + t.kind + '）');
        if (t.name !== undefined) {
            const n = String(t.name);
            if (!PATH_RE.test(n) || n.split('/').some((s) => s === '' || s === '.' || s === '..')) {
                fail('target.name 非法（小写字母/数字/_/-/./ 子目录，且不得含 ..）: ' + n);
            }
        }
    }

    // ---- source（可选：色板来源指纹，用于追溯） ----
    if (spec.source !== undefined) {
        const s = spec.source;
        if (!s || typeof s !== 'object' || Array.isArray(s)) fail('source 须为对象');
        if (s.texture !== undefined && (typeof s.texture !== 'string' || !s.texture.trim())) fail('source.texture 须为非空字符串');
        if (s.sha1 !== undefined && !SHA1_RE.test(String(s.sha1))) fail('source.sha1 须为 40 位小写十六进制');
    }

    return spec;
}

/** 符号 → 颜色对象（null = 透明）。调用前须 validateSpec。 */
function symbolTable(spec) {
    const table = {};
    for (const k of Object.keys(spec.palette)) table[k] = Color.parseColor(spec.palette[k]);
    return table;
}

/** 每个符号的实际使用次数（未使用的符号也在表里，值为 0） */
function usedSymbols(spec) {
    const out = {};
    for (const k of Object.keys(spec.palette)) out[k] = 0;
    for (const row of spec.rows) for (let x = 0; x < row.length; x++) out[row[x]]++;
    return out;
}

const API = {
    MAX_SIDE, MAX_PIXELS, MAX_PALETTE, SYMBOL_RE, ALPHA_MODES, KINDS,
    parseSpec, validateSpec, symbolTable, usedSymbols,
};
if (typeof module === 'object' && module.exports) module.exports = API;
if (globalScope) globalScope.TFSpec = API;
})(typeof self !== 'undefined' ? self : (typeof globalThis !== 'undefined' ? globalThis : null));
