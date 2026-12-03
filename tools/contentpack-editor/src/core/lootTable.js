// lootTable.js - 掉落表图形化编辑：JSON ↔ 现代 Excel 层状结构 互转 + round-trip 对照
//
// 1.21.1 掉落表是自然层级：
//   顶层:   { type, pools: [...], random_sequence? }
//   pool:   { rolls, bonus_rolls?, random_chance?, entries: [...] }
//   entry:  { type, name?, weight?, random_chance?, bonus_rolls?, functions?: [...] }
//   function: { function, ...任意参数 }
//
// 本模块把掉落表展平成"现代 Excel 的层状结构"：每个层级一张表（layer），
// 每行 = 该层级的一个对象；跨表用 pool_index / entry_index / function_index 关联。
//   - pools 层：每一行一个 pool（rolls、bonus_rolls、random_chance + 派生 entry_count）
//   - entries 层：每一行一个 entry（type、name、weight + 派生 function_count）
//   - functions 层：每一行一个 function（function + 任意参数）
// round-trip 保证无损（不丢字段、不改值）；表格呈现 / 下拉栏是 UI 层的事。

'use strict';

function isObj(v) { return v !== null && typeof v === 'object'; }

/** 递归规范一个 pool（保留所有字段，不丢、不额外改值） */
function normalizePool(pool) {
    if (!isObj(pool)) throw new Error('pool 不是对象');
    const out = { ...pool };
    out.entries = (Array.isArray(pool.entries) ? pool.entries : []).map(normalizeEntry);
    return out;
}

/** 递归规范一个 entry（保留所有字段） */
function normalizeEntry(entry) {
    if (!isObj(entry)) throw new Error('entry 不是对象');
    const out = { ...entry };
    out.functions = Array.isArray(entry.functions) ? entry.functions.map(normalizeFunction) : entry.functions;
    return out;
}

/** 递归规范一个 function（保留所有字段） */
function normalizeFunction(fn) {
    if (!isObj(fn)) throw new Error('function 不是对象');
    return { ...fn };
}

/** 解析掉落表 JSON → 规范嵌套结构（保留所有字段） */
function parseLootTable(json) {
    if (!isObj(json)) throw new Error('掉落表不是对象');
    if (!Array.isArray(json.pools)) throw new Error('pools 缺失或不是数组');
    const out = { ...json };
    out.type = typeof json.type === 'string' ? json.type : 'minecraft:chest';
    out.pools = json.pools.map(normalizePool);
    return out;
}

// ---------- 层状结构（现代 Excel 多表） ----------

/**
 * 展平成层状结构（每层一张表，行 = 该层的一个对象）。
 * 返回:
 *   {
 *     pools:     [{ pool_index, rolls, bonus_rolls?, random_chance?, ..., entry_count }],
 *     entries:   [{ pool_index, entry_index, type, name?, weight?, random_chance?, bonus_rolls?, function_count }],
 *     functions: [{ pool_index, entry_index, function_index, function, ...任意参数 }],
 *     type?, random_sequence?   // 顶层字段
 *   }
 * entry_count / function_count 是派生计数（仅展示用，不写回）。
 */
function toLayers(json) {
    const parsed = parseLootTable(json);
    const pools = [];
    const entries = [];
    const functions = [];
    parsed.pools.forEach((p, pi) => {
        const poolRow = { ...p };
        delete poolRow.entries; // entries 进入 entries 层
        poolRow.pool_index = pi;
        pools.push(poolRow);
        (p.entries || []).forEach((e, ei) => {
            const entryRow = { ...e };
            delete entryRow.functions; // functions 进入 functions 层
            entryRow.pool_index = pi;
            entryRow.entry_index = ei;
            entries.push(entryRow);
            (e.functions || []).forEach((f, fi) => {
                functions.push({ ...f, pool_index: pi, entry_index: ei, function_index: fi });
            });
        });
    });
    // 派生计数（仅展示）
    const entryCount = new Map();
    for (const e of entries) entryCount.set(e.pool_index, (entryCount.get(e.pool_index) || 0) + 1);
    for (const p of pools) p.entry_count = entryCount.get(p.pool_index) || 0;
    const funcCount = new Map();
    for (const f of functions) {
        const key = f.pool_index + ':' + f.entry_index;
        funcCount.set(key, (funcCount.get(key) || 0) + 1);
    }
    for (const e of entries) e.function_count = funcCount.get(e.pool_index + ':' + e.entry_index) || 0;
    // 顶层字段
    const out = { pools, entries, functions };
    if (typeof json.type === 'string') out.type = json.type;
    if (typeof json.random_sequence === 'string') out.random_sequence = json.random_sequence;
    return out;
}

/**
 * 从层状结构还原掉落表 JSON。
 * 索引列（pool_index/entry_index/function_index）与派生计数（entry_count/function_count）不写入。
 */
function fromLayers(layers) {
    const pools = (layers.pools || []).map((p) => {
        const row = { ...p };
        delete row.pool_index;
        delete row.entries;
        delete row.entry_count;
        row.entries = [];
        return row;
    });
    for (const e of (layers.entries || [])) {
        const pi = e.pool_index;
        if (pi < 0 || !pools[pi]) continue;
        const row = { ...e };
        delete row.pool_index;
        delete row.entry_index;
        delete row.functions;
        delete row.function_count;
        pools[pi].entries.push(row);
    }
    for (const f of (layers.functions || [])) {
        const pi = f.pool_index, ei = f.entry_index;
        if (pi < 0 || !pools[pi] || !pools[pi].entries[ei]) continue;
        const row = { ...f };
        delete row.pool_index;
        delete row.entry_index;
        delete row.function_index;
        const entry = pools[pi].entries[ei];
        if (!entry.functions) entry.functions = [];
        entry.functions.push(row);
    }
    const out = {
        type: typeof layers.type === 'string' ? layers.type : 'minecraft:chest',
        pools,
    };
    if (typeof layers.random_sequence === 'string') out.random_sequence = layers.random_sequence;
    return out;
}

// ---------- diff / 对照 ----------

/**
 * 深度对比两个掉落表对象，返回差异列表。
 * 每个差异: { path, a, b }（path 形如 pools[0].entries[1].weight；a/b 是旧/新值，undefined=缺）。
 */
function diffLootTable(a, b) {
    const diffs = [];
    _diff(a, b, '', diffs);
    return diffs;
}

function _diff(a, b, path, diffs) {
    const aObj = isObj(a), bObj = isObj(b);
    if (!aObj || !bObj) {
        if (a !== b) diffs.push({ path: path || '(root)', a, b });
        return;
    }
    if (Array.isArray(a) || Array.isArray(b)) {
        if (!Array.isArray(a) || !Array.isArray(b)) {
            diffs.push({ path, a, b });
            return;
        }
        const len = Math.max(a.length, b.length);
        for (let i = 0; i < len; i++) _diff(a[i], b[i], path + `[${i}]`, diffs);
        return;
    }
    const keys = new Set([...Object.keys(a), ...Object.keys(b)]);
    for (const k of keys) {
        const p = path ? path + '.' + k : k;
        if (k in a && k in b) _diff(a[k], b[k], p, diffs);
        else if (k in a) diffs.push({ path: p, a: a[k], b: undefined });
        else diffs.push({ path: p, a: undefined, b: b[k] });
    }
}

/** round-trip 对照：原 JSON → 层状结构 → JSON → 与原对比。返回差异（空数组 = 无损）。 */
function verifyRoundTrip(json) {
    return diffLootTable(json, fromLayers(toLayers(json)));
}

// UMD：node（测试）require / 浏览器 <script>（window.LT）
if (typeof module !== 'undefined' && module.exports) {
    module.exports = {
        parseLootTable,
        toLayers,
        fromLayers,
        diffLootTable,
        verifyRoundTrip,
        normalizePool,
        normalizeEntry,
        normalizeFunction,
    };
} else if (typeof window !== 'undefined') {
    window.LT = {
        parseLootTable,
        toLayers,
        fromLayers,
        diffLootTable,
        verifyRoundTrip,
        normalizePool,
        normalizeEntry,
        normalizeFunction,
    };
}
