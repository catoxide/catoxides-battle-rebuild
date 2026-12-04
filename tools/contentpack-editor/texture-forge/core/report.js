// report.js - 像素贴图的客观体检（纯函数，零 DOM 零 Electron）
//
// 定位：这是 AI/人 迭代时的"眼睛"。每条问题都尽量带坐标，AI 才能在看不到图的情况下改对地方。
// 所有指标都是确定性的（同 spec 同结果），不依赖任何模型。
(function (globalScope) {
'use strict';

const Color = (typeof require === 'function') ? require('./color.js') : globalScope.TFColor;
const Spec = (typeof require === 'function') ? require('./spec.js') : globalScope.TFSpec;

const NEAR_DE = 0.02;        // Oklab 色差 < 0.02 ≈ 肉眼同色（业界常用 JND 量级）
const SEAM_WARN = 2.5;       // 接缝差 / 平均相邻行差 超过这个倍数 → 提示可能不平铺
const SAMPLE_MAX = 8;

const dist = (a, b) => {
    if (!a && !b) return 0;
    if (!a || !b) return 1;      // 透明 vs 不透明：按最大差异算
    return Color.deltaE(a, b);
};

/** 体检。spec 须已通过 Spec.validateSpec。返回 {canvas, palette, alpha, bbox, ...} */
function analyze(spec) {
    const [w, h] = spec.canvas;
    const table = Spec.symbolTable(spec);
    const used = Spec.usedSymbols(spec);
    const keys = Object.keys(spec.palette);
    const at = (x, y) => table[spec.rows[y][x]] || null;

    // ---- alpha / bbox / 边框 ----
    let opaque = 0, transparent = 0, partial = 0;
    let x0 = w, y0 = h, x1 = -1, y1 = -1;
    const border = { top: 0, bottom: 0, left: 0, right: 0 };
    for (let y = 0; y < h; y++) {
        for (let x = 0; x < w; x++) {
            const c = at(x, y);
            if (!c || c.a === 0) { transparent++; continue; }
            if (c.a < 255) partial++;
            opaque++;
            if (x < x0) x0 = x; if (y < y0) y0 = y; if (x > x1) x1 = x; if (y > y1) y1 = y;
            if (y === 0) border.top++;
            if (y === h - 1) border.bottom++;
            if (x === 0) border.left++;
            if (x === w - 1) border.right++;
        }
    }
    const bbox = x1 < 0 ? null : [x0, y0, x1, y1];
    const fillRatio = bbox ? opaque / ((x1 - x0 + 1) * (y1 - y0 + 1)) : 0;

    // ---- 对称度（含透明像素；物品图标常用左右对称做参照） ----
    let hEq = 0, vEq = 0;
    for (let y = 0; y < h; y++) {
        for (let x = 0; x < w; x++) {
            if (dist(at(x, y), at(w - 1 - x, y)) < 1e-9) hEq++;
            if (dist(at(x, y), at(x, h - 1 - y)) < 1e-9) vEq++;
        }
    }

    // ---- 孤立像素（4 邻域里没有任何同色邻居；常见于 AI 手抖留下的脏点） ----
    const isolated = [];
    for (let y = 0; y < h; y++) {
        for (let x = 0; x < w; x++) {
            const c = at(x, y);
            if (!c || c.a === 0) continue;
            let same = false;
            for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) {
                const nx = x + dx, ny = y + dy;
                if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                const n = at(nx, ny);
                if (n && n.a !== 0 && dist(c, n) < 1e-9) { same = true; break; }
            }
            if (!same) isolated.push([x, y]);
        }
    }

    // ---- 色板：未使用符号 + 近色对 ----
    const unused = keys.filter((k) => used[k] === 0);
    const nearDuplicates = [];
    for (let i = 0; i < keys.length; i++) {
        for (let j = i + 1; j < keys.length; j++) {
            const a = table[keys[i]], b = table[keys[j]];
            if (!a || !b) continue;
            const d = Color.deltaE(a, b);
            if (d < NEAR_DE) nearDuplicates.push({ a: keys[i], b: keys[j], dE: Number(d.toFixed(5)) });
        }
    }

    // ---- 平铺接缝（方块用）：最外两行/两列在拼接后相邻，差得比平均多说明接缝明显 ----
    const rowDiff = (y1i, y2i) => {
        let s = 0;
        for (let x = 0; x < w; x++) s += dist(at(x, y1i), at(x, y2i));
        return s / w;
    };
    const colDiff = (x1i, x2i) => {
        let s = 0;
        for (let y = 0; y < h; y++) s += dist(at(x1i, y), at(x2i, y));
        return s / h;
    };
    let avgRow = 0, avgCol = 0;
    for (let y = 1; y < h; y++) avgRow += rowDiff(y - 1, y);
    for (let x = 1; x < w; x++) avgCol += colDiff(x - 1, x);
    avgRow = h > 1 ? avgRow / (h - 1) : 0;
    avgCol = w > 1 ? avgCol / (w - 1) : 0;
    const ratio = (seam, avg) => (avg < 1e-9 ? (seam < 1e-9 ? 1 : 99) : seam / avg);
    const seam = {
        vertical: Number(ratio(rowDiff(h - 1, 0), avgRow).toFixed(3)),
        horizontal: Number(ratio(colDiff(w - 1, 0), avgCol).toFixed(3)),
    };

    // ---- issues（全部是提示，不阻断；确定性错误在 spec 校验里） ----
    const issues = [];
    const kind = spec.target && spec.target.kind;
    if (opaque === 0) issues.push({ level: 'warn', code: 'W-SHAPE-EMPTY', msg: '整张图没有任何不透明像素' });
    for (const d of nearDuplicates.slice(0, 8)) {
        issues.push({ level: 'warn', code: 'W-PALETTE-NEAR-DUP', symbols: [d.a, d.b], msg: `palette["${d.a}"] 与 palette["${d.b}"] 色差 ${d.dE}，肉眼几乎同色（合并可减少脏色）` });
    }
    if (unused.length) {
        issues.push({ level: 'warn', code: 'W-PALETTE-UNUSED', symbols: unused, msg: '这些色板符号没有任何像素使用: ' + unused.join(' ') });
    }
    if (isolated.length) {
        issues.push({ level: 'warn', code: 'W-PIXEL-ISOLATED', count: isolated.length, sample: isolated.slice(0, SAMPLE_MAX), msg: `${isolated.length} 个孤立像素（四周没有同色邻居）。点缀（眼睛/铆钉/高光）也会命中，按坐标自行判断` });
    }
    if (kind === 'item') {
        const edges = [];
        if (border.top) edges.push('top');
        if (border.bottom) edges.push('bottom');
        if (border.left) edges.push('left');
        if (border.right) edges.push('right');
        if (edges.length) issues.push({ level: 'warn', code: 'W-SHAPE-CLIPPED', edges, msg: '不透明像素贴到画布边缘（' + edges.join('/') + '）：物品图标通常留 1px 边距' });
    }
    if (kind === 'block' && (seam.vertical > SEAM_WARN || seam.horizontal > SEAM_WARN)) {
        issues.push({ level: 'warn', code: 'W-TILE-SEAM', seam, msg: `平铺接缝明显（竖向 ${seam.vertical}× / 横向 ${seam.horizontal}× 平均相邻差）：检查对边是否承接` });
    }

    return {
        canvas: [w, h],
        palette: { size: keys.length, used: keys.length - unused.length, unused, nearDuplicates },
        alpha: { opaque, transparent, partial, mode: spec.alpha || 'binary' },
        bbox,
        fillRatio: Number(fillRatio.toFixed(4)),
        symmetry: { horizontal: Number((hEq / (w * h)).toFixed(4)), vertical: Number((vEq / (w * h)).toFixed(4)) },
        isolated: { count: isolated.length, sample: isolated.slice(0, SAMPLE_MAX) },
        border,
        seam,
        usage: used,
        issues,
    };
}

const API = { analyze, NEAR_DE, SEAM_WARN };
if (typeof module === 'object' && module.exports) module.exports = API;
if (globalScope) globalScope.TFReport = API;
})(typeof self !== 'undefined' ? self : (typeof globalThis !== 'undefined' ? globalThis : null));
