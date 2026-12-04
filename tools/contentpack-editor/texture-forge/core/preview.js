// preview.js - 预览合成：最近邻放大 + 棋盘/深色底（纯函数）
//
// 给 AI / 人看的图：16×16 太小，放大到 4×/10× 才看得清；棋盘底用于看透明区域。
// 只做 nearest（整数倍复制），永不插值——插值会造出原图不存在的颜色。
(function (globalScope) {
'use strict';

/**
 * @param {{width:number,height:number,data:Uint8Array|Buffer}} image
 * @param {number} scale 整数倍
 * @param {{bg?:'checker'|'dark'|'none', checker?:number}} [opts]
 * @returns {{width:number,height:number,data:Buffer|Uint8Array}}
 */
function upscale(image, scale, opts = {}) {
    const S = Math.max(1, Math.min(32, Math.floor(scale || 1)));
    const { width, height, data } = image;
    const W = width * S, H = height * S;
    const out = typeof Buffer !== 'undefined' ? Buffer.alloc(W * H * 4) : new Uint8Array(W * H * 4);
    const bg = opts.bg || 'checker';
    const block = Math.max(2, Math.floor(opts.checker || 8));

    // 底：棋盘或纯色（先铺满，再把像素 source-over 上去）
    if (bg !== 'none') {
        for (let y = 0; y < H; y++) {
            for (let x = 0; x < W; x++) {
                const o = (y * W + x) * 4;
                if (bg === 'dark') {
                    out[o] = 0x1b; out[o + 1] = 0x1d; out[o + 2] = 0x23; out[o + 3] = 255;
                } else {
                    const on = (Math.floor(x / block) + Math.floor(y / block)) % 2 === 0;
                    const v = on ? 0x3a : 0x2e;
                    out[o] = v; out[o + 1] = v; out[o + 2] = v + 6; out[o + 3] = 255;
                }
            }
        }
    }

    for (let y = 0; y < H; y++) {
        const sy = (y / S) | 0;
        for (let x = 0; x < W; x++) {
            const sx = (x / S) | 0;
            const si = (sy * width + sx) * 4;
            const a = data[si + 3];
            if (a === 0) continue;
            const o = (y * W + x) * 4;
            if (a === 255 || bg === 'none') {
                out[o] = data[si]; out[o + 1] = data[si + 1]; out[o + 2] = data[si + 2]; out[o + 3] = a;
            } else {
                const t = a / 255;
                out[o] = Math.round(data[si] * t + out[o] * (1 - t));
                out[o + 1] = Math.round(data[si + 1] * t + out[o + 1] * (1 - t));
                out[o + 2] = Math.round(data[si + 2] * t + out[o + 2] * (1 - t));
                out[o + 3] = 255;
            }
        }
    }
    return { width: W, height: H, data: out };
}

const API = { upscale };
if (typeof module === 'object' && module.exports) module.exports = API;
if (globalScope) globalScope.TFPreview = API;
})(typeof self !== 'undefined' ? self : (typeof globalThis !== 'undefined' ? globalThis : null));
