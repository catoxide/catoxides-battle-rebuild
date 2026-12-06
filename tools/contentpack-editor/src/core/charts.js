// charts.js - 纯 SVG 图表（不引第三方库，Electron 离线可用）
//
//   pieChart(slices, {size, radius, emptyLabel})        → <svg> 饼图
//   barChart(slices, {orientation, width, height, max, formatValue, emptyLabel}) → <svg> 横向/竖向条形
//
// slices = [{ label, value, color? }]。value 为负/NaN 的项会被丢弃；0 也丢弃。
// 所有文本都做 XML 转义；颜色取 Catppuccin 调色板。返回值是字符串，调用方直接塞进容器。
//
// 浏览器挂 window.Charts；node 侧 module.exports（契约测试用）。

'use strict';

// 同上：经典 <script> 下必须用 IIFE 隔离顶层声明。
(function () {

const PALETTE = [
    '#89b4fa', '#a6e3a1', '#f9e2af', '#f38ba8', '#cba6f7', '#94e2d5',
    '#fab387', '#f5c2e7', '#89dceb', '#b4befe', '#eba0ac', '#a6adc8',
];

function esc(s) {
    return String(s === undefined || s === null ? '' : s).replace(/[&<>"']/g, (c) => ({
        '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&apos;',
    }[c]));
}

function toValue(v) {
    const n = Number(v);
    return Number.isFinite(n) && n > 0 ? n : 0;
}

function trimLabel(s, max) {
    const str = String(s === undefined || s === null ? '' : s);
    return str.length > max ? str.slice(0, Math.max(1, max - 1)) + '…' : str;
}

function normalize(slices) {
    return (Array.isArray(slices) ? slices : [])
        .map((s, i) => ({
            label: s && s.label !== undefined ? s.label : '#' + (i + 1),
            value: toValue(s && s.value),
            color: (s && s.color) || PALETTE[i % PALETTE.length],
        }))
        .filter((s) => s.value > 0);
}

function fmtDefault(v) {
    const n = Number(v);
    if (!Number.isFinite(n)) return '0';
    if (Math.abs(n - Math.round(n)) < 1e-9) return String(Math.round(n));
    return String(Number(n.toFixed(2)));
}

function emptySvg(width, height, label) {
    const w = width || 220, h = height || 120;
    return `<svg class="lt-chart-svg" viewBox="0 0 ${w} ${h}" role="img" aria-label="${esc(label || 'no data')}">`
        + `<rect x="0.5" y="0.5" width="${w - 1}" height="${h - 1}" rx="6" fill="none" stroke="#45475a" stroke-dasharray="4 4"/>`
        + `<text x="${w / 2}" y="${h / 2 + 4}" text-anchor="middle" fill="#a6adc8" font-size="12" font-family="Segoe UI, sans-serif">${esc(label || 'no data')}</text>`
        + '</svg>';
}

/**
 * 饼图。
 * @param {Array} slices
 * @param {{size?:number, radius?:number, emptyLabel?:string}} [opts]
 * @returns {string} SVG
 */
function pieChart(slices, opts) {
    const o = opts || {};
    const size = Number(o.size) > 0 ? Number(o.size) : 220;
    const cx = size / 2, cy = size / 2;
    const r = Number(o.radius) > 0 ? Number(o.radius) : size / 2 - 6;
    const items = normalize(slices);
    const total = items.reduce((a, b) => a + b.value, 0);
    if (!total) return emptySvg(size, size, o.emptyLabel || '无数据');
    const parts = [];
    parts.push(`<svg class="lt-chart-svg" viewBox="0 0 ${size} ${size}" role="img" aria-label="pie chart">`);
    if (items.length === 1) {
        parts.push(`<circle cx="${cx}" cy="${cy}" r="${r}" fill="${items[0].color}"><title>${esc(items[0].label)}: ${esc(fmtDefault(items[0].value))}</title></circle>`);
    } else {
        let a0 = -Math.PI / 2;
        for (const s of items) {
            const sweep = (s.value / total) * Math.PI * 2;
            const a1 = a0 + sweep;
            const large = sweep > Math.PI ? 1 : 0;
            const x0 = cx + r * Math.cos(a0), y0 = cy + r * Math.sin(a0);
            const x1 = cx + r * Math.cos(a1), y1 = cy + r * Math.sin(a1);
            parts.push(
                `<path d="M ${cx} ${cy} L ${x0.toFixed(3)} ${y0.toFixed(3)} A ${r} ${r} 0 ${large} 1 ${x1.toFixed(3)} ${y1.toFixed(3)} Z"`
                + ` fill="${s.color}" stroke="#1e1e2e" stroke-width="1">`
                + `<title>${esc(s.label)}: ${esc(fmtDefault(s.value))}</title></path>`
            );
            a0 = a1;
        }
    }
    parts.push('</svg>');
    return parts.join('');
}

/**
 * 条形图（横向 = 每项一行；竖向 = 每项一列）。
 * @param {Array} slices
 * @param {{orientation?:'horizontal'|'vertical', width?:number, height?:number,
 *          max?:number, formatValue?:(v:number)=>string, emptyLabel?:string,
 *          labelWidth?:number, rowHeight?:number}} [opts]
 */
function barChart(slices, opts) {
    const o = opts || {};
    const items = normalize(slices);
    const fmt = typeof o.formatValue === 'function' ? o.formatValue : fmtDefault;
    const width = Number(o.width) > 0 ? Number(o.width) : 420;
    const orientation = o.orientation === 'vertical' ? 'vertical' : 'horizontal';
    if (!items.length) return emptySvg(width, orientation === 'vertical' ? 200 : 60, o.emptyLabel || '无数据');
    const max = Number(o.max) > 0 ? Number(o.max) : Math.max(...items.map((s) => s.value));
    const safeMax = max > 0 ? max : 1;

    if (orientation === 'horizontal') {
        const rowH = Number(o.rowHeight) > 0 ? Number(o.rowHeight) : 22;
        const labelW = Number(o.labelWidth) > 0 ? Number(o.labelWidth) : Math.min(170, Math.max(90, width * 0.38));
        const valueW = 62;
        const barMax = Math.max(10, width - labelW - valueW - 8);
        const height = Math.max(rowH + 6, items.length * rowH + 6);
        const out = [`<svg class="lt-chart-svg" viewBox="0 0 ${width} ${height}" role="img" aria-label="bar chart">`];
        items.forEach((s, i) => {
            const y = i * rowH + 3;
            const bw = Math.max(1, (barMax * s.value) / safeMax);
            out.push(`<text x="0" y="${y + rowH / 2 + 4}" fill="#cdd6f4" font-size="11" font-family="Segoe UI, sans-serif">${esc(trimLabel(s.label, 24))}</text>`);
            out.push(`<rect x="${labelW}" y="${y}" width="${bw.toFixed(2)}" height="${rowH - 6}" rx="3" fill="${s.color}"><title>${esc(s.label)}: ${esc(fmt(s.value))}</title></rect>`);
            out.push(`<text x="${(labelW + bw + 5).toFixed(2)}" y="${y + rowH / 2 + 4}" fill="#a6adc8" font-size="11" font-family="Segoe UI, sans-serif">${esc(fmt(s.value))}</text>`);
        });
        out.push('</svg>');
        return out.join('');
    }

    const height = Number(o.height) > 0 ? Number(o.height) : 200;
    const padTop = 12, padBottom = 46;
    const plot = Math.max(20, height - padTop - padBottom);
    const slot = width / items.length;
    const bw = Math.min(48, Math.max(8, slot * 0.62));
    const out = [`<svg class="lt-chart-svg" viewBox="0 0 ${width} ${height}" role="img" aria-label="column chart">`];
    items.forEach((s, i) => {
        const h = Math.max(1, (plot * s.value) / safeMax);
        const x = i * slot + (slot - bw) / 2;
        const y = padTop + plot - h;
        out.push(`<rect x="${x.toFixed(2)}" y="${y.toFixed(2)}" width="${bw.toFixed(2)}" height="${h.toFixed(2)}" rx="3" fill="${s.color}"><title>${esc(s.label)}: ${esc(fmt(s.value))}</title></rect>`);
        out.push(`<text transform="translate(${(x + bw / 2).toFixed(2)},${height - padBottom + 12}) rotate(-35)" text-anchor="end" fill="#cdd6f4" font-size="10" font-family="Segoe UI, sans-serif">${esc(trimLabel(s.label, 14))}</text>`);
        out.push(`<text x="${(x + bw / 2).toFixed(2)}" y="${(y - 4).toFixed(2)}" text-anchor="middle" fill="#a6adc8" font-size="10" font-family="Segoe UI, sans-serif">${esc(fmt(s.value))}</text>`);
    });
    out.push('</svg>');
    return out.join('');
}

const API = { PALETTE, pieChart, barChart, esc, trimLabel };

if (typeof module !== 'undefined' && module.exports) {
    module.exports = API;
} else if (typeof window !== 'undefined') {
    window.Charts = API;
}

})();
