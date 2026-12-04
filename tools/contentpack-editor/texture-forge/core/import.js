// import.js - 已解码 RGBA → spec（PNG 反推字符画；纯函数，不碰文件）
//
// 用途：改现有贴图（用户的、旧包的、别人做的）时，先把 PNG 无损转成 spec，
// 之后所有修改都发生在文档里，diff / 回退都成立。
// 约束：单张图最多 62 色（+透明），超出直接报错——量化属于下一步，不在本函数里偷偷做。
(function (globalScope) {
'use strict';

const Color = (typeof require === 'function') ? require('./color.js') : globalScope.TFColor;
const Palette = (typeof require === 'function') ? require('./palette.js') : globalScope.TFPalette;
const Spec = (typeof require === 'function') ? require('./spec.js') : globalScope.TFSpec;
const Render = (typeof require === 'function') ? require('./render.js') : globalScope.TFRender;

/**
 * RGBA → spec。
 * @param {{width:number,height:number,data:Uint8Array|Buffer}} image
 * @param {{source?:object, target?:object}} [opts]
 * @returns {{spec:object, colors:number, lossless:boolean}}
 */
function toSpec(image, opts = {}) {
    const { width, height, data } = image;
    const first = new Map(); // key → {rgba, count, first}
    for (let i = 0; i < width * height; i++) {
        const c = { r: data[i * 4], g: data[i * 4 + 1], b: data[i * 4 + 2], a: data[i * 4 + 3] };
        const k = Palette.rgbaKey(c);
        const e = first.get(k);
        if (e) e.count++;
        else first.set(k, { rgba: c, count: 1, first: i });
    }
    const colors = [...first.values()].sort((a, b) => (b.count - a.count) || (a.first - b.first));
    const hasTransparent = colors.some((c) => c.rgba.a === 0);
    const opaqueColors = colors.filter((c) => c.rgba.a !== 0);
    if (opaqueColors.length > Palette.MAX_COLORS) {
        throw new Error('import: 该图有 ' + opaqueColors.length + ' 种颜色，超过单张 spec 上限 ' + Palette.MAX_COLORS
            + '（+透明）。先量化到目标色板再导入。');
    }

    const palette = {};
    const symOf = new Map();
    if (hasTransparent) { palette['.'] = null; symOf.set(Palette.rgbaKey({ r: 0, g: 0, b: 0, a: 0 }), '.'); }
    let si = 0;
    for (const c of opaqueColors) {
        const sym = Palette.SYMBOLS[++si];
        palette[sym] = Color.formatColor(c.rgba);
        symOf.set(Palette.rgbaKey(c.rgba), sym);
    }
    const rows = [];
    for (let y = 0; y < height; y++) {
        let row = '';
        for (let x = 0; x < width; x++) {
            const i = (y * width + x) * 4;
            if (data[i + 3] === 0) { row += '.'; continue; } // 透明：RGB 不可见，统一记为 '.'
            const c = { r: data[i], g: data[i + 1], b: data[i + 2], a: data[i + 3] };
            row += symOf.get(Palette.rgbaKey(c));
        }
        rows.push(row);
    }
    const partial = opaqueColors.some((c) => c.rgba.a !== 255);
    const spec = { schema: 1, canvas: [width, height], palette, rows };
    if (partial) spec.alpha = 'translucent';
    if (opts.source) spec.source = opts.source;
    if (opts.target) spec.target = opts.target;

    // 自检：渲染回来必须逐像素相同（无损是硬承诺，不是"大致相同"）。
    // a=0 的像素只比 alpha：RGB 不可见，且原图透明像素常带残色（统一归一化为 0,0,0,0）。
    Spec.validateSpec(spec);
    const back = Render.render(spec);
    let bad = 0;
    for (let i = 0; i < width * height; i++) {
        const o = i * 4;
        if (data[o + 3] === 0 && back.data[o + 3] === 0) continue;
        for (let k = 0; k < 4; k++) if (back.data[o + k] !== data[o + k]) bad++;
    }
    if (bad) throw new Error('import: 内部自检失败，渲染回来有 ' + bad + ' 个字节不一致（不应发生）');

    return { spec, colors: opaqueColors.length, lossless: true };
}

const API = { toSpec };
if (typeof module === 'object' && module.exports) module.exports = API;
if (globalScope) globalScope.TFImport = API;
})(typeof self !== 'undefined' ? self : (typeof globalThis !== 'undefined' ? globalThis : null));
