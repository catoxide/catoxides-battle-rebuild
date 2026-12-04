// source.js - 参考贴图的解析与解码（Node 侧：碰文件 / jar；core 保持纯函数）
//
// 解析顺序交给 mcAssets.findAsset：vanilla 数据集 → 当前包 → 数据包 → mod jar
// （mods 目录含 run/mods 与 run/<side>/mods，见 mcAssets.modsDirs）。
'use strict';

const fs = require('fs');
const path = require('path');
const crypto = require('crypto');
const PNG = require('../texture-editor/core/png.js');
const mcAssets = require('../src/core/mcAssets.js');

const ID_RE = /^[a-z0-9_.-]+:[a-z0-9_./-]+$/i;

/** @param {Buffer} buf */
function sha1(buf) { return crypto.createHash('sha1').update(buf).digest('hex'); }

/**
 * 解析一张参考贴图。
 * @param {string} projectRoot 项目根（用于 vanilla 数据集 / 包 / mods 探测）
 * @param {string} ref `ns:path`（如 minecraft:item/iron_ingot）或 .png 文件路径
 * @param {{packDir?:string}} [opts] packDir：把"当前正在编辑的包"加入查找链（`ns:path` 指向包内资源时必需）
 * @returns {{width:number,height:number,data:Buffer,sha1:string,source:string,path:string|null}}
 */
function resolveTexture(projectRoot, ref, opts = {}) {
    if (typeof ref !== 'string' || !ref.trim()) throw new Error('缺少贴图引用（ns:path 或 .png 路径）');
    const s = ref.trim();
    let buf = null, from = null, absPath = null;

    if (ID_RE.test(s)) {
        const i = s.indexOf(':');
        const ns = s.slice(0, i);
        let p = s.slice(i + 1);
        if (p.toLowerCase().endsWith('.png')) p = p.slice(0, -4);
        const rel = 'assets/' + ns + '/textures/' + p + '.png';
        const found = mcAssets.findAsset(projectRoot, rel, opts.packDir ? { packDir: opts.packDir } : {});
        if (!found) {
            throw new Error('找不到贴图 ' + s + '（按 ' + rel + ' 在 vanilla 数据集 / 当前包 / 数据包 / mods jar 里都没命中）');
        }
        buf = found.abs ? fs.readFileSync(found.abs) : found.buf;
        from = found.source;
        absPath = found.abs || null;
    } else {
        absPath = path.isAbsolute(s) ? s : path.resolve(projectRoot || '.', s);
        if (!fs.existsSync(absPath)) throw new Error('找不到贴图文件: ' + absPath);
        if (!absPath.toLowerCase().endsWith('.png')) throw new Error('只接受 .png 贴图: ' + absPath);
        buf = fs.readFileSync(absPath);
        from = 'file';
    }

    let img;
    try { img = PNG.decode(buf); } catch (e) { throw new Error('PNG 解码失败（' + (absPath || s) + '）: ' + e.message); }
    return {
        width: img.width, height: img.height, data: img.data,
        sha1: sha1(buf), source: from, path: absPath,
    };
}

module.exports = { resolveTexture, sha1 };
