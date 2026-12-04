// color.js - 颜色解析 + Oklab 感知距离（纯函数，零 DOM 零 Electron，Node/浏览器双跑）
//
// 为什么用 Oklab 而不是 RGB 距离：AI 画贴图时最容易犯的错是「色相/明度偏离但 RGB 看着接近」，
// RGB 欧氏距离会把它们判成"没差多少"。Oklab 的色差和人眼感知基本一致，色板去重、最近色投影都靠它。
(function (globalScope) {
'use strict';

const HEX6 = /^#[0-9A-Fa-f]{6}$/;
const HEX8 = /^#[0-9A-Fa-f]{8}$/;

function fail(msg) { throw new Error('color: ' + msg); }

/** "#RRGGBB" / "#RRGGBBAA" / null → {r,g,b,a} | null。where 用于错误定位。 */
function parseColor(v, where) {
    if (v === null || v === undefined) return null;
    if (typeof v !== 'string') fail((where || 'color') + ' 须为 "#RRGGBB"/"#RRGGBBAA" 或 null，得到 ' + JSON.stringify(v));
    if (!HEX6.test(v) && !HEX8.test(v)) fail((where || 'color') + ' 非法颜色 "' + v + '"（须 #RRGGBB 或 #RRGGBBAA）');
    return {
        r: parseInt(v.slice(1, 3), 16),
        g: parseInt(v.slice(3, 5), 16),
        b: parseInt(v.slice(5, 7), 16),
        a: v.length === 9 ? parseInt(v.slice(7, 9), 16) : 255,
    };
}

/** {r,g,b,a} → "#RRGGBB"（a=255）或 "#RRGGBBAA" */
function formatColor(c) {
    const h = (n) => n.toString(16).padStart(2, '0').toUpperCase();
    return '#' + h(c.r) + h(c.g) + h(c.b) + (c.a === 255 ? '' : h(c.a));
}

const srgbToLinear = (v) => { const c = v / 255; return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4); };

/** sRGB → Oklab [L, a, b]（L 0..1） */
function toOklab(c) {
    const R = srgbToLinear(c.r), G = srgbToLinear(c.g), B = srgbToLinear(c.b);
    const l = Math.cbrt(0.4122214708 * R + 0.5363325363 * G + 0.0514459929 * B);
    const m = Math.cbrt(0.2119034982 * R + 0.6806995451 * G + 0.1073969566 * B);
    const s = Math.cbrt(0.0883024619 * R + 0.2817188376 * G + 0.6299787005 * B);
    return [
        0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
        1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
        0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
    ];
}

/** Oklab 欧氏距离（≈ CIEDE2000 的可比尺度；0.02 以下肉眼基本同色） */
function deltaE(a, b) {
    const p = toOklab(a), q = toOklab(b);
    return Math.hypot(p[0] - q[0], p[1] - q[1], p[2] - q[2]);
}

/** 感知明度（Oklab L，0..1）；透明像素返回 0 */
function luminance(c) { return c && c.a ? toOklab(c)[0] : 0; }

const API = { HEX6, HEX8, parseColor, formatColor, toOklab, deltaE, luminance };
if (typeof module === 'object' && module.exports) module.exports = API;
if (globalScope) globalScope.TFColor = API;
})(typeof self !== 'undefined' ? self : (typeof globalThis !== 'undefined' ? globalThis : null));
