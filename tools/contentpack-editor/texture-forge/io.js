// io.js - texture-forge 的文件侧（Node 侧：读 spec、写 PNG、落进包）
//
// 约定：spec 是唯一源（包内 `textures/<name>.json`），PNG 是派生物
// （`assets/<ns>/textures/<kind>/<name>.png`）——与仓库「文档优先」纪律一致。
'use strict';

const fs = require('fs');
const path = require('path');
const PNG = require('../texture-editor/core/png.js');
const Spec = require('./core/spec.js');
const Render = require('./core/render.js');

const KIND_DIR = { item: 'item', block: 'block', gui: 'gui' };

function readJsonFile(p) { return JSON.parse(fs.readFileSync(p, 'utf-8')); }

function writeJsonFile(p, obj) {
    fs.mkdirSync(path.dirname(p), { recursive: true });
    fs.writeFileSync(p, JSON.stringify(obj, null, 2) + '\n', 'utf-8');
    return p;
}

/** 读 + 解析 + 校验一个 spec 文件 */
function readSpecFile(p) {
    if (!fs.existsSync(p)) throw new Error('spec 文件不存在: ' + p);
    let raw;
    try { raw = readJsonFile(p); } catch (e) { throw new Error('spec JSON 解析失败（' + p + '）: ' + e.message); }
    return Spec.validateSpec(raw);
}

/** spec → PNG 字节 */
function specToPng(spec) {
    Spec.validateSpec(spec);
    const img = Render.render(spec);
    return { buf: PNG.encode(img.width, img.height, img.data), width: img.width, height: img.height };
}

/** 校验包目录存在且不越界 */
function resolvePackDir(packsSourceDir, pack) {
    if (!pack || typeof pack !== 'string') throw new Error('缺少包名参数');
    if (pack.includes('\\') || pack.includes('/')) throw new Error('包名非法（不能包含路径分隔符）: ' + pack);
    const base = path.resolve(packsSourceDir);
    const dir = path.join(base, pack);
    if (dir !== base && !dir.startsWith(base + path.sep)) throw new Error('包路径越界: ' + pack);
    if (!fs.existsSync(dir) || !fs.statSync(dir).isDirectory()) throw new Error('包不存在: ' + pack + '（' + dir + '）');
    return dir;
}

/** 默认落点：spec.target 优先，其次调用参数，最后从文件名/包名推 */
function resolveTarget(spec, opts, packDir) {
    const t = spec.target || {};
    const namespace = opts.namespace || t.namespace || path.basename(packDir).replace(/-/g, '_');
    const kind = opts.kind || t.kind || 'item';
    const name = opts.name || t.name;
    if (!KIND_DIR[kind]) throw new Error('kind 只能是 item / block（得到 ' + kind + '）');
    if (!name) throw new Error('缺少贴图名（spec.target.name，或 --name / spec 文件名）');
    if (!/^[a-z0-9_.-]+$/.test(namespace)) throw new Error('namespace 非法: ' + namespace);
    if (!/^[a-z0-9_./-]+$/.test(name) || name.split('/').some((s) => s === '' || s === '.' || s === '..')) {
        throw new Error('贴图名非法（小写字母/数字/_/-/./ 子目录，且不得含 ..）: ' + name);
    }
    return { namespace, kind, name };
}

/**
 * 把 spec 渲染成 PNG 写进包。
 * @returns {{rel:string, abs:string, bytes:number, target:object, width:number, height:number}}
 */
function writePackTexture(packDir, spec, opts = {}) {
    const target = resolveTarget(spec, opts, packDir);
    const { buf, width, height } = specToPng(spec);
    const rel = 'assets/' + target.namespace + '/textures/' + KIND_DIR[target.kind] + '/' + target.name + '.png';
    const abs = path.join(packDir, ...rel.split('/'));
    const root = path.resolve(packDir);
    if (!path.resolve(abs).startsWith(root + path.sep)) throw new Error('贴图落点越界: ' + rel);
    fs.mkdirSync(path.dirname(abs), { recursive: true });
    fs.writeFileSync(abs, buf);
    return { rel, abs, bytes: buf.length, target, width, height };
}

/** 包内 spec 清单（textures/*.json，只扫一层） */
function listSpecs(packDir) {
    const dir = path.join(packDir, 'textures');
    let names = [];
    try { names = fs.readdirSync(dir).filter((f) => f.toLowerCase().endsWith('.json')).sort(); } catch { return []; }
    return names.map((f) => path.join(dir, f));
}

/**
 * 包内贴图清单（assets/<ns>/textures/**\/*.png）→ 可直接给 texture.import 的引用
 * @returns {Array<{rel:string, ref:string, ns:string, path:string, name:string}>}
 */
function listPackTextures(packDir, limit = 2000) {
    const out = [];
    const walk = (dir, relBase) => {
        let ents;
        try { ents = fs.readdirSync(dir, { withFileTypes: true }); } catch { return; }
        for (const e of ents) {
            const abs = path.join(dir, e.name);
            const rel = relBase + '/' + e.name;
            if (e.isDirectory()) { walk(abs, rel); continue; }
            if (!e.name.toLowerCase().endsWith('.png')) continue;
            out.push({ rel, abs });
            if (out.length >= limit) return;
        }
    };
    walk(path.join(packDir, 'assets'), 'assets');
    return out.map(({ rel, abs }) => {
        const m = /^assets\/([^/]+)\/textures\/(.+)\.png$/i.exec(rel);
        return m
            ? { rel, ref: m[1] + ':' + m[2], ns: m[1], path: m[2], name: path.basename(m[2]) }
            : { rel, ref: null, ns: null, path: null, name: path.basename(rel) };
    }).filter((e) => e.ref)
        .sort((a, b) => a.rel.localeCompare(b.rel));
}

/** 包内 spec 的默认写入路径 */
function specPathInPack(packDir, name) {
    return path.join(packDir, 'textures', name + '.json');
}

module.exports = {
    readJsonFile, writeJsonFile, readSpecFile, specToPng,
    resolvePackDir, resolveTarget, writePackTexture, listSpecs, specPathInPack, listPackTextures,
};
