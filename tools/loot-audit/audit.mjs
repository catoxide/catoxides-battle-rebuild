// loot-audit - 掉落表「广域对比」导出：把一堆表压成 AI 能读的对比矩阵
//
// 用途（2026-12-07 用户需求）：
//   想用 AI 做「整体数据设计」——比如从现有数据里挑适合填进 theme 表的物品、
//   把 6 个 theme 的权重/数量调和一致。直接喂原始 JSON 又大又噪，AI 读不出结构；
//   这个脚本把 loot_table 目录压成三样东西：
//     1. 概览表：每张表的池数 / 条目数 / 去重物品 / 权重和；
//     2. 主题×物品矩阵：同一物品在哪些表里、权重多少（一眼看出缺漏与偏斜）；
//     3. 问题清单：同名物品权重不一致、只出现在单表的物品、未注册物品 id。
//   产出 Markdown（给人/AI 看）+ JSON（给脚本/后续 diff 用）。
//
// 用法：
//   node tools/loot-audit/audit.mjs --dir contentpacks-source/sagittarius-pack/data/sagittarius/loot_table/theme
//   node tools/loot-audit/audit.mjs --dir <目录> --catalog <实例>/config/catoxidesbattlerebuild/block-catalog.json
//   node tools/loot-audit/audit.mjs --dir <目录> --json out/audit.json --md out/audit.md
//
// 只读：不修改任何表。
import fs from 'node:fs';
import path from 'node:path';

// ---------- 参数 ----------
const argv = process.argv.slice(2);
const arg = (name, def = null) => {
    const i = argv.indexOf('--' + name);
    return i >= 0 && argv[i + 1] ? argv[i + 1] : def;
};
const DIR = arg('dir');
if (!DIR) {
    console.error('用法: node tools/loot-audit/audit.mjs --dir <loot_table 目录> [--catalog <block-catalog.json>] [--json out.json] [--md out.md]');
    process.exit(2);
}
const CATALOG = arg('catalog');
const OUT_JSON = arg('json');
const OUT_MD = arg('md');
const MAX_MATRIX_ROWS = Number(arg('max-rows', '400')) || 400;

// ---------- 读目录 ----------
/** 递归收集 *.json → [{id, rel, json}]，id = ns:rel（去掉 .json） */
function collect(dir) {
    const out = [];
    const walk = (d) => {
        for (const en of fs.readdirSync(d, { withFileTypes: true })) {
            const p = path.join(d, en.name);
            if (en.isDirectory()) { walk(p); continue; }
            if (!en.name.endsWith('.json')) continue;
            const rel = path.relative(dir, p).split(path.sep).join('/').replace(/\.json$/, '');
            try {
                out.push({ id: rel, rel, json: JSON.parse(fs.readFileSync(p, 'utf8')) });
            } catch (e) {
                out.push({ id: rel, rel, error: String(e.message || e) });
            }
        }
    };
    walk(dir);
    return out.sort((a, b) => a.rel.localeCompare(b.rel));
}

// ---------- 解析 ----------
const num = (v, def = 1) => (typeof v === 'number' ? v : def);

/** count 提供器 → "1-4" / "3" */
function countRange(c) {
    if (c == null) return '1';
    if (typeof c === 'number') return String(c);
    if (typeof c === 'object') {
        if (typeof c.min === 'number' && typeof c.max === 'number') return c.min === c.max ? String(c.min) : `${c.min}-${c.max}`;
        if (typeof c.value === 'number') return String(c.value);
    }
    return '?';
}

/** 单条 entry → [{item, weight, count}]（group 递归展开，ref 跳过并记引用） */
function flattenEntries(entries, weightHint = 1) {
    const items = [];
    const refs = [];
    const walk = (list) => {
        for (const e of list || []) {
            if (!e || typeof e !== 'object') continue;
            if (e.type === 'minecraft:item' && typeof e.name === 'string') {
                const count = (e.functions || []).find((f) => f && f.function === 'minecraft:set_count');
                items.push({ item: e.name, weight: num(e.weight, weightHint), count: countRange(count && count.count) });
            } else if (e.type === 'minecraft:loot_table' && typeof e.value === 'string') {
                refs.push(e.value);
            } else if (Array.isArray(e.children)) {
                walk(e.children);
            }
        }
    };
    walk(entries);
    return { items, refs };
}

/** 一张表 → {items:[{item,weight,count}], refs:[], pools, rolls} */
function summarize(table) {
    const items = [];
    const refs = [];
    for (const pool of table.pools || []) {
        const rolls = countRange(pool.rolls);
        const flat = flattenEntries(pool.entries);
        for (const it of flat.items) items.push({ ...it, rolls });
        refs.push(...flat.refs);
    }
    // 同名物品合并（同表里多次出现 → 权重相加，count 保留首个）
    const byItem = new Map();
    for (const it of items) {
        const cur = byItem.get(it.item);
        if (cur) cur.weight += it.weight;
        else byItem.set(it.item, { ...it });
    }
    return { items: [...byItem.values()], refs: [...new Set(refs)], pools: (table.pools || []).length };
}

// ---------- 名字（可选） ----------
let nameOf = () => null;
if (CATALOG && fs.existsSync(CATALOG)) {
    try {
        const cat = JSON.parse(fs.readFileSync(CATALOG, 'utf8'));
        const map = new Map((cat.items || []).map((i) => [i.id, i.name]));
        nameOf = (id) => map.get(id) || null;
    } catch { /* 名字只是锦上添花 */ }
} else if (CATALOG) {
    console.error(`! 目录快照不存在，跳过名字解析: ${CATALOG}`);
}

// ---------- 汇总 ----------
const files = collect(DIR);
const tables = files.filter((f) => !f.error).map((f) => ({ id: f.id, rel: f.rel, ...summarize(f.json) }));
const errors = files.filter((f) => f.error).map((f) => ({ rel: f.rel, error: f.error }));

const matrix = new Map(); // item -> {item, byTable: Map(tableId -> weight), counts:Set}
for (const t of tables) {
    for (const it of t.items) {
        if (!matrix.has(it.item)) matrix.set(it.item, { item: it.item, byTable: new Map(), counts: new Set() });
        const row = matrix.get(it.item);
        row.byTable.set(t.id, it.weight);
        row.counts.add(it.count);
    }
}

const rows = [...matrix.values()].map((r) => ({
    item: r.item,
    name: nameOf(r.item),
    tables: [...r.byTable.keys()],
    weights: Object.fromEntries([...r.byTable.entries()]),
    counts: [...r.counts],
    totalWeight: [...r.byTable.values()].reduce((a, b) => a + b, 0),
}));
rows.sort((a, b) => b.tables.length - a.tables.length || a.item.localeCompare(b.item));

const inconsistent = rows.filter((r) => r.tables.length > 1 && new Set(Object.values(r.weights)).size > 1);
const single = rows.filter((r) => r.tables.length === 1);
const countMismatch = rows.filter((r) => r.counts.length > 1);
const unknown = CATALOG ? rows.filter((r) => !nameOf(r.item)) : [];

const overview = tables.map((t) => ({
    table: t.id,
    pools: t.pools,
    entries: t.items.length,
    weightSum: t.items.reduce((a, b) => a + b.weight, 0),
    refs: t.refs.length,
}));

// ---------- Markdown ----------
const esc = (s) => String(s).replace(/\|/g, '\\|');
const md = [];
md.push(`# 掉落表对比报告`);
md.push('');
md.push(`目录：\`${DIR}\``);
md.push(`表数：${tables.length} · 去重物品：${rows.length} · 生成：${new Date().toISOString()}`);
if (errors.length) md.push(`解析失败：${errors.length}（${errors.map((e) => e.rel).join(', ')}）`);
md.push('');
md.push('## 1. 概览');
md.push('');
md.push('| 表 | 池 | 去重物品 | 权重和 | 引用子表 |');
md.push('|---|---:|---:|---:|---:|');
for (const o of overview) md.push(`| \`${o.table}\` | ${o.pools} | ${o.entries} | ${o.weightSum} | ${o.refs} |`);

md.push('');
md.push('## 2. 主题 × 物品矩阵（权重；— = 该表没有）');
md.push('');
const tableIds = tables.map((t) => t.id);
md.push('| 物品 | 名字 | ' + tableIds.map((t) => '`' + t + '`').join(' | ') + ' | 出现 |');
md.push('|---|---|' + tableIds.map(() => '---:').join('|') + '|---:|');
for (const r of rows.slice(0, MAX_MATRIX_ROWS)) {
    md.push(`| \`${esc(r.item)}\` | ${esc(r.name || '')} | ` + tableIds.map((t) => (r.weights[t] == null ? '—' : r.weights[t])).join(' | ') + ` | ${r.tables.length} |`);
}
if (rows.length > MAX_MATRIX_ROWS) md.push(`| … | 还有 ${rows.length - MAX_MATRIX_ROWS} 行，见 JSON | | |`);

md.push('');
md.push('## 3. 需要调和的问题');
md.push('');
md.push(`### 3.1 同一物品在各表权重不一致（${inconsistent.length}）`);
for (const r of inconsistent.slice(0, 80)) {
    const cells = Object.entries(r.weights).map(([t, w]) => `${t.split('/').pop()}=${w}`).join(' ');
    md.push(`- \`${r.item}\`：${cells}`);
}
md.push('');
md.push(`### 3.2 只出现在一张表的物品（${single.length}）`);
for (const r of single.slice(0, 120)) md.push(`- \`${r.item}\`（${r.tables[0]}，w=${r.weights[r.tables[0]]}）`);
md.push('');
md.push(`### 3.3 同一物品数量区间不一致（${countMismatch.length}）`);
for (const r of countMismatch.slice(0, 80)) md.push(`- \`${r.item}\`：${r.counts.join(' / ')}`);
if (CATALOG) {
    md.push('');
    md.push(`### 3.4 未在本实例注册的物品（${unknown.length}）`);
    for (const r of unknown.slice(0, 120)) md.push(`- \`${r.item}\``);
}

const report = { dir: DIR, generatedAt: new Date().toISOString(), tables: overview, rows, inconsistent: inconsistent.map((r) => r.item), single: single.map((r) => r.item), countMismatch: countMismatch.map((r) => r.item), unknown: unknown.map((r) => r.item), errors };

// ---------- 输出 ----------
if (OUT_MD) {
    fs.mkdirSync(path.dirname(path.resolve(OUT_MD)), { recursive: true });
    fs.writeFileSync(OUT_MD, md.join('\n'), 'utf8');
    console.log(`MD  → ${OUT_MD}`);
}
if (OUT_JSON) {
    fs.mkdirSync(path.dirname(path.resolve(OUT_JSON)), { recursive: true });
    fs.writeFileSync(OUT_JSON, JSON.stringify(report, null, 2), 'utf8');
    console.log(`JSON→ ${OUT_JSON}`);
}
if (!OUT_MD && !OUT_JSON) console.log(md.join('\n'));
else {
    console.log(`表 ${tables.length} · 去重物品 ${rows.length} · 权重不一致 ${inconsistent.length} · 单表物品 ${single.length} · 数量不一致 ${countMismatch.length}` + (CATALOG ? ` · 未注册 ${unknown.length}` : ''));
}
