// instanceCatalog.js - 运行实例的注册表快照（离线只读）
//
// 给编辑器用的「真源」：这个实例到底注册了哪些物品/方块、它们叫什么名字、
// 方块有哪些状态属性、各自允许什么取值。
//
// 数据来自 <实例>/config/catoxidesbattlerebuild/block-catalog.json —— 由主 mod 的
// BlockCatalog 在客户端启动到主菜单时写出（注册表已冻结、I18n 已加载、lang 已解析）。
// 编辑器不自己解析 mod jar 猜注册内容（Java 注册的方块在数据文件里根本没有），
// 只读这份快照；快照过期时明确提示，而不是悄悄用旧数据。
//
// 用途（2026-12-07 按实际需求收敛）：
//   1. 掉落表：物品 id 的补全 / 校验 / 按中文名查找；
//   2. 结构预览：方块是否真的注册过（缺前置 mod 时游戏里会变空气）、
//      蓝图里的 [state=value] 是否是合法状态。
//
// 刻意不做：配方/掉落「获取途径」—— 那是 JEI 的职责，编辑器不重复造。
'use strict';

const fs = require('fs');
const path = require('path');
const JarReader = require('./jarReader');

/** 快照相对实例根的位置（BlockCatalog.java localTarget() 的镜像） */
const CATALOG_REL = path.join('config', 'catoxidesbattlerebuild', 'block-catalog.json');

/** 实例候选根：run/<side>（Gradle runs 的实际工作目录）+ run/（旧布局） */
function instanceDirs(projectRoot) {
    if (!projectRoot) return [];
    const out = [];
    const runRoot = path.join(projectRoot, 'run');
    let sides = [];
    try {
        sides = fs.readdirSync(runRoot, { withFileTypes: true })
            .filter((e) => e.isDirectory())
            .map((e) => e.name)
            .filter((n) => n !== 'mods' && n !== 'saves' && n !== 'logs')
            .sort();
    } catch { /* 没有 run 目录 */ }
    for (const s of sides) out.push(path.join(runRoot, s));
    out.push(runRoot);
    return out;
}

/** 定位实例快照 */
function findCatalog(projectRoot) {
    for (const dir of instanceDirs(projectRoot)) {
        const file = path.join(dir, CATALOG_REL);
        if (fs.existsSync(file)) return { instanceDir: dir, file };
    }
    return null;
}

/** 最近修改的 jar（判定快照是否过期用；不读内容，只 stat） */
function newestJar(instanceDir) {
    let best = null;
    for (const sub of ['mods', 'contentpacks']) {
        const dir = path.join(instanceDir, sub);
        let files = [];
        try { files = fs.readdirSync(dir); } catch { continue; }
        for (const f of files) {
            if (!f.toLowerCase().endsWith('.jar')) continue;
            const p = path.join(dir, f);
            let mtime = 0;
            try { mtime = fs.statSync(p).mtimeMs; } catch { continue; }
            if (!best || mtime > best.mtime) best = { file: f, mtime };
        }
    }
    return best;
}

/**
 * 从实例 jar 里读「当前实际装了哪些 mod / 内容包」。
 *
 * 为什么需要：快照只记「写快照那次装了什么」。用户卸掉 quark 后快照里仍有
 * quark 的方块，游戏里这些方块会静默变空气（design/TODO P0 的形态）。
 * 只读元数据，不读资源：
 *   · META-INF/neoforge.mods.toml / mods.toml → 全部 modId
 *   · fabric.mod.json → id
 *   · 内容包 jar 的 MANIFEST Module-Name
 * @returns {Set<string>} 空集 = 一个都没解析出来（调用方应跳过缺失判定，避免误报）
 */
function installedModIds(instanceDir) {
    const ids = new Set();
    for (const sub of ['mods', 'contentpacks']) {
        const dir = path.join(instanceDir, sub);
        let files = [];
        try { files = fs.readdirSync(dir); } catch { continue; }
        for (const f of files) {
            if (!f.toLowerCase().endsWith('.jar')) continue;
            const jarPath = path.join(dir, f);
            try {
                const a = JarReader.openArchive(jarPath);
                const names = a.list();
                const toml = names.find((n) => /^META-INF\/(neoforge\.)?mods\.toml$/.test(n));
                if (toml) {
                    const text = a.read(toml).toString('utf8');
                    for (const m of text.matchAll(/modId\s*=\s*"([^"]+)"/g)) ids.add(m[1]);
                }
                const fabric = names.find((n) => n === 'fabric.mod.json');
                if (fabric) {
                    const m = /"id"\s*:\s*"([^"]+)"/.exec(a.read(fabric).toString('utf8'));
                    if (m) ids.add(m[1]);
                }
                const manifest = names.find((n) => n === 'META-INF/MANIFEST.MF');
                if (manifest && !toml) {
                    const text = a.read(manifest).toString('utf8');
                    const m = /^Module-Name:\s*(.+)$/m.exec(text);
                    if (m) ids.add(m[1].trim());
                }
            } catch { /* 坏 jar 跳过；缺失判定据此不误报 */ }
        }
    }
    return ids;
}

/** 加载器自带的伪 mod，不算「未安装」 */
const PSEUDO_MODS = new Set(['minecraft', 'neoforge', 'forge', 'fml', 'java']);

/** modId / 内容包 id 归一：内容包的 jar 名用连字符（tech-tree-pack），注册表里是下划线（tech_tree_pack） */
function normModId(id) {
    return String(id || '').toLowerCase().replace(/-/g, '_');
}

/** 本工程自己的 mod id（dev 环境主 mod 不是 jar，别把它判成「没装」） */
function projectModId(projectRoot) {
    try {
        const text = fs.readFileSync(path.join(projectRoot, 'gradle.properties'), 'utf8');
        const m = /^\s*mod_id\s*=\s*(\S+)/m.exec(text);
        return m ? m[1].trim() : null;
    } catch { return null; }
}

/**
 * 读快照并判定新鲜度（装/换过 mod 后快照不会自动更新，必须提示）。
 * @returns {{instanceDir, file, generatedAt, stale, reasons, items:Map, blocks:Map,
 *            missingMods:string[]}|null}
 */
function load(projectRoot) {
    const found = findCatalog(projectRoot);
    if (!found) return null;
    let raw;
    try { raw = JSON.parse(fs.readFileSync(found.file, 'utf8')); } catch { return null; }
    if (!raw || !Array.isArray(raw.items) || !Array.isArray(raw.blocks)) return null;

    const reasons = [];
    // ① 快照自报的实例目录 ≠ 本次解析到的实例目录
    const snapDir = raw.instance && raw.instance.directory;
    if (snapDir && path.resolve(snapDir).toLowerCase() !== path.resolve(found.instanceDir).toLowerCase()) {
        reasons.push('快照来自另一个实例目录：' + snapDir);
    }
    // ② 有 jar 比快照新 → 注册表可能已变（物品被删/名字被改）
    const jar = newestJar(found.instanceDir);
    let snapAt = 0;
    try { snapAt = fs.statSync(found.file).mtimeMs; } catch { /* 忽略 */ }
    if (jar && jar.mtime > snapAt) reasons.push('有 jar 比快照新：' + jar.file);

    const items = new Map();
    for (const it of raw.items) {
        if (it && typeof it.id === 'string') {
            items.set(it.id, {
                id: it.id,
                name: it.name || it.id,
                group: it.group || 'mod',
                modId: it.modId || it.id.split(':')[0],
                blockItem: !!it.blockItem,
            });
        }
    }
    const blocks = new Map();
    for (const b of raw.blocks) {
        if (b && typeof b.id === 'string') {
            blocks.set(b.id, {
                id: b.id,
                name: b.name || b.id,
                group: b.group || 'mod',
                modId: b.modId || b.id.split(':')[0],
                // {prop: {type, values:[...], default}}
                properties: b.properties && typeof b.properties === 'object' ? b.properties : {},
            });
        }
    }
    // ③ 快照里有、但现在没装的 mod：这些方块在游戏里会被静默替换成空气（P0 形态）
    const installed = new Set([...installedModIds(found.instanceDir)].map(normModId));
    const ownMod = projectModId(projectRoot);
    if (ownMod) installed.add(normModId(ownMod));
    const isInstalled = (id) => {
        const k = normModId(id);
        if (installed.has(k)) return true;
        // 内容包的 Module-Name 与注册表里的包 id 可能差一个后缀（sagittarius vs sagittarius_pack）；
        // 按「前缀 + 分隔」宽松匹配，宁可少报也不误报。
        for (const x of installed) {
            if (x === k) return true;
            if (x.startsWith(k + '_') || k.startsWith(x + '_')) return true;
        }
        return false;
    };
    const missingMods = new Set();
    if (installed.size) {
        for (const it of items.values()) {
            if (!PSEUDO_MODS.has(it.modId) && !isInstalled(it.modId)) {
                it.missingMod = true;
                missingMods.add(it.modId);
            }
        }
        for (const b of blocks.values()) {
            if (!PSEUDO_MODS.has(b.modId) && !isInstalled(b.modId)) {
                b.missingMod = true;
                missingMods.add(b.modId);
            }
        }
        if (missingMods.size) {
            reasons.push('快照里有但现在没装：' + [...missingMods].sort().join(', '));
        }
    }

    return {
        instanceDir: found.instanceDir,
        file: found.file,
        generatedAt: raw.generatedAt || '',
        stale: reasons.length > 0,
        reasons,
        items,
        blocks,
        missingMods: [...missingMods].sort(),
    };
}

// ==================== 查询 / 校验 ====================

/** 归一成 ns:path（缺命名空间补 minecraft） */
function normId(id) {
    const s = String(id || '').trim();
    return s.includes(':') ? s : 'minecraft:' + s;
}

/** 拆 "ns:path[prop=val,prop2=val2]" → {id, props} */
function parseBlockRef(ref) {
    const s = String(ref || '').trim();
    const i = s.indexOf('[');
    if (i < 0 || !s.endsWith(']')) return { id: normId(s), props: null };
    const props = {};
    for (const kv of s.slice(i + 1, -1).split(',')) {
        const eq = kv.indexOf('=');
        if (eq > 0) props[kv.slice(0, eq).trim()] = kv.slice(eq + 1).trim();
    }
    return { id: normId(s.slice(0, i)), props };
}

/**
 * 校验一个方块引用（蓝图/结构里的 "ns:id[props]"）。
 * @returns {{id:string, name:string, ok:boolean, registered:boolean,
 *            errors:{code:string, prop?:string, value?:string, message:string}[]}}
 *   code: block-unknown | prop-unknown | value-invalid | state-malformed
 */
function validateBlockRef(cat, ref) {
    const { id, props } = parseBlockRef(ref);
    const errors = [];
    const block = cat ? cat.blocks.get(id) : null;
    if (!block) {
        errors.push({ code: 'block-unknown', message: '方块未在本实例注册（缺前置 mod？游戏里会变空气）' });
        return { id, name: id, ok: false, registered: false, errors };
    }
    if (block.missingMod) {
        errors.push({
            code: 'mod-missing',
            message: '所属 mod「' + block.modId + '」在当前实例里没装（快照是旧的）——游戏里会变空气',
        });
        return { id, name: block.name, ok: false, registered: false, errors };
    }
    if (props) {
        const declared = block.properties || {};
        for (const [p, v] of Object.entries(props)) {
            const def = declared[p];
            if (!def) {
                errors.push({ code: 'prop-unknown', prop: p, value: v, message: '属性不存在：' + p });
                continue;
            }
            if (Array.isArray(def.values) && def.values.length && !def.values.includes(v)) {
                errors.push({
                    code: 'value-invalid', prop: p, value: v,
                    message: '属性 ' + p + ' 没有取值 ' + v + '（合法：' + def.values.join('/') + '）',
                });
            }
        }
    }
    return { id, name: block.name, ok: errors.length === 0, registered: true, errors };
}

/** 按 id 或显示名查找物品（子串、忽略大小写）；limit 默认 50 */
function searchItems(cat, query, limit = 50) {
    if (!cat) return [];
    const q = String(query || '').trim().toLowerCase();
    if (!q) return [];
    const out = [];
    for (const it of cat.items.values()) {
        if (it.id.toLowerCase().includes(q) || String(it.name).toLowerCase().includes(q)) {
            out.push(it);
            if (out.length >= limit) break;
        }
    }
    return out;
}

/** 汇总（界面顶部提示用） */
function stats(cat) {
    if (!cat) return { items: 0, blocks: 0, stale: false, reasons: [] };
    return { items: cat.items.size, blocks: cat.blocks.size, stale: cat.stale, reasons: cat.reasons };
}

// ==================== 缓存 ====================

const cache = { key: null, at: 0, value: null };
const CACHE_TTL = 60 * 1000;

function signature(projectRoot) {
    const found = findCatalog(projectRoot);
    if (!found) return projectRoot + '|none';
    let at = 0;
    try { at = fs.statSync(found.file).mtimeMs; } catch { /* 忽略 */ }
    const jar = newestJar(found.instanceDir);
    return projectRoot + '|' + found.file + '|' + at + '|' + (jar ? jar.file + '@' + Math.round(jar.mtime) : '');
}

/** 带缓存：同签名 60s 内复用（掉落表/结构编辑器会反复要） */
function get(projectRoot) {
    const key = signature(projectRoot);
    if (cache.key === key && Date.now() - cache.at < CACHE_TTL) return cache.value;
    const value = load(projectRoot);
    cache.key = key;
    cache.at = Date.now();
    cache.value = value;
    return value;
}

function resetCache() {
    cache.key = null;
    cache.at = 0;
    cache.value = null;
}

module.exports = {
    CATALOG_REL,
    instanceDirs,
    findCatalog,
    load,
    get,
    resetCache,
    stats,
    normId,
    parseBlockRef,
    validateBlockRef,
    searchItems,
};
