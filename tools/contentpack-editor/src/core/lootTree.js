// lootTree.js - 掉落表的「操作树」模型（树的唯一形状 = 原版 JSON 的嵌套形状）
//
// 为什么不再用三张平表：原版 loot table 本质是一棵候选集表达式树，不是关系表。
//   table
//   └─ pool（DRAW：rolls 次，每次按 weight 选 1 个候选）
//      └─ entry
//         ├─ item / loot_table / empty / dynamic / tag   ← 叶子候选
//         └─ group / alternatives / sequence             ← 候选集布尔算子
//              └─ children entry …（可递归）
//
// 三种 composite 的语义（与原版 ComposableEntryContainer.expand 一致）：
//   group        = ALL      ：所有 children 展开，某个 child 失败不影响其它 child
//   alternatives = OR/FIRST ：按顺序取第一个「贡献」的 child，后面的忽略
//   sequence     = AND/UNTIL：按顺序展开，遇到第一个不贡献的 child 就停
// 三者都没有 weight；它们在 pool 的加权抽取之前把候选集算出来。
//
// 本模块不复制 JSON：节点直接引用原始对象（node.raw），编辑就是改原对象；
// 所有结构操作都直接改 raw.pools / raw.entries / raw.children，序列化 = 返回根对象。
// 这样未知字段、字段顺序、round-trip 全都天然保留。
//
// 条件分支（alternatives / sequence）无法静态算概率：
//   conditionalNodes(table)      列出所有条件算子节点
//   resolveForStats(table, map)  按「场景选择」把条件算子展开成确定的候选集
//   map: { [nodePath]: { kind:'first', winner:number|'none' }
//                    | { kind:'until', passCount:number } }
// 未决的节点会进 unresolved；调用方据此停止输出精确概率，或让用户手动选。
//
// 浏览器挂 window.LootTree；node 侧 module.exports。

'use strict';

(function () {
    function isObj(v) { return v !== null && typeof v === 'object' && !Array.isArray(v); }
    function arr(v) { return Array.isArray(v) ? v : []; }

    const KIND_BY_TYPE = {
        'minecraft:item': 'item',
        'minecraft:loot_table': 'ref',
        'minecraft:empty': 'empty',
        'minecraft:dynamic': 'dynamic',
        'minecraft:tag': 'tag',
        'minecraft:slots': 'slots',
        'minecraft:group': 'all',
        'minecraft:alternatives': 'first',
        'minecraft:sequence': 'untilFail',
    };
    const TYPE_BY_KIND = {
        item: 'minecraft:item',
        ref: 'minecraft:loot_table',
        empty: 'minecraft:empty',
        dynamic: 'minecraft:dynamic',
        tag: 'minecraft:tag',
        slots: 'minecraft:slots',
        all: 'minecraft:group',
        first: 'minecraft:alternatives',
        untilFail: 'minecraft:sequence',
    };
    const COMPOSITE = new Set(['all', 'first', 'untilFail']);
    const WEIGHTED = new Set(['item', 'ref', 'empty', 'dynamic', 'tag', 'slots', 'unknown']);

    function kindOfEntry(e) {
        if (!isObj(e)) return 'unknown';
        const t = typeof e.type === 'string' ? e.type : '';
        return KIND_BY_TYPE[t] || 'unknown';
    }

    function isCompositeKind(kind) { return COMPOSITE.has(kind); }
    function isWeightedKind(kind) { return WEIGHTED.has(kind); }

    function defaultEntry(kind) {
        switch (kind) {
            case 'all': return { type: 'minecraft:group', children: [] };
            case 'first': return { type: 'minecraft:alternatives', children: [] };
            case 'untilFail': return { type: 'minecraft:sequence', children: [] };
            case 'ref': return { type: 'minecraft:loot_table', value: 'namespace:path', weight: 1 };
            case 'empty': return { type: 'minecraft:empty', weight: 1 };
            case 'dynamic': return { type: 'minecraft:dynamic', name: 'contents', weight: 1 };
            case 'tag': return { type: 'minecraft:tag', name: 'minecraft:arrows', expand: false, weight: 1 };
            case 'slots': return { type: 'minecraft:slots', weight: 1, slot_source: { type: 'minecraft:slot_range', source: 'this', slots: 'container.*' } };
            default: return { type: 'minecraft:item', name: 'minecraft:stone', weight: 1 };
        }
    }

    function defaultPool() { return { rolls: 1, entries: [] }; }

    // ---------- 建树 ----------

    /**
     * 解析掉落表 → 节点树。节点引用原始 JSON 对象，不做拷贝。
     * @returns {{root:Object, byPath:Map, nodes:Array}}
     */
    function parse(table) {
        if (!isObj(table)) throw new Error('掉落表不是对象');
        const byPath = new Map();
        const nodes = [];

        function add(kind, raw, path, parent, extra) {
            const node = Object.assign({
                kind, raw, path, parent,
                depth: parent ? parent.depth + 1 : 0,
                children: [],
            }, extra || {});
            if (parent) parent.children.push(node);
            byPath.set(path, node);
            nodes.push(node);
            return node;
        }

        function addEntry(e, path, parent, poolIndex, entryIndex) {
            const kind = kindOfEntry(e);
            const node = add(kind, e, path, parent, { poolIndex, entryIndex });
            // unknown 类型若自带 children，也按只读子树展开（保留形状，不猜语义）
            if (isCompositeKind(kind) || (kind === 'unknown' && Array.isArray(e.children))) {
                arr(e.children).forEach((ch, k) => addEntry(ch, `${path}.children[${k}]`, node, poolIndex, entryIndex));
            }
            return node;
        }

        const root = add('table', table, '$', null, {});
        arr(table.pools).forEach((pool, pi) => {
            const pn = add('draw', pool, `$.pools[${pi}]`, root, { poolIndex: pi });
            arr(pool.entries).forEach((e, ei) => addEntry(e, `$.pools[${pi}].entries[${ei}]`, pn, pi, ei));
        });
        return { root, byPath, nodes };
    }

    function serialize(tree) { return tree.root.raw; }

    function findByPath(tree, path) { return tree.byPath.get(path) || null; }

    // ---------- 形状 ----------

    function isDefaultRolls(r) { return r === undefined || r === null || r === 1; }

    /** 单条目槽位：结构上只有一个条目（conditions/functions 可以存在，只是给槽位加条件/修饰） */
    function isSlotPool(pool) {
        return isObj(pool) && arr(pool.entries).length === 1;
    }

    function isConditionalPool(pool) {
        return isObj(pool) && arr(pool.conditions).length > 0;
    }

    function hasPoolExtras(pool) {
        return isObj(pool) && (arr(pool.conditions).length > 0 || arr(pool.functions).length > 0);
    }

    /**
     * empty | slots | choice | mixed
     *   slots  = 全部池都是「一个条目」的槽位（chest / blueprint 的形态；可以有 conditions）
     *   choice = 全部池都是多条目（theme 的形态）
     *   mixed  = 槽位池与多条目池并存
     */
    function shape(table) {
        const pools = arr(table && table.pools);
        if (!pools.length) return 'empty';
        const singleton = pools.filter((p) => arr(p.entries).length === 1).length;
        const multi = pools.filter((p) => arr(p.entries).length > 1).length;
        if (multi === 0) return 'slots';
        if (singleton === 0) return 'choice';
        return 'mixed';
    }

    function isRepeatSlot(pool) {
        return isSlotPool(pool) && !isDefaultRolls(pool.rolls);
    }

    // ---------- 结构编辑（原地改 raw） ----------

    function arrayFor(parent, create) {
        if (!parent) return null;
        if (parent.kind === 'table') {
            if (create && !Array.isArray(parent.raw.pools)) parent.raw.pools = [];
            return Array.isArray(parent.raw.pools) ? parent.raw.pools : null;
        }
        if (parent.kind === 'draw') {
            if (create && !Array.isArray(parent.raw.entries)) parent.raw.entries = [];
            return Array.isArray(parent.raw.entries) ? parent.raw.entries : null;
        }
        if (isCompositeKind(parent.kind) || (parent.kind === 'unknown' && Array.isArray(parent.raw.children))) {
            if (create && !Array.isArray(parent.raw.children)) parent.raw.children = [];
            return Array.isArray(parent.raw.children) ? parent.raw.children : null;
        }
        return null;
    }

    function canAddChild(node) {
        if (!node) return false;
        if (node.kind === 'table' || node.kind === 'draw') return true;
        if (isCompositeKind(node.kind)) return true;
        return node.kind === 'unknown' && Array.isArray(node.raw.children);
    }

    /** 往 table 加池，或往 draw/composite 加条目。返回新 raw 对象；失败 null。 */
    function addChild(parent, childRaw, index) {
        if (!canAddChild(parent)) return null;
        const list = arrayFor(parent, true);
        if (!list) return null;
        let raw = childRaw;
        if (parent.kind === 'table') raw = isObj(childRaw) ? childRaw : defaultPool();
        else raw = isObj(childRaw) ? childRaw : defaultEntry(parent.kind === 'draw' ? 'item' : 'item');
        const at = Number.isInteger(index) ? Math.max(0, Math.min(index, list.length)) : list.length;
        list.splice(at, 0, raw);
        return raw;
    }

    function addPool(tableRaw, index) {
        if (!Array.isArray(tableRaw.pools)) tableRaw.pools = [];
        const raw = defaultPool();
        const at = Number.isInteger(index) ? Math.max(0, Math.min(index, tableRaw.pools.length)) : tableRaw.pools.length;
        tableRaw.pools.splice(at, 0, raw);
        return raw;
    }

    function addEntry(parentNode, kind, index) {
        if (!canAddChild(parentNode) || parentNode.kind === 'table') return null;
        return addChild(parentNode, defaultEntry(kind || 'item'), index);
    }

    /** 从父节点数组里删除该节点。返回是否删除。 */
    function removeNode(node) {
        if (!node || !node.parent) return false;
        const parent = node.parent;
        const list = arrayFor(parent, false);
        if (!list) return false;
        const at = list.indexOf(node.raw);
        if (at < 0) return false;
        list.splice(at, 1);
        return true;
    }

    function cloneRaw(raw) { return JSON.parse(JSON.stringify(raw)); }

    /** 复制节点（深拷贝）并插到原节点之后。返回新 raw。 */
    function duplicateNode(node) {
        if (!node || !node.parent) return null;
        const list = arrayFor(node.parent, false);
        if (!list) return null;
        const at = list.indexOf(node.raw);
        if (at < 0) return null;
        const copy = cloneRaw(node.raw);
        list.splice(at + 1, 0, copy);
        return copy;
    }

    /** 在父数组里上移/下移。delta = -1 / +1。 */
    function moveNode(node, delta) {
        if (!node || !node.parent) return false;
        const list = arrayFor(node.parent, false);
        if (!list) return false;
        const at = list.indexOf(node.raw);
        const to = at + delta;
        if (at < 0 || to < 0 || to >= list.length) return false;
        const [raw] = list.splice(at, 1);
        list.splice(to, 0, raw);
        return true;
    }

    // ---------- 条件算子 / 场景 ----------

    /** 当前表里所有 alternatives / sequence 节点（不展开 ref） */
    function conditionalNodes(table) {
        const out = [];
        const walk = (entries, base) => {
            arr(entries).forEach((e, i) => {
                const path = `${base}[${i}]`;
                const kind = kindOfEntry(e);
                if (kind === 'first' || kind === 'untilFail') {
                    out.push({ path, kind, count: arr(e.children).length, raw: e });
                }
                if (isCompositeKind(kind) || (kind === 'unknown' && Array.isArray(e.children))) {
                    walk(e.children, `${path}.children`);
                }
            });
        };
        arr(table && table.pools).forEach((p, pi) => walk(p.entries, `$.pools[${pi}].entries`));
        return out;
    }

    function expandOne(e, path, scenario, unresolved) {
        const kind = kindOfEntry(e);
        // 场景已经判定“这个分支会通过”：把该分支自身的 conditions 去掉，
        // 否则 lootStats 会把它再乘一次 random_chance（双重计算）。
        const passBranch = (child) => {
            const c = Object.assign({}, child);
            delete c.conditions;
            delete c.random_chance;
            return c;
        };
        if (kind === 'all') {
            const out = [];
            arr(e.children).forEach((ch, k) => out.push(...expandOne(ch, `${path}.children[${k}]`, scenario, unresolved)));
            return out;
        }
        if (kind === 'first') {
            const d = scenario ? scenario[path] : null;
            if (!d || d.kind !== 'first' || d.winner === undefined) {
                unresolved.push({ path, kind, count: arr(e.children).length });
                return [];
            }
            if (d.winner === 'none') return [];
            const kids = arr(e.children);
            const w = Number(d.winner);
            if (!Number.isInteger(w) || w < 0 || w >= kids.length) {
                unresolved.push({ path, kind, count: kids.length });
                return [];
            }
            return expandOne(passBranch(kids[w]), `${path}.children[${w}]`, scenario, unresolved);
        }
        if (kind === 'untilFail') {
            const d = scenario ? scenario[path] : null;
            if (!d || d.kind !== 'untilFail' || d.passCount === undefined) {
                unresolved.push({ path, kind, count: arr(e.children).length });
                return [];
            }
            const kids = arr(e.children);
            const n = Math.max(0, Math.min(Number(d.passCount) || 0, kids.length));
            const out = [];
            for (let k = 0; k < n; k++) out.push(...expandOne(passBranch(kids[k]), `${path}.children[${k}]`, scenario, unresolved));
            return out;
        }
        return [e];
    }

    /**
     * 按场景把条件算子展开成确定的候选集，返回一份新表（浅拷贝池/entries 数组，叶子引用原对象）。
     * scenario: { [path]: decision }；未决节点进 unresolved。
     * @returns {{ok:boolean, table:Object, unresolved:Array}}
     */
    function resolveForStats(table, scenario) {
        const unresolved = [];
        const pools = arr(table && table.pools).map((pool, pi) => {
            const entries = [];
            arr(pool.entries).forEach((e, ei) => {
                entries.push(...expandOne(e, `$.pools[${pi}].entries[${ei}]`, scenario || {}, unresolved));
            });
            return Object.assign({}, pool, { entries });
        });
        return {
            ok: unresolved.length === 0,
            table: Object.assign({}, table, { pools }),
            unresolved,
        };
    }

    /** 子表（ref）里是否有条件算子；用于提示“先进入子表设置场景”。深度受限。 */
    function conditionalInRefs(table, resolve, maxDepth) {
        const limit = Number.isFinite(maxDepth) ? maxDepth : 6;
        const seen = new Set();
        const refs = [];
        const collect = (entries) => {
            arr(entries).forEach((e) => {
                if (isObj(e) && e.type === 'minecraft:loot_table' && e.value) refs.push(e.value);
                if (isObj(e) && Array.isArray(e.children)) collect(e.children);
            });
        };
        arr(table && table.pools).forEach((p) => collect(p.entries));
        const walk = (t, depth) => {
            const own = conditionalNodes(t);
            if (own.length) return own[0];
            if (depth >= limit) return null;
            const childRefs = [];
            const collectChild = (entries) => {
                arr(entries).forEach((e) => {
                    if (isObj(e) && e.type === 'minecraft:loot_table' && e.value) childRefs.push(e.value);
                    if (isObj(e) && Array.isArray(e.children)) collectChild(e.children);
                });
            };
            arr(t && t.pools).forEach((p) => collectChild(p.entries));
            for (const ref of childRefs) {
                if (seen.has(ref)) continue;
                seen.add(ref);
                let child = null;
                try { child = resolve ? resolve(ref) : null; } catch { child = null; }
                if (!child) continue;
                const hit = walk(child, depth + 1);
                if (hit) return hit;
            }
            return null;
        };
        for (const ref of refs) {
            if (seen.has(ref)) continue;
            seen.add(ref);
            let child = null;
            try { child = resolve ? resolve(ref) : null; } catch { child = null; }
            if (!child) continue;
            const hit = walk(child, 1);
            if (hit) return { ref, node: hit };
        }
        return null;
    }

    /** 当前节点是否有条件（pool/entry 上的 conditions，不展开 composite） */
    function hasConditions(node) {
        return arr(node && node.raw && node.raw.conditions).length > 0;
    }

    // ---------- 引用 ----------

    function refsOf(table) {
        const out = [];
        const add = (v) => {
            const s = typeof v === 'string' ? v.trim() : '';
            const ref = s && !s.includes(':') ? 'minecraft:' + s : s;
            if (ref && !out.includes(ref)) out.push(ref);
        };
        const walk = (entries) => {
            arr(entries).forEach((e) => {
                if (!isObj(e)) return;
                if (e.type === 'minecraft:loot_table') add(e.value);
                if (Array.isArray(e.children)) walk(e.children);
            });
        };
        arr(table && table.pools).forEach((p) => walk(p.entries));
        return out;
    }

    // ---------- 摘要辅助 ----------

    function entryLabel(e) {
        if (!isObj(e)) return '(坏条目)';
        const kind = kindOfEntry(e);
        if (kind === 'item') return e.name || '(未命名物品)';
        if (kind === 'ref') return '→ ' + (e.value || '(空引用)');
        if (kind === 'empty') return '(空条目)';
        if (kind === 'dynamic') return 'dynamic:' + (e.name || '?');
        if (kind === 'tag') return 'tag:' + (e.name || '?');
        if (kind === 'all') return 'group(' + arr(e.children).length + ')';
        if (kind === 'first') return 'alternatives(' + arr(e.children).length + ')';
        if (kind === 'untilFail') return 'sequence(' + arr(e.children).length + ')';
        return (e.type || 'unknown') + '';
    }

    function countText(value) {
        // 只用于展示 set_count；真正的期望由 lootStats 算
        const fns = arr(value && value.functions);
        for (const fn of fns) {
            if (!isObj(fn) || fn.function !== 'minecraft:set_count') continue;
            const c = fn.count;
            if (isObj(c)) return (c.min === undefined ? 0 : c.min) + '–' + (c.max === undefined ? '?' : c.max);
            if (c !== undefined && c !== null) return String(c);
        }
        return '1';
    }

    const API = {
        KIND_BY_TYPE,
        TYPE_BY_KIND,
        kindOfEntry,
        isCompositeKind,
        isWeightedKind,
        defaultEntry,
        defaultPool,
        parse,
        serialize,
        findByPath,
        shape,
        isSlotPool,
        isConditionalPool,
        hasPoolExtras,
        isRepeatSlot,
        isDefaultRolls,
        canAddChild,
        addChild,
        addPool,
        addEntry,
        removeNode,
        duplicateNode,
        moveNode,
        cloneRaw,
        conditionalNodes,
        resolveForStats,
        conditionalInRefs,
        hasConditions,
        refsOf,
        entryLabel,
        countText,
    };

    if (typeof module !== 'undefined' && module.exports) {
        module.exports = API;
    } else if (typeof window !== 'undefined') {
        window.LootTree = API;
    }
})();
