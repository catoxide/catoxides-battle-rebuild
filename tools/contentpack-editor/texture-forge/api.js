// api.js - texture-forge 的命令实现（挂进 editorApi，HTTP 与 CLI 共用同一条代码路径）
//
// 命令：texture.palette / validate / report / render / preview / recolor / import / write / list
// 约定：返回纯 JSON 可序列化对象；失败抛错（由 editorApi.invoke 统一包成 {ok:false, error}）。
'use strict';

const fs = require('fs');
const path = require('path');
const Spec = require('./core/spec.js');
const Report = require('./core/report.js');
const Palette = require('./core/palette.js');
const Import = require('./core/import.js');
const Recolor = require('./core/recolor.js');
const Render = require('./core/render.js');
const Ascii = require('./core/ascii.js');
const Preview = require('./core/preview.js');
const IO = require('./io.js');
const Source = require('./source.js');
const PNG = require('../texture-editor/core/png.js');

function rootOf(ctx) {
    if (!ctx || !ctx.root) throw new Error('缺少项目根（ctx.root）');
    return ctx.root;
}

/** 输入路径：绝对路径照用；否则先按项目根解析（存在优先），再按 cwd */
function inputPath(ctx, p) {
    if (typeof p !== 'string' || !p) throw new Error('缺少文件路径');
    if (path.isAbsolute(p)) return p;
    const byRoot = ctx && ctx.root ? path.resolve(ctx.root, p) : null;
    if (byRoot && fs.existsSync(byRoot)) return byRoot;
    return path.resolve(p);
}

/** 输出路径：绝对路径照用；相对路径按项目根（没有 ctx.root 时按 cwd） */
function outputPath(ctx, p) {
    if (path.isAbsolute(p)) return p;
    return ctx && ctx.root ? path.resolve(ctx.root, p) : path.resolve(p);
}

/** args.spec（内联对象）或 args.file（spec 文件）→ 已校验 spec */
function specFrom(args, ctx) {
    if (args.spec) return Spec.validateSpec(args.spec);
    if (args.file) return IO.readSpecFile(inputPath(ctx, args.file));
    throw new Error('需要 spec（内联对象）或 file（spec 文件路径）');
}

function specBaseName(args) {
    if (!args.file) return null;
    return path.basename(args.file).replace(/\.json$/i, '');
}

/** args.pack（可选）→ 包目录，加入贴图查找链（`ns:path` 指向包内资源时必需） */
function packDirOf(args, ctx) {
    if (!args.pack) return undefined;
    if (!ctx || !ctx.packsSourceDir) throw new Error('缺少 packsSourceDir（编辑器上下文）');
    return IO.resolvePackDir(ctx.packsSourceDir, args.pack);
}

/** ref + from[] → 每张参考贴图的解码结果与色板 */
function collectSources(args, ctx) {
    const root = rootOf(ctx);
    const refs = (Array.isArray(args.from) && args.from.length ? args.from : [args.ref]).filter(Boolean);
    if (!refs.length) throw new Error('缺少贴图引用（ref 或 from）');
    const packDir = packDirOf(args, ctx);
    const minCount = Number(args.minCount) > 0 ? Number(args.minCount) : 0;
    return refs.map((ref) => {
        const img = Source.resolveTexture(root, ref, { packDir });
        const pal = Palette.extractPalette(img, { transparent: false });
        const kept = minCount ? pal.entries.filter((e) => e.count >= minCount) : pal.entries;
        return { ref, img, pal, entries: kept, hexes: kept.filter((e) => e.hex).map((e) => e.hex) };
    });
}

/** 合并多条来源的色板 → [{hex, count}]（按 hex 去重、计数相加） */
function mergeEntries(sources) {
    const map = new Map();
    for (const s of sources) {
        for (const e of s.entries) {
            if (!e.hex) continue;
            const cur = map.get(e.hex);
            if (cur) cur.count += e.count;
            else map.set(e.hex, { hex: e.hex, count: e.count });
        }
    }
    return [...map.values()];
}

const commands = {
    /** 抽色板：单张 / 多张合并 / N 级 ramp / 覆盖报告 */
    'texture.palette': (args, ctx) => {
        const sources = collectSources(args, ctx);
        const allHexes = [].concat(...sources.map((s) => s.hexes));
        let entries;
        if (args.levels) {
            entries = Palette.buildRamp(allHexes, args.levels).map((e, i) => ({ sym: Palette.SYMBOLS[i + 1], hex: e.hex, L: e.L }));
        } else {
            const merged = mergeEntries(sources);
            const ramp = Palette.buildRamp(allHexes);
            const lOf = new Map(ramp.map((r) => [r.hex, r.L]));
            const ordered = args.ramp
                ? merged.slice().sort((a, b) => (lOf.get(a.hex) || 0) - (lOf.get(b.hex) || 0))
                : merged.slice().sort((a, b) => b.count - a.count);
            const top = typeof args.top === 'number' && args.top > 0 ? ordered.slice(0, args.top) : ordered;
            entries = top.map((e, i) => ({ sym: Palette.SYMBOLS[i + 1], hex: e.hex, count: e.count, L: lOf.get(e.hex) }));
        }
        const out = {
            refs: sources.map((s) => ({
                ref: s.ref, source: s.img.source, path: s.img.path, sha1: s.img.sha1,
                size: [s.img.width, s.img.height], distinct: s.pal.distinct,
            })),
            distinct: new Set(allHexes).size,
            entries,
        };
        // 单来源时保留旧字段（CLI/脚本兼容）；多来源看 refs[]
        if (sources.length === 1) {
            const s = sources[0];
            Object.assign(out, {
                ref: s.ref, source: s.img.source, path: s.img.path, sha1: s.img.sha1,
                size: [s.img.width, s.img.height], transparentCount: s.pal.transparentCount,
            });
            if (args.transparent) entries.push({ sym: '.', hex: null, count: s.pal.transparentCount });
        }
        if (args.gaps) out.gaps = Palette.coverage(allHexes);
        return out;
    },

    /** 校验 spec（不产生 PNG）；返回 warnings 便于 AI 自我检查 */
    'texture.validate': (args, ctx) => {
        const spec = specFrom(args, ctx);
        const rep = Report.analyze(spec);
        return {
            valid: true,
            file: args.file || null,
            canvas: spec.canvas,
            paletteSize: Object.keys(spec.palette).length,
            issues: rep.issues,
        };
    },

    /** 客观体检：色数/透明/包围盒/对称/孤立像素/接缝 + 带坐标的提示；ascii= true 附带字符矩阵 */
    'texture.report': (args, ctx) => {
        const spec = specFrom(args, ctx);
        const out = Object.assign({ file: args.file || null }, Report.analyze(spec));
        if (args.ascii) out.ascii = Ascii.toAscii(spec);
        return out;
    },

    /** 预览：最近邻放大 + 棋盘底（给 AI/人看）；mode: image | ascii | both */
    'texture.preview': (args, ctx) => {
        const spec = specFrom(args, ctx);
        const scale = Math.max(1, Math.min(32, Number(args.scale) || 8));
        const mode = ['image', 'ascii', 'both'].includes(args.mode) ? args.mode : 'both';
        let out = args.out;
        if (!out) {
            if (!args.file) throw new Error('内联 spec 必须给 out（预览 .png 路径）');
            out = String(args.file).replace(/\.json$/i, '') + '.preview.png';
        }
        const img = Preview.upscale(
            Render.render(spec),
            scale,
            { bg: ['checker', 'dark', 'none'].includes(args.bg) ? args.bg : 'checker' },
        );
        const buf = PNG.encode(img.width, img.height, img.data);
        const abs = outputPath(ctx, out);
        fs.mkdirSync(path.dirname(abs), { recursive: true });
        fs.writeFileSync(abs, buf);
        const res = { file: abs, width: img.width, height: img.height, scale, mode, canvas: spec.canvas };
        if (mode !== 'image') res.ascii = Ascii.toAscii(spec);
        return res;
    },

    /** 派生：把一张图 / 一个 spec 投影到目标色板（形状不变，颜色重映射） */
    'texture.recolor': (args, ctx) => {
        const sources = collectSources(args, ctx);
        const allHexes = [].concat(...sources.map((s) => s.hexes));
        const ramp = Palette.buildRamp(allHexes, args.levels ? Number(args.levels) : undefined);
        if (!ramp.length) throw new Error('目标色板为空');
        const rampHexes = ramp.map((r) => r.hex);
        let spec;
        if (args.file || args.spec) {
            spec = specFrom(args, ctx);
        } else if (args.ref) {
            const root = rootOf(ctx);
            const img = Source.resolveTexture(root, args.ref, { packDir: packDirOf(args, ctx) });
            spec = Import.toSpec(img, { source: { texture: args.ref, sha1: img.sha1 } }).spec;
        } else {
            throw new Error('需要被换色的来源：file / spec / ref');
        }
        const outSpec = Recolor.recolorSpec(spec, rampHexes, {
            map: args.map === 'nearest' ? 'nearest' : 'rank',
            bias: args.bias,
        });
        let out = null;
        if (args.out) {
            out = outputPath(ctx, args.out);
            IO.writeJsonFile(out, outSpec);
        }
        return { levels: rampHexes.length, palette: rampHexes, out, spec: outSpec };
    },

    /** 渲染 PNG（纯函数 → 字节）；不给 out 时落在 spec 同目录同名 .png */
    'texture.render': (args, ctx) => {
        const spec = specFrom(args, ctx);
        const { buf, width, height } = IO.specToPng(spec);
        let out = args.out;
        if (!out) {
            if (!args.file) throw new Error('内联 spec 必须给 out（输出 .png 路径）');
            out = String(args.file).replace(/\.json$/i, '') + '.png';
        }
        const abs = outputPath(ctx, out);
        fs.mkdirSync(path.dirname(abs), { recursive: true });
        fs.writeFileSync(abs, buf);
        return { file: abs, bytes: buf.length, canvas: [width, height] };
    },

    /** PNG → spec（改现有贴图的入口）；无损保证由内部自检兜底 */
    'texture.import': (args, ctx) => {
        const root = rootOf(ctx);
        const ref = args.ref || args.file;
        const img = Source.resolveTexture(root, ref, { packDir: packDirOf(args, ctx) });
        const r = Import.toSpec(img, { source: { texture: ref, sha1: img.sha1 } });
        let out = null;
        if (args.out) {
            out = outputPath(ctx, args.out);
            IO.writeJsonFile(out, r.spec);
        }
        return { colors: r.colors, lossless: r.lossless, size: [img.width, img.height], out, spec: r.spec };
    },

    /** spec → 包内 PNG（assets/<ns>/textures/<kind>/<name>.png） */
    'texture.write': (args, ctx) => {
        if (!args.pack) throw new Error('缺少包名参数');
        if (!ctx || !ctx.packsSourceDir) throw new Error('缺少 packsSourceDir（编辑器上下文）');
        const packDir = IO.resolvePackDir(ctx.packsSourceDir, args.pack);
        const spec = specFrom(args, ctx);
        // 名字优先级：--name > spec.target.name > spec 文件名（不让文件名盖掉 spec 里写好的落点）
        const opts = { namespace: args.namespace, kind: args.kind };
        if (args.name) opts.name = args.name;
        else if (!(spec.target && spec.target.name)) opts.name = specBaseName(args);
        const r = IO.writePackTexture(packDir, spec, opts);
        return { pack: args.pack, rel: r.rel, abs: r.abs, bytes: r.bytes, target: r.target, canvas: [r.width, r.height] };
    },

    /** 包内贴图清单（assets/<ns>/textures/**\/*.png），可直接给 texture.import 的 ref */
    'texture.textures': (args, ctx) => {
        if (!args.pack) throw new Error('缺少包名参数');
        if (!ctx || !ctx.packsSourceDir) throw new Error('缺少 packsSourceDir（编辑器上下文）');
        const packDir = IO.resolvePackDir(ctx.packsSourceDir, args.pack);
        return IO.listPackTextures(packDir);
    },

    /** 包内 spec 清单（textures/*.json） */
    'texture.list': (args, ctx) => {
        if (!args.pack) throw new Error('缺少包名参数');
        if (!ctx || !ctx.packsSourceDir) throw new Error('缺少 packsSourceDir（编辑器上下文）');
        const packDir = IO.resolvePackDir(ctx.packsSourceDir, args.pack);
        return IO.listSpecs(packDir).map((f) => {
            const rel = path.relative(packDir, f).split(path.sep).join('/');
            try {
                const spec = IO.readSpecFile(f);
                return { file: rel, ok: true, canvas: spec.canvas, paletteSize: Object.keys(spec.palette).length, target: spec.target || null };
            } catch (e) {
                return { file: rel, ok: false, error: e.message };
            }
        });
    },
};

module.exports = { commands };
