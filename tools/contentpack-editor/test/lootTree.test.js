// lootTree.test.js - 掉落表操作树：建树/形状/结构编辑/条件算子场景展开
const assert = require('assert');
const fs = require('fs');
const path = require('path');

const LT = require('../src/core/lootTable');
const TR = require('../src/core/lootTree');

let passed = 0, failed = 0;
function test(name, fn) {
    try { fn(); passed++; console.log(`  ✓ ${name}`); }
    catch (e) { failed++; console.log(`  ✗ ${name}\n    ${e.message}`); }
}

const item = (name, weight) => ({ type: 'minecraft:item', name, weight: weight === undefined ? 1 : weight });
const group = (children) => ({ type: 'minecraft:group', children });
const first = (children) => ({ type: 'minecraft:alternatives', children });
const seq = (children) => ({ type: 'minecraft:sequence', children });

console.log('=== 1. 建树 ===');

test('table → pool → entry 的 kind/path/depth', () => {
    const table = {
        type: 'minecraft:chest',
        pools: [
            { rolls: 1, entries: [item('a'), { type: 'minecraft:loot_table', value: 'pkg:b', weight: 1 }] },
            { rolls: 2, entries: [group([item('c'), first([item('d')])])] },
        ],
    };
    const tree = TR.parse(table);
    assert.strictEqual(tree.root.kind, 'table');
    assert.strictEqual(tree.nodes.length, 9);
    assert.strictEqual(tree.byPath.get('$.pools[0]').kind, 'draw');
    assert.strictEqual(tree.byPath.get('$.pools[0].entries[0]').kind, 'item');
    assert.strictEqual(tree.byPath.get('$.pools[0].entries[1]').kind, 'ref');
    assert.strictEqual(tree.byPath.get('$.pools[1].entries[0]').kind, 'all');
    assert.strictEqual(tree.byPath.get('$.pools[1].entries[0].children[0]').kind, 'item');
    assert.strictEqual(tree.byPath.get('$.pools[1].entries[0].children[1]').kind, 'first');
    assert.strictEqual(tree.byPath.get('$.pools[1].entries[0].children[1].children[0]').depth, 4);
});

test('serialize 返回原对象，round-trip 无损', () => {
    const table = { type: 'minecraft:chest', pools: [{ rolls: 1, entries: [Object.assign(item('a'), { custom: 'x' })] }], random_sequence: 'pkg:r' };
    const tree = TR.parse(table);
    assert.strictEqual(TR.serialize(tree), table);
    assert.deepStrictEqual(JSON.parse(JSON.stringify(TR.serialize(tree))), table);
});

console.log('=== 2. 形状 ===');

test('empty / slots / choice / mixed', () => {
    assert.strictEqual(TR.shape({ pools: [] }), 'empty');
    assert.strictEqual(TR.shape({ pools: [{ rolls: 1, entries: [item('a')] }] }), 'slots');
    assert.strictEqual(TR.shape({ pools: [{ rolls: 1, entries: [item('a'), item('b')] }] }), 'choice');
    assert.strictEqual(TR.shape({ pools: [
        { rolls: 1, entries: [item('a')] },
        { rolls: 1, entries: [item('b'), item('c')] },
    ] }), 'mixed');
});

test('池上可以有 conditions/functions：仍是槽位，只是带条件', () => {
    assert.strictEqual(TR.isSlotPool({ rolls: 1, entries: [item('a')], conditions: [{ condition: 'x' }] }), true);
    assert.strictEqual(TR.isConditionalPool({ entries: [item('a')], conditions: [{ condition: 'x' }] }), true);
    assert.strictEqual(TR.hasPoolExtras({ entries: [item('a')], functions: [{ function: 'x' }] }), true);
    assert.strictEqual(TR.shape({ pools: [{ rolls: 1, entries: [item('a')], conditions: [{ condition: 'x' }] }] }), 'slots');
    assert.strictEqual(TR.isRepeatSlot({ rolls: 2, entries: [item('a')] }), true);
});

console.log('=== 3. 结构编辑 ===');

test('addPool / addEntry / removeNode / duplicateNode / moveNode', () => {
    const raw = { type: 'minecraft:chest', pools: [] };
    const tree = TR.parse(raw);
    const p1 = TR.addPool(raw);
    assert.strictEqual(raw.pools.length, 1);
    assert.strictEqual(raw.pools[0], p1);
    const p2 = TR.addPool(raw);
    assert.strictEqual(raw.pools[1], p2);
    const node = TR.parse(raw).byPath.get('$.pools[1]');
    assert.ok(TR.addEntry(node, 'item'));
    assert.strictEqual(raw.pools[1].entries.length, 1);
    assert.strictEqual(raw.pools[1].entries[0].type, 'minecraft:item');

    const tree2 = TR.parse(raw);
    const poolNode = tree2.byPath.get('$.pools[1]');
    const entryNode = tree2.byPath.get('$.pools[1].entries[0]');
    assert.strictEqual(TR.duplicateNode(entryNode), raw.pools[1].entries[1]);
    assert.strictEqual(raw.pools[1].entries.length, 2);
    assert.ok(TR.moveNode(entryNode, 1));
    assert.strictEqual(raw.pools[1].entries[1], entryNode.raw);
    assert.ok(TR.removeNode(poolNode));
    assert.strictEqual(raw.pools.length, 1);
});

test('composite 的 children 可增删', () => {
    const raw = { pools: [{ rolls: 1, entries: [group([])] }] };
    const tree = TR.parse(raw);
    const g = tree.byPath.get('$.pools[0].entries[0]');
    assert.ok(TR.addEntry(g, 'item'));
    assert.ok(TR.addEntry(g, 'first'));
    assert.strictEqual(raw.pools[0].entries[0].children.length, 2);
    assert.strictEqual(raw.pools[0].entries[0].children[1].type, 'minecraft:alternatives');
});

console.log('=== 4. 条件算子 ===');

test('conditionalNodes 找到嵌套的 alternatives/sequence', () => {
    const raw = { pools: [{ entries: [group([first([item('a')]), seq([item('b'), item('c')])])] }] };
    const nodes = TR.conditionalNodes(raw);
    assert.deepStrictEqual(nodes.map((n) => n.kind), ['first', 'untilFail']);
    assert.deepStrictEqual(nodes.map((n) => n.path), [
        '$.pools[0].entries[0].children[0]',
        '$.pools[0].entries[0].children[1]',
    ]);
});

test('resolveForStats：group 全展开，first 按 winner，untilFail 按 passCount', () => {
    const raw = { pools: [{ rolls: 1, entries: [
        group([item('a'), item('b')]),
        first([item('c'), item('d')]),
        seq([item('e'), item('f'), item('g')]),
    ] }] };
    const scenario = {
        '$.pools[0].entries[1]': { kind: 'first', winner: 1 },
        '$.pools[0].entries[2]': { kind: 'untilFail', passCount: 2 },
    };
    const r = TR.resolveForStats(raw, scenario);
    assert.strictEqual(r.ok, true);
    assert.deepStrictEqual(r.table.pools[0].entries.map((e) => e.name), ['a', 'b', 'd', 'e', 'f']);
});

test('未决节点 → ok:false + unresolved', () => {
    const raw = { pools: [{ entries: [first([item('a'), item('b')])] }] };
    const r = TR.resolveForStats(raw, {});
    assert.strictEqual(r.ok, false);
    assert.strictEqual(r.unresolved.length, 1);
    assert.strictEqual(r.unresolved[0].kind, 'first');
    assert.strictEqual(r.table.pools[0].entries.length, 0);
});

test('场景选中的分支会去掉自身 conditions（避免再乘一次 random_chance）', () => {
    const a = Object.assign(item('a'), { conditions: [{ condition: 'minecraft:random_chance', chance: 0.5 }] });
    const b = Object.assign(item('b'), { conditions: [{ condition: 'minecraft:random_chance', chance: 0.5 }] });
    const raw = { pools: [{ entries: [first([a, b]), seq([a, b])] }] };
    const r = TR.resolveForStats(raw, {
        '$.pools[0].entries[0]': { kind: 'first', winner: 0 },
        '$.pools[0].entries[1]': { kind: 'untilFail', passCount: 1 },
    });
    assert.strictEqual(r.table.pools[0].entries.length, 2);
    for (const e of r.table.pools[0].entries) {
        assert.strictEqual(e.conditions, undefined);
        assert.strictEqual(e.random_chance, undefined);
    }
    // 原始对象不能被改
    assert.ok(Array.isArray(a.conditions));
});

test('first winner=none / untilFail passCount=0 → 没有候选', () => {
    const raw = { pools: [{ entries: [first([item('a')]), seq([item('b')])] }] };
    const r = TR.resolveForStats(raw, {
        '$.pools[0].entries[0]': { kind: 'first', winner: 'none' },
        '$.pools[0].entries[1]': { kind: 'untilFail', passCount: 0 },
    });
    assert.strictEqual(r.ok, true);
    assert.strictEqual(r.table.pools[0].entries.length, 0);
});

test('conditionalInRefs 能发现子表里的条件算子', () => {
    const child = { pools: [{ entries: [first([item('x')])] }] };
    const parent = { pools: [{ entries: [{ type: 'minecraft:loot_table', value: 'pkg:child', weight: 1 }] }] };
    const hit = TR.conditionalInRefs(parent, (ref) => (ref === 'pkg:child' ? child : null));
    assert.ok(hit);
    assert.strictEqual(hit.ref, 'pkg:child');
    assert.strictEqual(hit.node.kind, 'first');
});

console.log('=== 5. 真实包 ===');

const packRoot = path.join(__dirname, '../../../contentpacks-source/sagittarius-pack/data/sagittarius/loot_table');
function loadTables() {
    const map = new Map();
    const walk = (dir) => {
        let entries;
        try { entries = fs.readdirSync(dir, { withFileTypes: true }); } catch { return; }
        for (const e of entries) {
            const p = path.join(dir, e.name);
            if (e.isDirectory()) walk(p);
            else if (e.name.endsWith('.json')) {
                const rel = path.relative(packRoot, p).split(path.sep).join('/').replace(/\.json$/, '');
                map.set('sagittarius:' + rel, JSON.parse(fs.readFileSync(p, 'utf-8')));
            }
        }
    };
    walk(packRoot);
    return map;
}
const tables = loadTables();

test(`真实包 ${tables.size} 张表都能建树（不抛异常）`, () => {
    assert.ok(tables.size > 100);
    for (const [ref, table] of tables) {
        const tree = TR.parse(table);
        assert.ok(tree.root);
        assert.ok(tree.nodes.length >= 1);
        assert.deepStrictEqual(JSON.parse(JSON.stringify(TR.serialize(tree))), table, ref);
    }
});

test('真实包的形状分布符合调研（chest 是 slots）', () => {
    let slots = 0, choice = 0, empty = 0, mixed = 0;
    for (const [ref, table] of tables) {
        const s = TR.shape(table);
        if (s === 'slots') slots++;
        else if (s === 'choice') choice++;
        else if (s === 'empty') empty++;
        else if (s === 'mixed') mixed++;
    }
    assert.ok(slots >= 100, 'slots 表应 >= 100，实际 ' + slots);
    assert.ok(choice >= 10, 'choice 表应 >= 10，实际 ' + choice);
    // 2026-12-07 归一化后空表全部归档到 legacy/，data/**/loot_table 里应为 0
    assert.strictEqual(empty, 0, 'data/**/loot_table 里不应再有 0 池空表，实际 ' + empty);
    // 真实包里槽位池与多条目池不混用：mixed 可以为 0
});

test('真实表 theme/cold 是 choice，chests/cold_x_t4_basic 是 slots；空占位表已归档', () => {
    assert.strictEqual(TR.shape(tables.get('sagittarius:theme/cold')), 'choice');
    assert.strictEqual(TR.shape(tables.get('sagittarius:chests/cold_x_t4_basic')), 'slots');
    // 2026-12-07 归一化：空表/旧表移进 legacy/，不再出现在 data/**/loot_table 里
    assert.strictEqual(tables.has('sagittarius:standard/template'), false);
    assert.strictEqual(tables.has('sagittarius:unique/cold_t3'), false);
});

console.log(`\n${passed} passed, ${failed} failed`);
if (failed > 0) process.exit(1);
