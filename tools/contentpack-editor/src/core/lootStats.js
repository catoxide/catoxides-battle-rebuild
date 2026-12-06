// lootStats.js - 掉落表统计（精确有理数，不做浮点近似）
//
// 为什么单独一个模块：掉落表 UI 里最常被问的三件事 ——
//   ① 这个池里每个条目抽到的概率是多少？
//   ② 开一次箱子/打一次怪，整体期望产出多少物品？
//   ③ 嵌套子池（loot_table 条目引用另一张表）加起来是多少？
// 全部用 BigInt 分数算，只有在最后显示时才转百分比；不把 1/3 写成 0.333333 再乘回去。
//
// 语义（与 1.21.1 原版对齐，见各函数注释）：
//   - pool.rolls / bonus_rolls：数字或 {min,max,type}（uniform/binomial/constant）；
//     bonus_rolls 按 luck 缩放（默认 luck=0，可用 analyze(table,{luck:2}) 覆盖）
//   - pool.random_chance：整个池每次 roll 的运行概率
//   - entry.weight：整数权重（原版 codec 是 IntProvider 之外的 int；小数会让数据包加载失败）
//   - entry.random_chance：条目额外概率
//   - entry.type = item | empty | loot_table | group | sequence | alternatives | dynamic
//   - group：原版会把 children 展开进同一个池，与同池其它条目一起参与权重抽取
//     （group 自身的 weight 不参与选择）；这里按同样方式统计
//   - functions：只把 set_count（以及 limit_count 的上限）计入期望数量；
//     其余函数（附魔/组件/耐久）不改变物品数量，不参与期望
//
// API：
//   analyze(table, { resolve(ref) -> table|null, maxDepth }) → 统计结果
//   collectRefs(table) → 直接引用的子池 id 列表
//   integerizePool(pool) → 把池内权重放大成整数（比例不变），原地修改
//   parseItemLines(text) → 批量添加物品的文本解析
//   Frac / percentText / formatFraction / toNumber
//
// 浏览器挂 window.LootStats；node 侧 module.exports（契约测试用）。

'use strict';

// 用 IIFE 包住：经典 <script> 共享全局词法作用域，多个模块都在顶层声明 `const API`
// 会直接抛 "Identifier 'API' has already been declared"（真实 index.html 同样会中招）。
(function () {

const ZERO = { n: 0n, d: 1n };
const ONE = { n: 1n, d: 1n };

function isObj(v) { return v !== null && typeof v === 'object' && !Array.isArray(v); }
function nz(v, fallback) { return v === undefined || v === null || v === '' ? fallback : v; }

// ---------- 精确有理数 ----------

function gcd(a, b) {
    a = a < 0n ? -a : a;
    b = b < 0n ? -b : b;
    while (b) { const t = a % b; a = b; b = t; }
    return a;
}

function make(n, d) {
    n = BigInt(n);
    d = d === undefined ? 1n : BigInt(d);
    if (d === 0n) throw new Error('分数分母不能为 0');
    if (d < 0n) { n = -n; d = -d; }
    const g = gcd(n, d) || 1n;
    return { n: n / g, d: d / g };
}

/** 任意数字/字符串 → 精确分数（十进制字符串按字面展开，不经 float 运算） */
function from(v) {
    if (v && typeof v === 'object') {
        if ('n' in v && 'd' in v) return make(BigInt(v.n), BigInt(v.d));
        throw new Error('不是分数: ' + JSON.stringify(v));
    }
    if (typeof v === 'bigint') return make(v);
    if (typeof v === 'number') {
        if (!Number.isFinite(v)) throw new Error('不是有限数: ' + v);
        return from(String(v));
    }
    if (typeof v === 'string') {
        const s = v.trim();
        const fr = /^([+-]?\d+)\s*\/\s*(\d+)$/.exec(s);
        if (fr) return make(BigInt(fr[1]), BigInt(fr[2]));
        const m = /^([+-]?)(\d+)(?:\.(\d*))?(?:[eE]([+-]?\d+))?$/.exec(s);
        if (!m) throw new Error('不是数字: ' + v);
        const sign = m[1] === '-' ? -1n : 1n;
        const frac = m[3] || '';
        let n = BigInt(m[2] + frac);
        let d = 10n ** BigInt(frac.length);
        const exp = BigInt(m[4] || '0');
        if (exp > 0n) n *= 10n ** exp;
        else if (exp < 0n) d *= 10n ** (-exp);
        return make(sign * n, d);
    }
    throw new Error('无法转成分数: ' + String(v));
}

function add(a, b) { return make(a.n * b.d + b.n * a.d, a.d * b.d); }
function sub(a, b) { return make(a.n * b.d - b.n * a.d, a.d * b.d); }
function mul(a, b) { return make(a.n * b.n, a.d * b.d); }
function div(a, b) {
    if (b.n === 0n) throw new Error('除零');
    return make(a.n * b.d, a.d * b.n);
}
function cmp(a, b) {
    const l = a.n * b.d, r = b.n * a.d;
    return l < r ? -1 : l > r ? 1 : 0;
}
function isZero(a) { return a.n === 0n; }
function isInteger(a) { return a.d === 1n; }
function toNumber(a) { return Number(a.n) / Number(a.d); }

/** "16.6667%"（digits = 小数位上限；末尾 0 去掉） */
function percentText(a, digits) {
    const dd = digits === undefined ? 4 : digits;
    if (isZero(a)) return '0%';
    const pct = mul(a, from(100));
    const neg = pct.n < 0n;
    const an = neg ? -pct.n : pct.n;
    const scale = 10n ** BigInt(dd);
    // 四舍五入：round(x*scale) = (2*x*scale + d) / (2*d)
    const q = (an * scale * 2n + pct.d) / (pct.d * 2n);
    if (q === 0n) return (neg ? '-' : '') + '<' + '0.' + '0'.repeat(Math.max(0, dd - 1)) + '1%';
    let s = String(q);
    if (dd > 0) {
        s = s.padStart(dd + 1, '0');
        const ip = s.slice(0, s.length - dd);
        const fp = s.slice(s.length - dd).replace(/0+$/, '');
        s = fp ? ip + '.' + fp : ip;
    }
    return (neg ? '-' : '') + s + '%';
}

/** "1/3" / "2"（分母为 1 时就是整数） */
function formatFraction(a) {
    return a.d === 1n ? String(a.n) : a.n + '/' + a.d;
}

/** 显示用：接近整数就显示整数，否则保留 3 位小数；极小非零值给 <0.001 */
function formatCount(a) {
    if (isZero(a)) return '0';
    if (a.n < 0n) return '-' + formatCount(make(-a.n, a.d));
    const n = toNumber(a);
    if (Math.abs(n - Math.round(n)) < 1e-9 && Math.abs(n) < 1e15) return String(Math.round(n));
    if (n < 0.001) return '<0.001';
    return String(Number(n.toFixed(3)));
}

// ---------- 解析辅助 ----------

function weightOf(entry) {
    if (!isObj(entry) || entry.weight === undefined || entry.weight === null || entry.weight === '') return ONE;
    try { return from(entry.weight); } catch { return ONE; }
}

function rollMean(spec) {
    if (spec === undefined || spec === null || spec === '') return ONE;
    if (typeof spec === 'number' || typeof spec === 'string') return from(spec);
    if (!isObj(spec)) return ONE;
    const type = spec.type;
    if (type === 'minecraft:binomial') {
        return mul(from(nz(spec.n, 1)), from(nz(spec.p, 0)));
    }
    if (type === 'minecraft:constant') {
        if (spec.value !== undefined) return from(spec.value);
    }
    const min = from(nz(spec.min, spec.max !== undefined ? spec.max : 0));
    const max = from(nz(spec.max, spec.min !== undefined ? spec.min : min));
    if (cmp(min, max) === 0) return min;
    return div(add(min, max), from(2));
}

function normalizeRef(v) {
    if (typeof v !== 'string' || !v.trim()) return '';
    const s = v.trim();
    return s.includes(':') ? s : 'minecraft:' + s;
}

/** 单条目的期望数量：初始 1 个；set_count 的 add 默认 false（NeoForge 文档与 MC-206118）→ 直接设成 count */
function countMean(entry) {
    let mean = ONE;
    const fns = Array.isArray(entry && entry.functions) ? entry.functions : [];
    for (const fn of fns) {
        if (!isObj(fn)) continue;
        if (fn.function === 'minecraft:set_count') {
            const c = fn.count === undefined || fn.count === null ? ONE : rollMean(fn.count);
            mean = fn.add === true ? add(mean, c) : c;
        } else if (fn.function === 'minecraft:limit_count') {
            // 近似：上限按 limit 的均值封顶（真实游戏是逐次比较）
            const cap = rollMean(fn.limit);
            if (cmp(mean, cap) > 0) mean = cap;
        }
    }
    return mean;
}

function issue(ctx, code, path, message) {
    ctx.issues.push({ code, path, message });
}

/**
 * 节点上的概率条件：1.21.1 用 conditions（random_chance），旧格式 CPE 也兼容 random_chance 字段。
 * 返回 {chance, unmodeled}：unmodeled = 不认识的 condition 数（按“通过”计，但会提示）。
 */
function conditionChance(node) {
    let chance = ONE;
    let unmodeled = 0;
    if (isObj(node) && node.random_chance !== undefined && node.random_chance !== null && node.random_chance !== '') {
        try { chance = mul(chance, from(node.random_chance)); } catch { unmodeled += 1; }
    }
    const conds = Array.isArray(node && node.conditions) ? node.conditions : [];
    for (const c of conds) {
        if (!isObj(c)) { unmodeled += 1; continue; }
        if (c.condition === 'minecraft:random_chance' && c.chance !== undefined) {
            try { chance = mul(chance, from(c.chance)); } catch { unmodeled += 1; }
        } else {
            unmodeled += 1;
        }
    }
    return { chance, unmodeled };
}

// ---------- 分析 ----------

/**
 * @param {Object} table 掉落表 JSON
 * @param {{resolve?:(ref:string)=>Object|null, maxDepth?:number}} [opts]
 */
function analyze(table, opts) {
    const o = opts || {};
    if (!isObj(table)) throw new Error('掉落表不是对象');
    if (!Array.isArray(table.pools)) throw new Error('pools 缺失或不是数组');
    const ctx = {
        resolve: typeof o.resolve === 'function' ? o.resolve : null,
        maxDepth: Number.isFinite(o.maxDepth) ? o.maxDepth : 8,
        luck: o.luck === undefined || o.luck === null ? ZERO : from(o.luck),
        issues: [],
        refs: [],
        memo: new Map(),
        visiting: new Set(),
        stack: [],
        unmodeled: 0,
    };
    const res = analyzeTable(table, ctx, 0, '$');
    const total = res.expectedItems;
    const items = [];
    for (const [id, exp] of res.items) {
        items.push({
            id,
            expected: exp,
            share: isZero(total) ? ZERO : div(exp, total),
            sources: res.sources.get(id) || [],
        });
    }
    items.sort((a, b) => cmp(b.expected, a.expected) || a.id.localeCompare(b.id));
    return {
        pools: res.pools,
        items,
        totals: { expectedItems: total },
        issues: dedupeIssues(ctx.issues),
        refs: dedupeRefs(ctx.refs),
        unmodeledConditions: ctx.unmodeled,
    };
}

function analyzeTable(table, ctx, depth, path) {
    if (!isObj(table) || !Array.isArray(table.pools)) {
        issue(ctx, 'bad-table', path, '子表不是合法的掉落表');
        return { pools: [], items: new Map(), sources: new Map(), expectedItems: ZERO };
    }
    ctx.stack.push(table);
    const pools = [];
    const items = new Map();
    const sources = new Map();
    let expectedItems = ZERO;

    table.pools.forEach((pool, pi) => {
        if (!isObj(pool)) {
            issue(ctx, 'bad-pool', `pools[${pi}]`, '池不是对象');
            return;
        }
        const topEntries = Array.isArray(pool.entries) ? pool.entries : [];
        if (!topEntries.length) issue(ctx, 'empty-pool', `pools[${pi}]`, '池里没有条目');

        // group 按原版语义展开：children 与同池其它条目一起参与权重抽取
        const leaves = [];
        topEntries.forEach((e, ei) => {
            const p = `pools[${pi}].entries[${ei}]`;
            if (!isObj(e)) { issue(ctx, 'bad-entry', p, '条目不是对象'); return; }
            if (e.type === 'minecraft:group' && Array.isArray(e.children)) {
                if (!e.children.length) issue(ctx, 'empty-group', p, 'group 没有 children');
                e.children.forEach((ch, ci) => leaves.push({ entry: ch, topIndex: ei, path: `${p}.children[${ci}]` }));
            } else {
                leaves.push({ entry: e, topIndex: ei, path: p });
            }
        });

        let totalWeight = ZERO;
        for (const lf of leaves) totalWeight = add(totalWeight, weightOf(lf.entry));

        const poolCond = conditionChance(pool);
        if (poolCond.unmodeled > 0) {
            ctx.unmodeled += poolCond.unmodeled;
            issue(ctx, 'conditions-unmodeled', `pools[${pi}].conditions`, '含未建模条件（按“通过”计）：' + poolCond.unmodeled + ' 条');
        }
        const poolChance = poolCond.chance;
        if (cmp(poolChance, ZERO) < 0 || cmp(poolChance, ONE) > 0) {
            issue(ctx, 'chance-range', `pools[${pi}].conditions`, 'random_chance 应在 0..1');
        }
        const rolls = rollMean(pool.rolls);
        const bonus = pool.bonus_rolls === undefined || pool.bonus_rolls === null ? ZERO : rollMean(pool.bonus_rolls);
        // bonus_rolls 在原版里按运气缩放：rolls + floor(bonus × luck)。默认 luck = 0。
        const expectedRolls = add(rolls, mul(bonus, ctx.luck));

        const agg = topEntries.map(() => ({ weight: ZERO, share: ZERO, select: ZERO, perRoll: ZERO, countMean: null, leaves: 0 }));

        for (const lf of leaves) {
            const e = lf.entry;
            if (!isObj(e)) continue;
            const w = weightOf(e);
            const wf = !isInteger(w);
            if (wf) {
                issue(ctx, 'weight-not-integer', lf.path + '.weight', '权重不是整数（原版 codec 要求 int）；可用「权重整数化」按比例放大');
            }
            if (cmp(w, ZERO) <= 0) issue(ctx, 'weight-non-positive', lf.path + '.weight', '权重应大于 0');

            const share = isZero(totalWeight) ? ZERO : div(w, totalWeight);
            const entryCond = conditionChance(e);
            if (entryCond.unmodeled > 0) {
                ctx.unmodeled += entryCond.unmodeled;
                issue(ctx, 'conditions-unmodeled', lf.path + '.conditions', '含未建模条件（按“通过”计）：' + entryCond.unmodeled + ' 条');
            }
            const entryChance = mul(share, entryCond.chance);
            const selectChance = mul(poolChance, entryChance);
            const ev = evaluateEntry(e, ctx, lf.path, depth);
            if (e.type === 'minecraft:loot_table' && Array.isArray(e.functions) && e.functions.length) {
                issue(ctx, 'functions-on-reference', lf.path, '引用条目上的函数未计入期望（只会作用到子池产出的每个物品）');
            }
            const perRoll = mul(selectChance, ev.expectedPerUnit);

            const a = agg[lf.topIndex];
            a.weight = add(a.weight, w);
            a.share = add(a.share, share);
            a.select = add(a.select, selectChance);
            a.perRoll = add(a.perRoll, perRoll);
            a.leaves += 1;
            if (a.countMean === null && ev.countMean !== null) a.countMean = ev.countMean;

            if (ev.itemId) {
                addItem(items, sources, ev.itemId, mul(perRoll, expectedRolls), lf.path);
            }
            if (ev.items) {
                for (const [id, v] of ev.items) {
                    addItem(items, sources, id, mul(mul(v, selectChance), expectedRolls), lf.path);
                }
            }
            expectedItems = add(expectedItems, mul(perRoll, expectedRolls));
        }

        const entryRows = topEntries.map((e, ei) => {
            const a = agg[ei];
            const type = e && typeof e.type === 'string' ? e.type : '(unknown)';
            let label;
            if (type === 'minecraft:item') label = e.name || '(未命名物品)';
            else if (type === 'minecraft:loot_table') label = '→ ' + (normalizeRef(e.value) || '?');
            else if (type === 'minecraft:group') label = 'group(' + ((e.children && e.children.length) || 0) + ')';
            else label = type;
            return {
                poolIndex: pi,
                entryIndex: ei,
                type,
                name: e && e.name,
                reference: type === 'minecraft:loot_table' ? normalizeRef(e.value) : null,
                label,
                weight: a.weight,
                weightShare: a.share,
                selectChance: a.select,
                expectedCountPerRoll: a.perRoll,
                expectedCountPerTable: mul(a.perRoll, expectedRolls),
                countMean: a.countMean,
                leafCount: a.leaves,
            };
        });

        const poolPerRoll = entryRows.reduce((s, r) => add(s, r.expectedCountPerRoll), ZERO);
        pools.push({
            index: pi,
            totalWeight,
            chance: poolChance,
            rollMean: rolls,
            bonusMean: bonus,
            expectedRolls,
            entryCount: topEntries.length,
            expectedItemsPerRoll: poolPerRoll,
            expectedItemsPerTable: mul(poolPerRoll, expectedRolls),
            entries: entryRows,
        });
    });

    ctx.stack.pop();
    return { pools, items, sources, expectedItems };
}

function evaluateEntry(e, ctx, path, depth) {
    const type = e && typeof e.type === 'string' ? e.type : '';
    switch (type) {
        case 'minecraft:item': {
            const count = countMean(e);
            return { itemId: e.name || '(未命名物品)', expectedPerUnit: count, countMean: count };
        }
        case 'minecraft:empty':
            return { expectedPerUnit: ZERO, countMean: ZERO };
        case 'minecraft:loot_table': {
            const ref = normalizeRef(e.value);
            if (!ref) {
                issue(ctx, 'empty-reference', path, 'loot_table 条目没有 value');
                return { expectedPerUnit: ZERO, countMean: null };
            }
            const child = resolveRef(ref, ctx, path, depth);
            if (!child) return { expectedPerUnit: ZERO, countMean: null };
            return { expectedPerUnit: child.expectedItems, items: child.items, countMean: null };
        }
        case 'minecraft:group': {
            // 只有嵌套 group（group 里再套 group）才会走到这里；按子条目权重归一化近似
            const children = Array.isArray(e.children) ? e.children : [];
            let tw = ZERO;
            for (const ch of children) tw = add(tw, weightOf(ch));
            let per = ZERO;
            const items = new Map();
            for (const ch of children) {
                const share = isZero(tw) ? ZERO : div(weightOf(ch), tw);
                const r = evaluateEntry(ch, ctx, path + '.children', depth);
                per = add(per, mul(share, r.expectedPerUnit));
                if (r.itemId) addTo(items, r.itemId, mul(share, r.expectedPerUnit));
                if (r.items) for (const [id, v] of r.items) addTo(items, id, mul(share, v));
            }
            return { expectedPerUnit: per, items, countMean: null };
        }
        case 'minecraft:sequence': {
            const children = Array.isArray(e.children) ? e.children : [];
            let per = ZERO;
            const items = new Map();
            for (const ch of children) {
                const r = evaluateEntry(ch, ctx, path + '.children', depth);
                per = add(per, r.expectedPerUnit);
                if (r.itemId) addTo(items, r.itemId, r.expectedPerUnit);
                if (r.items) for (const [id, v] of r.items) addTo(items, id, v);
            }
            return { expectedPerUnit: per, items, countMean: null };
        }
        case 'minecraft:alternatives': {
            issue(ctx, 'alternatives-approx', path, 'alternatives 按第一个子条目估算（条件在运行期才判定）');
            const first = Array.isArray(e.children) ? e.children[0] : null;
            if (!first) return { expectedPerUnit: ZERO, countMean: null };
            const r = evaluateEntry(first, ctx, path + '.children[0]', depth);
            return { expectedPerUnit: r.expectedPerUnit, itemId: r.itemId, items: r.items, countMean: null };
        }
        case 'minecraft:dynamic':
            issue(ctx, 'dynamic-entry', path, 'dynamic 条目的内容在运行期才确定，期望按 0 计');
            return { expectedPerUnit: ZERO, countMean: null };
        default:
            issue(ctx, 'unknown-entry-type', path, '未知条目类型 ' + (type || '(空)') + '，期望按 0 计');
            return { expectedPerUnit: ZERO, countMean: null };
    }
}

function resolveRef(ref, ctx, path, depth) {
    ctx.refs.push({ ref, path });
    if (ctx.memo.has(ref)) return ctx.memo.get(ref);
    if (ctx.visiting.has(ref)) {
        issue(ctx, 'reference-cycle', path, '子池引用成环：' + ref);
        return null;
    }
    if (depth >= ctx.maxDepth) {
        issue(ctx, 'reference-depth', path, '子池嵌套超过 ' + ctx.maxDepth + ' 层，未继续展开：' + ref);
        return null;
    }
    if (!ctx.resolve) {
        issue(ctx, 'unresolved-reference', path, '没有提供子池解析器，' + ref + ' 按 0 计');
        return null;
    }
    let child;
    try { child = ctx.resolve(ref); } catch (e) { child = null; }
    if (!child) {
        issue(ctx, 'missing-reference', path, '子池找不到：' + ref);
        return null;
    }
    if (ctx.stack.includes(child)) {
        issue(ctx, 'reference-cycle', path, '子池引用成环：' + ref);
        return null;
    }
    ctx.visiting.add(ref);
    let res;
    try {
        res = analyzeTable(child, ctx, depth + 1, path + ' → ' + ref);
    } finally {
        ctx.visiting.delete(ref);
    }
    ctx.memo.set(ref, res);
    return res;
}

function addTo(map, key, v) {
    map.set(key, add(map.get(key) || ZERO, v));
}

function addItem(items, sources, id, v, path) {
    addTo(items, id, v);
    let list = sources.get(id);
    if (!list) { list = []; sources.set(id, list); }
    if (list.length < 8) list.push({ path, expected: v });
}

function dedupeIssues(list) {
    const seen = new Set();
    const out = [];
    for (const it of list) {
        const k = it.code + '|' + it.path;
        if (seen.has(k)) continue;
        seen.add(k);
        out.push(it);
    }
    return out;
}

function dedupeRefs(list) {
    const seen = new Set();
    const out = [];
    for (const it of list) {
        const k = it.ref + '|' + it.path;
        if (seen.has(k)) continue;
        seen.add(k);
        out.push(it);
    }
    return out;
}

/** 收集当前表里直接引用的子池 id（去重、保持出现顺序） */
function collectRefs(table) {
    const out = [];
    const seen = new Set();
    const walk = (entries) => {
        for (const e of entries || []) {
            if (!isObj(e)) continue;
            if (e.type === 'minecraft:loot_table' && e.value) {
                const r = normalizeRef(e.value);
                if (r && !seen.has(r)) { seen.add(r); out.push(r); }
            }
            if (Array.isArray(e.children)) walk(e.children);
        }
    };
    for (const p of (table && table.pools) || []) {
        if (isObj(p)) walk(p.entries);
    }
    return out;
}

// ---------- 权重整数化 ----------

function lcm(a, b) { return a / gcd(a, b) * b; }

function collectWeightedEntry(e, out) {
    if (!isObj(e)) return;
    out.push(e);
    if (Array.isArray(e.children)) for (const ch of e.children) collectWeightedEntry(ch, out);
}

/**
 * 把一个池里的权重按比例放大成整数（LCM 分母），再按 GCD 约分。
 * 概率完全不变；只改 JSON 里的 weight 数值。原地修改 pool。
 * @returns {{changed:boolean, factor:bigint, count:number, tooBig?:boolean}}
 */
function integerizePool(pool, maxFactor) {
    const cap = maxFactor === undefined ? 1000000n : BigInt(maxFactor);
    const list = [];
    for (const e of (pool && pool.entries) || []) collectWeightedEntry(e, list);
    if (!list.length) return { changed: false, factor: 1n, count: 0 };
    const fr = list.map(weightOf);
    let factor = 1n;
    for (const f of fr) {
        factor = lcm(factor, f.d);
        if (factor > cap) return { changed: false, factor, count: list.length, tooBig: true };
    }
    if (factor === 1n) return { changed: false, factor, count: list.length };
    for (let i = 0; i < list.length; i++) {
        list[i].weight = Number(fr[i].n * (factor / fr[i].d));
    }
    let g = 0n;
    for (const e of list) {
        const w = BigInt(e.weight);
        g = g === 0n ? w : gcd(g, w);
    }
    if (g > 1n) {
        for (const e of list) e.weight = Number(BigInt(e.weight) / g);
    }
    return { changed: true, factor, count: list.length };
}

/** 池内是否存在非整数权重（含 group children） */
function hasNonIntegerWeight(pool) {
    const list = [];
    for (const e of (pool && pool.entries) || []) collectWeightedEntry(e, list);
    return list.some((e) => !isInteger(weightOf(e)));
}

// ---------- 批量添加物品的文本解析 ----------

/**
 * 每行一个物品，支持这些写法：
 *   minecraft:iron_ingot
 *   minecraft:iron_ingot 10                 （权重 10）
 *   minecraft:iron_ingot 10 12-16           （权重 10，数量均匀 12..16）
 *   minecraft:iron_ingot x16                （数量精确 16）
 *   minecraft:iron_ingot*16
 *   minecraft:iron_ingot | 10 | 12-16       （竖线分隔）
 *   minecraft:iron_ingot w=10 c=12-16
 * 以 # 开头的行是注释。
 * @returns {Array<{id:string, weight:number, count:{min:number,max:number}|null, error?:string, raw:string}>}
 */
function parseItemLines(text) {
    const out = [];
    for (const raw of String(text || '').split(/\r?\n/)) {
        const line = raw.trim();
        if (!line || line.startsWith('#')) continue;
        const rec = { id: '', weight: 1, count: null, raw: line };
        let parts;
        if (line.includes('|')) {
            parts = line.split('|').map((s) => s.trim()).filter(Boolean);
        } else {
            parts = line.split(/[\s,]+/).filter(Boolean);
        }
        let id = parts.shift() || '';
        const attached = /^(.+?)[*x](\d+)$/i.exec(id);
        if (attached) {
            id = attached[1];
            rec.count = { min: Number(attached[2]), max: Number(attached[2]) };
        }
        rec.id = id;
        if (!/^[a-z0-9_.-]+:[a-z0-9_./-]+$/i.test(id)) {
            rec.error = '物品 id 不合法: ' + id;
            out.push(rec);
            continue;
        }
        for (const p of parts) {
            let m;
            if ((m = /^w=(\d+)$/i.exec(p))) rec.weight = Number(m[1]);
            else if ((m = /^c=(\d+)(?:-(\d+))?$/i.exec(p))) rec.count = { min: Number(m[1]), max: Number(m[2] || m[1]) };
            else if ((m = /^(\d+)-(\d+)$/.exec(p))) rec.count = { min: Number(m[1]), max: Number(m[2]) };
            else if ((m = /^[x*](\d+)$/i.exec(p))) rec.count = { min: Number(m[1]), max: Number(m[1]) };
            else if ((m = /^\d+$/.exec(p))) rec.weight = Number(p);
        }
        if (!Number.isFinite(rec.weight) || rec.weight < 0) rec.weight = 1;
        if (rec.count && (rec.count.min < 0 || rec.count.max < rec.count.min)) {
            rec.error = '数量区间不合法: ' + line;
        }
        out.push(rec);
    }
    return out;
}

// ---------- UMD ----------

const API = {
    ZERO,
    ONE,
    Frac: { make, from, add, sub, mul, div, cmp, isZero, isInteger, toNumber },
    percentText,
    formatFraction,
    formatCount,
    analyze,
    collectRefs,
    integerizePool,
    hasNonIntegerWeight,
    parseItemLines,
    weightOf,
    rollMean,
    countMean,
    normalizeRef,
};

if (typeof module !== 'undefined' && module.exports) {
    module.exports = API;
} else if (typeof window !== 'undefined') {
    window.LootStats = API;
}

})();
