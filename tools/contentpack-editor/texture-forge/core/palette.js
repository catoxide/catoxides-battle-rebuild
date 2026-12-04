// palette.js - 从参考贴图抽色板（纯函数：吃已解码的 RGBA，不碰文件）
//
// 用途：AI 画新贴图前，先拿一张原版/其它 mod 的贴图当色表参考，
// 在这个受限色板里选色 → 从结构上避免"颜色混乱"，而不是画完再报错。
(function (globalScope) {
'use strict';

const Color = (typeof require === 'function') ? require('./color.js') : globalScope.TFColor;

// 符号池：'.'=透明，其余 62 个（0-9a-zA-Z）。与 import.js 共用。
const SYMBOLS = '.' + '0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ';
const MAX_COLORS = SYMBOLS.length - 1; // 62（不含透明）

const rgbaKey = (c) => ((c.r << 24) | (c.g << 16) | (c.b << 8) | c.a) >>> 0;

/**
 * 统计色板。
 * @param {{width:number,height:number,data:Uint8Array|Buffer}} image
 * @param {{top?:number, ramp?:boolean, transparent?:boolean}} [opts]
 * @returns {{distinct:number, total:number, transparentCount:number,
 *            entries:Array<{sym:string|null, hex:string|null, rgba:object, count:number, L:number}>}}
 */
function extractPalette(image, opts = {}) {
    const { width, height, data } = image;
    const freq = new Map(); // key → {rgba,count,first}
    let transparentCount = 0;
    for (let i = 0; i < width * height; i++) {
        const c = { r: data[i * 4], g: data[i * 4 + 1], b: data[i * 4 + 2], a: data[i * 4 + 3] };
        if (c.a === 0) { transparentCount++; continue; }
        const k = rgbaKey(c);
        const e = freq.get(k);
        if (e) e.count++;
        else freq.set(k, { rgba: c, count: 1, first: i });
    }
    let entries = [...freq.values()].map((e) => ({
        rgba: e.rgba,
        hex: Color.formatColor(e.rgba),
        count: e.count,
        first: e.first,
        L: Color.luminance(e.rgba),
    }));
    entries.sort(opts.ramp
        ? (a, b) => (a.L - b.L) || (a.first - b.first)
        : (a, b) => (b.count - a.count) || (a.first - b.first));
    if (typeof opts.top === 'number' && opts.top > 0) entries = entries.slice(0, opts.top);
    if (opts.transparent) {
        entries.push({ rgba: { r: 0, g: 0, b: 0, a: 0 }, hex: null, count: transparentCount, first: -1, L: 0 });
    }
    // 分配建议符号（调用方可以不用，但直接抄进 spec 最省事）
    let si = 0;
    for (const e of entries) e.sym = e.hex === null ? '.' : SYMBOLS[++si];
    return {
        distinct: freq.size,
        total: width * height,
        transparentCount,
        entries: entries.map((e) => ({ sym: e.sym, hex: e.hex, rgba: e.rgba, count: e.count, L: Number(e.L.toFixed(4)) })),
    };
}

/** 前 n 个可用符号（'.' 在前，表示透明） */
function suggestSymbols(n) { return SYMBOLS.slice(0, n).split(''); }

// ============================================================
// 多来源色板：合并 / N 级 ramp / 覆盖报告（--from a,b --ramp N --gaps）
// ============================================================

/** 去重（Oklab 距离 < 0.008 视为同色，保留先出现的） */
function dedupe(colors) {
    const out = [];
    for (const c of colors) {
        if (!out.some((o) => Color.deltaE(o, c) < 0.008)) out.push(c);
    }
    return out;
}

/**
 * 多条参考色板合并成一条 N 级 ramp。
 * @param {string[]} hexes 任意来源的 hex（大小写不限）
 * @param {number} [n] 目标级数（缺省 = 全部去重后按明度排序）
 * @returns {Array<{hex:string, L:number}>} 暗 → 亮
 */
function buildRamp(hexes, n) {
    const colors = dedupe((hexes || []).map((h) => Color.parseColor(h)).filter(Boolean));
    const sorted = colors.map((c) => ({ hex: Color.formatColor(c), L: Color.luminance(c) }))
        .sort((a, b) => a.L - b.L);
    if (!n || n >= sorted.length) return sorted;
    if (n < 1) return [];
    const out = [];
    for (let i = 0; i < n; i++) {
        const idx = n === 1 ? 0 : Math.round(i * (sorted.length - 1) / (n - 1));
        out.push(sorted[idx]);
    }
    return out;
}

/**
 * 色板覆盖报告：亮部/暗部/中间调有没有、相邻级差是否均匀。
 * @param {string[]} hexes
 * @returns {{count:number, Lmin:number, Lmax:number, bands:object, adjacent:number[],
 *            minDE:number, maxDE:number, notes:string[]}}
 */
function coverage(hexes) {
    const ramp = buildRamp(hexes);
    const bands = { dark: 0, midDark: 0, mid: 0, midLight: 0, light: 0 };
    for (const e of ramp) {
        if (e.L < 0.2) bands.dark++;
        else if (e.L < 0.4) bands.midDark++;
        else if (e.L < 0.6) bands.mid++;
        else if (e.L < 0.8) bands.midLight++;
        else bands.light++;
    }
    const adjacent = [];
    for (let i = 1; i < ramp.length; i++) {
        adjacent.push(Number(Color.deltaE(Color.parseColor(ramp[i - 1].hex), Color.parseColor(ramp[i].hex)).toFixed(4)));
    }
    const notes = [];
    if (!ramp.length) notes.push('色板为空');
    if (ramp.length && bands.dark === 0) notes.push('缺暗部（L<0.2）：轮廓/阴影起不来，建议再取一张深色参考');
    if (ramp.length && bands.light === 0) notes.push('缺亮部（L>0.8）：高光起不来，建议再取一张亮色参考');
    if (ramp.length >= 3 && bands.mid + bands.midDark + bands.midLight === 0) notes.push('缺中间调：明暗会断层');
    if (adjacent.some((d) => d > 0.12)) notes.push('相邻色阶差过大（>0.12）：会出现色带断层');
    if (adjacent.some((d) => d > 0 && d < 0.015)) notes.push('存在近色重复（<0.015）：可合并');
    return {
        count: ramp.length,
        Lmin: ramp.length ? Number(ramp[0].L.toFixed(4)) : 0,
        Lmax: ramp.length ? Number(ramp[ramp.length - 1].L.toFixed(4)) : 0,
        bands,
        adjacent,
        minDE: adjacent.length ? Math.min(...adjacent) : 0,
        maxDE: adjacent.length ? Math.max(...adjacent) : 0,
        notes,
    };
}

const API = { SYMBOLS, MAX_COLORS, extractPalette, suggestSymbols, rgbaKey, buildRamp, coverage };
if (typeof module === 'object' && module.exports) module.exports = API;
if (globalScope) globalScope.TFPalette = API;
})(typeof self !== 'undefined' ? self : (typeof globalThis !== 'undefined' ? globalThis : null));
