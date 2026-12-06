// normalize-loot.mjs - 掉落表归一化（一次性迁移 + 可重复检查）
//
// 目标（2026-12-07）：
//   1. 把「不符合现行理念」的旧表移进 legacy/（旧 KJS 枪蓝图/钻头、旧 T6 材料、空占位表）
//   2. 删掉指向空表的引用（含 ref 上的 set_count 空操作）
//   3. 展开单 child 的 group（旧生成器产物，语义等于 child）
//   4. 去掉默认字段（weight:1 / quality:0 / bonus_rolls:0 / 空 conditions/functions）
//   5. 校验：没有空表、没有悬空引用、没有单 child group、weight 全是 >=1 的整数
//   6. 对比「所有保留的根表」迁移前后的期望分布，必须完全一致（空引用/group 都 0 贡献）
//
// 用法：
//   node tools/loot-normalize/normalize.mjs            # dry-run，只报告
//   node tools/loot-normalize/normalize.mjs --apply    # 移动/写盘
//   node tools/loot-normalize/normalize.mjs --check    # 只校验当前数据，不迁移
//
// 包的根：contentpacks-source/sagittarius-pack
// 旧表归档到：<pack>/legacy/loot_table/（与 legacy/items 同一套“不注册、仅存档”约定）

import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const LS = require('../contentpack-editor/src/core/lootStats.js');

const ARGS = process.argv.slice(2);
const ROOT = path.resolve(ARGS.find((a) => !a.startsWith('--')) || 'contentpacks-source/sagittarius-pack');
const MODE = ARGS.includes('--apply') ? 'apply' : ARGS.includes('--check') ? 'check' : 'dry';
const LOOT = path.join(ROOT, 'data', 'sagittarius', 'loot_table');
const LEGACY = path.join(ROOT, 'legacy', 'loot_table');
const NS = 'sagittarius';

const LEGACY_TABLE_PREFIXES = [
    'blueprint/bolt/',
    'blueprint/drill/',
    'blueprint/frame/',
    'blueprint/mold/',
];
const LEGACY_TABLES = new Set([
    // 2026-12-07: T6 是保留档位（先按 T5 复制），不归档
]);

function isObj(v) { return v !== null && typeof v === 'object' && !Array.isArray(v); }
function walk(dir, out = []) {
    if (!fs.existsSync(dir)) return out;
    for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
        const p = path.join(dir, e.name);
        if (e.isDirectory()) walk(p, out);
        else if (e.name.endsWith('.json')) out.push(p);
    }
    return out;
}
function relOf(abs) { return path.relative(LOOT, abs).split(path.sep).join('/').replace(/\.json$/, ''); }
function refOf(rel) { return NS + ':' + rel; }
function readJson(abs) { return JSON.parse(fs.readFileSync(abs, 'utf-8')); }
function writeJson(abs, obj) {
    fs.mkdirSync(path.dirname(abs), { recursive: true });
    fs.writeFileSync(abs, JSON.stringify(obj, null, 1) + '\n', 'utf8');
}
function ensureDir(d) { fs.mkdirSync(d, { recursive: true }); }

function isLegacyTable(rel) {
    if (LEGACY_TABLES.has(rel)) return true;
    return LEGACY_TABLE_PREFIXES.some((p) => rel.startsWith(p));
}
function isEmptyTable(json) { return !Array.isArray(json.pools) || json.pools.length === 0; }

// ---------- 迁移 ----------

function stripDefaults(json) {
    let removed = 0;
    const cleanEntry = (e) => {
        if (!isObj(e)) return;
        for (const k of ['weight', 'quality']) {
            if (k === 'weight' && e[k] === 1) { delete e[k]; removed++; }
            if (k === 'quality' && e[k] === 0) { delete e[k]; removed++; }
        }
        if (Array.isArray(e.conditions) && e.conditions.length === 0) { delete e.conditions; removed++; }
        if (Array.isArray(e.functions) && e.functions.length === 0) { delete e.functions; removed++; }
        if (Array.isArray(e.children)) e.children.forEach(cleanEntry);
    };
    for (const p of json.pools || []) {
        if (p.bonus_rolls === 0) { delete p.bonus_rolls; removed++; }
        if (Array.isArray(p.conditions) && p.conditions.length === 0) { delete p.conditions; removed++; }
        if (Array.isArray(p.functions) && p.functions.length === 0) { delete p.functions; removed++; }
        (p.entries || []).forEach(cleanEntry);
    }
    return removed;
}

// 1.21.1 的 number provider（rolls/count/levels/...）必须有 type；旧生成器省略了 271 处。
// 带 min/max 的对象一律补 minecraft:uniform（旧实现的实际语义就是 uniform）。
function normalizeProviders(json) {
    let added = 0;
    const walk = (o) => {
        if (!o || typeof o !== 'object') return;
        if (Array.isArray(o)) { o.forEach(walk); return; }
        if ((o.min !== undefined || o.max !== undefined) && o.type === undefined) {
            o.type = 'minecraft:uniform';
            added++;
        }
        for (const v of Object.values(o)) walk(v);
    };
    walk(json);
    return added;
}

function flattenGroups(json) {
    let flattened = 0;
    let emptyGroups = 0;
    const walkEntries = (entries) => {
        const out = [];
        for (const e of entries) {
            if (!isObj(e)) { out.push(e); continue; }
            if (Array.isArray(e.children)) {
                e.children = walkEntries(e.children);
                // 只展开无条件的单 child group；有 conditions 的 group 是语义边界，保留
                if (e.type === 'minecraft:group' && e.children.length === 1 && !Array.isArray(e.conditions) && !Array.isArray(e.functions)) {
                    flattened++;
                    out.push(...walkEntries([e.children[0]]));
                    continue;
                }
                if (e.type === 'minecraft:group' && e.children.length === 0) {
                    emptyGroups++;
                    continue;
                }
            }
            out.push(e);
        }
        return out;
    };
    for (const p of json.pools || []) p.entries = walkEntries(p.entries || []);
    return { flattened, emptyGroups };
}

function removeRefsTo(json, emptyRefs, report) {
    let removedEntries = 0;
    for (const p of json.pools || []) {
        const before = Array.isArray(p.entries) ? p.entries.length : 0;
        p.entries = (p.entries || []).filter((e) => {
            if (!isObj(e)) return true;
            if (e.type === 'minecraft:loot_table' && e.value) {
                const target = e.value.includes(':') ? e.value.split(':')[1] : e.value;
                if (emptyRefs.has(target)) {
                    removedEntries++;
                    report.removedRefs.push({ from: report.current, target: e.value, functions: Array.isArray(e.functions) ? e.functions.length : 0 });
                    return false;
                }
            }
            return true;
        });
    }
    const beforePools = (json.pools || []).length;
    json.pools = (json.pools || []).filter((p) => (p.entries || []).length > 0);
    return { removedEntries, removedPools: beforePools - json.pools.length };
}

// ---------- 校验 ----------

function validate(tables) {
    const issues = [];
    const empty = new Set();
    for (const [rel, json] of tables) if (isEmptyTable(json)) empty.add(rel);
    for (const [rel, json] of tables) {
        if (isEmptyTable(json)) issues.push(`${rel}: 空表（0 池）`);
        const checkProviders = (o, where) => {
            if (!o || typeof o !== 'object') return;
            if (Array.isArray(o)) { o.forEach((v, i) => checkProviders(v, `${where}[${i}]`)); return; }
            if ((o.min !== undefined || o.max !== undefined) && o.type === undefined) {
                issues.push(`${rel}:${where} number provider 缺 type（应为 minecraft:uniform）`);
            }
            for (const [k, v] of Object.entries(o)) checkProviders(v, `${where}.${k}`);
        };
        checkProviders(json, '');
        const checkEntries = (entries, where) => {
            for (const [i, e] of (entries || []).entries()) {
                if (!isObj(e)) { issues.push(`${rel}:${where}[${i}] 不是对象`); continue; }
                if (e.type === 'minecraft:loot_table' && e.value) {
                    const target = e.value.includes(':') ? e.value.split(':')[1] : e.value;
                    if (!tables.has(target)) issues.push(`${rel}:${where}[${i}] 引用不存在的表 ${e.value}`);
                    else if (empty.has(target)) issues.push(`${rel}:${where}[${i}] 引用空表 ${e.value}`);
                }
                if (e.type === 'minecraft:group' && Array.isArray(e.children) && e.children.length === 1
                    && !Array.isArray(e.conditions) && !Array.isArray(e.functions)) {
                    issues.push(`${rel}:${where}[${i}] 单 child group（应展开）`);
                }
                if (e.weight !== undefined && (!Number.isInteger(e.weight) || e.weight < 1)) issues.push(`${rel}:${where}[${i}] weight 非 >=1 整数: ${e.weight}`);
                if (e.quality !== undefined && (!Number.isInteger(e.quality) || e.quality < 0)) issues.push(`${rel}:${where}[${i}] quality 非 >=0 整数: ${e.quality}`);
                if (e.name && String(e.name).startsWith('kubejs:')) issues.push(`${rel}:${where}[${i}] 旧 KJS 物品 ${e.name}`);
                if (Array.isArray(e.children)) checkEntries(e.children, where + '.children');
            }
        };
        for (const [pi, p] of (json.pools || []).entries()) {
            if (!Array.isArray(p.entries) || p.entries.length === 0) issues.push(`${rel}:pools[${pi}] 空池`);
            if (p.bonus_rolls === 0) issues.push(`${rel}:pools[${pi}] bonus_rolls=0（应删除默认值）`);
            checkEntries(p.entries, `pools[${pi}].entries`);
        }
    }
    return { issues, empty };
}

// ---------- 期望分布快照 ----------

function rootRels(tables) {
    const inbound = new Map();
    const refs = (entries, out) => {
        for (const e of entries || []) {
            if (!isObj(e)) continue;
            if (e.type === 'minecraft:loot_table' && e.value) out.push(e.value.split(':')[1] || e.value);
            if (Array.isArray(e.children)) refs(e.children, out);
        }
    };
    for (const [rel, json] of tables) {
        const out = [];
        for (const p of json.pools || []) refs(p.entries, out);
        for (const r of out) inbound.set(r, (inbound.get(r) || 0) + 1);
    }
    return [...tables.keys()].filter((rel) => !inbound.has(rel));
}

function snapshot(tables, rels) {
    const out = new Map();
    const resolve = (ref) => {
        const r = ref.includes(':') ? ref.split(':')[1] : ref;
        const t = tables.get(r);
        return t || null;
    };
    for (const rel of rels) {
        const t = tables.get(rel);
        if (!t) continue;
        try {
            const r = LS.analyze(t, { resolve, maxDepth: 8 });
            const items = new Map(r.items.map((i) => [i.id, LS.formatFraction(i.expected)]));
            out.set(rel, { total: LS.formatFraction(r.totals.expectedItems), items });
        } catch (e) {
            out.set(rel, { error: String(e.message || e) });
        }
    }
    return out;
}

function compare(before, after) {
    const diffs = [];
    for (const [rel, b] of before) {
        const a = after.get(rel);
        if (!a) { diffs.push(`${rel}: 迁移后表不存在`); continue; }
        if (b.error || a.error) { if (b.error !== a.error) diffs.push(`${rel}: 错误变化 ${b.error} -> ${a.error}`); continue; }
        if (b.total !== a.total) diffs.push(`${rel}: 总期望 ${b.total} -> ${a.total}`);
        const keys = new Set([...b.items.keys(), ...a.items.keys()]);
        for (const k of keys) {
            if (b.items.get(k) !== a.items.get(k)) diffs.push(`${rel}: ${k} ${b.items.get(k) || '缺失'} -> ${a.items.get(k) || '缺失'}`);
        }
    }
    return diffs;
}

// ---------- main ----------

const files = walk(LOOT);
const tables = new Map();
for (const abs of files) tables.set(relOf(abs), readJson(abs));

if (MODE === 'check') {
    const { issues } = validate(tables);
    console.log(issues.length ? issues.join('\n') : 'OK: 没有发现空表/悬空引用/单 child group/非整数 weight');
    process.exit(issues.length ? 1 : 0);
}

const report = {
    before: tables.size,
    archived: [],
    removedRefs: [],
    removedPools: 0,
    flattenedGroups: 0,
    emptyGroups: 0,
    defaultsRemoved: 0,
    providersAdded: 0,
    after: 0,
    diffs: [],
    issues: [],
    current: null,
};

const empty = new Set([...tables].filter(([, j]) => isEmptyTable(j)).map(([r]) => r));
const legacy = new Set([...tables.keys()].filter(isLegacyTable));
// 空表 + 旧表都归档；空表里也有旧 family 的，不重复
const archive = new Set([...empty, ...legacy]);

const working = new Map();
for (const [rel, json] of tables) {
    if (archive.has(rel)) continue;
    working.set(rel, JSON.parse(JSON.stringify(json)));
}

// 期望对比：只对迁移后保留、且迁移前也存在、且有其它表引用/或已知根的表做
// 根 = 迁移前后都没有 inbound 的表。这里直接用迁移前的 root 列表，排除被归档的表。
const roots = rootRels(tables).filter((rel) => working.has(rel));
const beforeSnap = snapshot(tables, roots);

for (const [rel, json] of working) {
    report.current = rel;
    const refs = removeRefsTo(json, empty, report);
    report.removedPools += refs.removedPools;
    const flat = flattenGroups(json);
    report.flattenedGroups += flat.flattened;
    report.emptyGroups += flat.emptyGroups;
    report.defaultsRemoved += stripDefaults(json);
    report.providersAdded += normalizeProviders(json);
}

const afterSnap = snapshot(working, roots);
report.diffs = compare(beforeSnap, afterSnap);
const v = validate(working);
report.issues = v.issues;
report.after = working.size;

if (report.diffs.length || report.issues.length) {
    console.log(`mode=${MODE} 预检失败：期望差异 ${report.diffs.length}，校验问题 ${report.issues.length}`);
    if (report.diffs.length) console.log(report.diffs.slice(0, 30).join('\n'));
    if (report.issues.length) console.log(report.issues.slice(0, 30).join('\n'));
    process.exit(1);
}

// 归档
if (MODE === 'apply') {
    ensureDir(LEGACY);
    for (const rel of [...archive].sort()) {
        const src = path.join(LOOT, rel + '.json');
        const dst = path.join(LEGACY, rel + '.json');
        if (!fs.existsSync(src)) continue;
        ensureDir(path.dirname(dst));
        if (fs.existsSync(dst)) throw new Error('归档目标已存在: ' + dst);
        fs.renameSync(src, dst);
        report.archived.push(rel);
    }
    // 清掉搬空的旧目录（只删空目录）
    const prune = (dir) => {
        if (!fs.existsSync(dir)) return;
        for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
            if (e.isDirectory()) prune(path.join(dir, e.name));
        }
        try { if (fs.readdirSync(dir).length === 0 && dir !== LOOT) fs.rmdirSync(dir); } catch { /* 忽略 */ }
    };
    prune(LOOT);
    for (const [rel, json] of working) writeJson(path.join(LOOT, rel + '.json'), json);
}

// 输出
console.log(`mode=${MODE} 表 ${report.before} -> ${report.after}`);
console.log(`归档 ${archive.size} 张（空表 ${empty.size} + 旧表 ${legacy.size}）`);
console.log(`删除空表引用条目 ${report.removedRefs.length}，连带删池 ${report.removedPools}`);
console.log(`展开单 child group ${report.flattenedGroups}，删除空 group ${report.emptyGroups}`);
console.log(`删除默认字段 ${report.defaultsRemoved}`);
console.log(`补齐 number provider type ${report.providersAdded}`);
console.log(`期望分布差异 ${report.diffs.length}`);
console.log(`校验问题 ${report.issues.length}`);
if (report.diffs.length) console.log(report.diffs.slice(0, 30).join('\n'));
if (report.issues.length) console.log(report.issues.slice(0, 30).join('\n'));
if (report.removedRefs.length) {
    const byTarget = {};
    for (const r of report.removedRefs) byTarget[r.target] = (byTarget[r.target] || 0) + 1;
    console.log('空引用目标:', Object.entries(byTarget).sort((a, b) => b[1] - a[1]).slice(0, 20).map(([k, v]) => `${k}×${v}`).join(', '));
}
console.log('归档清单:');
for (const rel of [...archive].sort()) console.log('  ' + rel);

if (report.diffs.length || report.issues.length) process.exitCode = 1;
