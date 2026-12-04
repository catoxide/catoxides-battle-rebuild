// recolor.js - 派生：把一张图 / 一个 spec 投影到目标色板（纯函数）
//
// 用途：不要手抄参考贴图的形状再手挑 hex，而是「参考图 + 目标 ramp → 新 spec」：
//   铁锭剪影 + 紫晶/黑曜石 ramp → 紫色锭（形状保留，颜色按 Oklab 最近色投影）。
// 与 import 的区别：import 是原图无损；recolor 是换色板（形状不变、颜色重映射）。
(function (globalScope) {
'use strict';

const Color = (typeof require === 'function') ? require('./color.js') : globalScope.TFColor;
const Palette = (typeof require === 'function') ? require('./palette.js') : globalScope.TFPalette;
const Spec = (typeof require === 'function') ? require('./spec.js') : globalScope.TFSpec;
const Render = (typeof require === 'function') ? require('./render.js') : globalScope.TFRender;

function fail(msg) { throw new Error('recolor: ' + msg); }

/** ramp hex → [{hex, rgba, lab, L}]，按 L 从暗到亮 */
function prepareRamp(hexes) {
    if (!Array.isArray(hexes) || !hexes.length) fail('目标色板为空（先用 palette 取色）');
    const colors = hexes.map((h) => {
        const rgba = Color.parseColor(h, 'ramp');
        if (!rgba) fail('ramp 里不允许 null');
        return { hex: Color.formatColor(rgba), rgba, lab: Color.toOklab(rgba), L: Color.luminance(rgba) };
    });
    colors.sort((a, b) => a.L - b.L);
    if (colors.length > Palette.SYMBOLS.length - 1) fail('ramp 超过 ' + (Palette.SYMBOLS.length - 1) + ' 级');
    return colors;
}

/** 最近色（Oklab） */
function nearest(lab, ramp) {
    let bi = 0, bd = Infinity;
    for (let i = 0; i < ramp.length; i++) {
        const d = Math.hypot(lab[0] - ramp[i].lab[0], lab[1] - ramp[i].lab[1], lab[2] - ramp[i].lab[2]);
        if (d < bd) { bd = d; bi = i; }
    }
    return bi;
}

/**
 * 图像投影到 ramp。
 * map='rank'（默认）：按亮度的相对位置保序映射（亮→亮、暗→暗），不会把两个亮部塌成同一级；
 * map='nearest'：Oklab 最近色（适合严格贴色板，但多级亮部可能塌陷）。
 * alpha 原样保留。
 * @returns {{width:number,height:number,data:Uint8Array|Buffer}}
 */
function recolorImage(image, hexes, opts = {}) {
    const ramp = prepareRamp(hexes);
    const { width, height, data } = image;
    const out = typeof Buffer !== 'undefined' ? Buffer.alloc(width * height * 4) : new Uint8Array(width * height * 4);
    const mode = opts.map === 'nearest' ? 'nearest' : 'rank';
    const bias = Number(opts.bias) > 0 ? Number(opts.bias) : 1; // >1 压暗（亮部占比高的源图用）
    let minL = Infinity, maxL = -Infinity;
    if (mode === 'rank') {
        for (let i = 0; i < width * height; i++) {
            if (data[i * 4 + 3] === 0) continue;
            const L = Color.toOklab({ r: data[i * 4], g: data[i * 4 + 1], b: data[i * 4 + 2] })[0];
            if (L < minL) minL = L;
            if (L > maxL) maxL = L;
        }
    }
    const span = maxL - minL;
    const cache = new Map();
    for (let i = 0; i < width * height; i++) {
        const o = i * 4;
        const a = data[o + 3];
        if (a === 0) continue;
        const key = ((data[o] << 16) | (data[o + 1] << 8) | data[o + 2]) >>> 0;
        let idx = cache.get(key);
        if (idx === undefined) {
            if (mode === 'rank') {
                const L = Color.toOklab({ r: data[o], g: data[o + 1], b: data[o + 2] })[0];
                // 单色图（span≈0）落中间级，避免整张图被压到最暗
                const t = span > 1e-6 ? (L - minL) / span : 0.5;
                idx = Math.round(Math.pow(t, bias) * (ramp.length - 1));
            } else {
                idx = nearest(Color.toOklab({ r: data[o], g: data[o + 1], b: data[o + 2] }), ramp);
            }
            cache.set(key, idx);
        }
        const c = ramp[idx].rgba;
        out[o] = c.r; out[o + 1] = c.g; out[o + 2] = c.b; out[o + 3] = a;
    }
    return { width, height, data: out };
}

/**
 * spec → 新 spec：形状（rows 的透明/不透明轮廓）不变，颜色投到 ramp。
 * palette 按 ramp 顺序编号（0..n-1，暗→亮）；半透明像素保留 alpha（#RRGGBBAA）。
 * @param {object} spec 已通过校验的 spec
 * @param {string[]} hexes 目标 ramp
 * @param {{source?:object}} [opts]
 */
function recolorSpec(spec, hexes, opts = {}) {
    Spec.validateSpec(spec);
    const ramp = prepareRamp(hexes);
    const img = Render.render(spec);
    const { width, height, data } = img;
    const colored = recolorImage(img, hexes, opts);
    const idxByRgb = new Map(ramp.map((r, i) => [r.rgba.r + ',' + r.rgba.g + ',' + r.rgba.b, i]));

    // 先收集 (rampIndex, alpha) 组合，按 ramp 顺序 + alpha 稳定编号
    const combo = new Set();
    const idxOf = new Int16Array(width * height);
    for (let i = 0; i < width * height; i++) {
        const o = i * 4;
        const a = data[o + 3];
        if (a === 0) { idxOf[i] = -1; continue; }
        const k = idxByRgb.get(colored.data[o] + ',' + colored.data[o + 1] + ',' + colored.data[o + 2]);
        idxOf[i] = k;
        combo.add(k + '|' + a);
    }
    const pairs = [...combo].map((s) => s.split('|').map(Number)).sort((p, q) => (p[0] - q[0]) || (p[1] - q[1]));
    const symOf = new Map();
    pairs.forEach(([k, a], n) => symOf.set(k + '|' + a, Palette.SYMBOLS[n + 1]));

    const palette = {};
    for (const [k, a] of pairs) {
        const c = ramp[k].rgba;
        const hex = '#' + [c.r, c.g, c.b].map((v) => v.toString(16).padStart(2, '0')).join('').toUpperCase();
        palette[symOf.get(k + '|' + a)] = a === 255 ? hex : hex + a.toString(16).padStart(2, '0').toUpperCase();
    }
    const hasTransparent = idxOf.some((v) => v === -1);
    if (hasTransparent) palette['.'] = null;

    const rows = [];
    for (let y = 0; y < height; y++) {
        let row = '';
        for (let x = 0; x < width; x++) {
            const i = y * width + x;
            const o = i * 4;
            if (idxOf[i] < 0) { row += '.'; continue; }
            row += symOf.get(idxOf[i] + '|' + data[o + 3]);
        }
        rows.push(row);
    }

    const out = { schema: 1, canvas: [width, height], palette, rows };
    if (pairs.some(([, a]) => a !== 255)) out.alpha = 'translucent';
    if (spec.target) out.target = spec.target;
    if (opts.source || spec.source) out.source = opts.source || spec.source;
    out.recolor = { levels: ramp.length, ramp: ramp.map((r) => r.hex) };
    return Spec.validateSpec(out);
}

const API = { recolorImage, recolorSpec, prepareRamp };
if (typeof module === 'object' && module.exports) module.exports = API;
if (globalScope) globalScope.TFRecolor = API;
})(typeof self !== 'undefined' ? self : (typeof globalThis !== 'undefined' ? globalThis : null));
