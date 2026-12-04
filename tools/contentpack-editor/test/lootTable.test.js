// lootTable.test.js - 掉落表图形化编辑核心（JSON ↔ 现代 Excel 层状结构 互转 + round-trip 对照）
const assert = require('assert');
const fs = require('fs');
const path = require('path');

const LT = require('../src/core/lootTable');

let passed = 0, failed = 0;
function test(name, fn) {
    try { fn(); passed++; console.log(`  ✓ ${name}`); }
    catch (e) { failed++; console.log(`  ✗ ${name}\n    ${e.message}`); }
}

console.log('=== 1. round-trip 无损（经层状结构） ===');
test('典型 material 表 round-trip 无损', () => {
    const json = {
        type: 'minecraft:chest',
        pools: [
            {
                rolls: 1,
                bonus_rolls: 0,
                random_chance: 0.5,
                entries: [
                    { type: 'minecraft:item', name: 'quark:ancient_tome', weight: 0.00625, functions: [{ function: 'quark:tome_enchant' }] },
                    { type: 'minecraft:item', name: 'minecraft:enchanted_book', weight: 0.0025 },
                ],
            },
        ],
        random_sequence: 'sagittarius:tome_test',
    };
    assert.deepStrictEqual(LT.verifyRoundTrip(json), []);
});

test('round-trip 保留未知字段不丢', () => {
    const json = {
        type: 'minecraft:chest',
        pools: [
            { rolls: 2, entries: [{ type: 'minecraft:item', name: 'a', weight: 1, custom_field: 'x' }], foo: 'bar' },
        ],
    };
    assert.deepStrictEqual(LT.verifyRoundTrip(json), []);
    const layers = LT.toLayers(json);
    assert.strictEqual(layers.pools[0].foo, 'bar');
    assert.strictEqual(layers.entries[0].custom_field, 'x');
});

test('round-trip 保留 function 多参数', () => {
    const json = {
        type: 'minecraft:chest',
        pools: [
            { rolls: 1, entries: [{ type: 'minecraft:item', name: 'a', weight: 1, functions: [{ function: 'minecraft:enchant', options: '#minecraft:on_random_loot', levels: 5 }] }] },
        ],
    };
    assert.deepStrictEqual(LT.verifyRoundTrip(json), []);
});

test('rolls 对象 {min,max,type} round-trip 无损', () => {
    const json = {
        type: 'minecraft:chest',
        pools: [
            {
                rolls: { min: 1, max: 2, type: 'minecraft:uniform' },
                entries: [{ type: 'minecraft:item', name: 'a', weight: 1 }],
            },
        ],
    };
    assert.deepStrictEqual(LT.verifyRoundTrip(json), []);
    assert.deepStrictEqual(LT.toLayers(json).pools[0].rolls, { min: 1, max: 2, type: 'minecraft:uniform' });
});

test('loot_table 条目 value 字段 round-trip 无损', () => {
    const json = {
        type: 'minecraft:chest',
        pools: [
            {
                rolls: 1,
                entries: [
                    { type: 'minecraft:loot_table', weight: 1, value: 'sagittarius:material/t0_basic' },
                    { type: 'minecraft:item', name: 'a', weight: 1 },
                ],
            },
        ],
    };
    assert.deepStrictEqual(LT.verifyRoundTrip(json), []);
    assert.strictEqual(LT.toLayers(json).entries[0].value, 'sagittarius:material/t0_basic');
});

test('group 条目 children round-trip 无损', () => {
    const json = {
        type: 'minecraft:chest',
        pools: [
            {
                rolls: { min: 0, max: 1, type: 'minecraft:uniform' },
                entries: [
                    {
                        type: 'minecraft:group',
                        children: [
                            { type: 'minecraft:item', name: 'minecraft:leather_helmet', functions: [{ function: 'minecraft:enchant_with_levels', levels: { min: 1, max: 5, type: 'minecraft:uniform' } }] },
                        ],
                    },
                ],
            },
        ],
    };
    assert.deepStrictEqual(LT.verifyRoundTrip(json), []);
    assert.deepStrictEqual(LT.toLayers(json).entries[0].children, json.pools[0].entries[0].children);
});

console.log('=== 2. 层状结构形状 ===');
test('toLayers 生成三层（pool/entry/function）', () => {
    const json = {
        type: 'minecraft:chest',
        pools: [
            { rolls: 1, entries: [{ type: 'minecraft:item', name: 'a', weight: 1, functions: [{ function: 'quark:tome_enchant' }] }] },
        ],
    };
    const layers = LT.toLayers(json);
    assert.strictEqual(layers.pools.length, 1);
    assert.strictEqual(layers.entries.length, 1);
    assert.strictEqual(layers.functions.length, 1);
    // pool 行
    assert.strictEqual(layers.pools[0].pool_index, 0);
    assert.strictEqual(layers.pools[0].rolls, 1);
    assert.strictEqual(layers.pools[0].entry_count, 1);
    // entry 行
    assert.strictEqual(layers.entries[0].pool_index, 0);
    assert.strictEqual(layers.entries[0].entry_index, 0);
    assert.strictEqual(layers.entries[0].name, 'a');
    assert.strictEqual(layers.entries[0].function_count, 1);
    // function 行
    assert.strictEqual(layers.functions[0].pool_index, 0);
    assert.strictEqual(layers.functions[0].entry_index, 0);
    assert.strictEqual(layers.functions[0].function_index, 0);
    assert.strictEqual(layers.functions[0].function, 'quark:tome_enchant');
    // 顶层字段保留
    assert.strictEqual(layers.type, 'minecraft:chest');
});

test('toLayers 不保留 entries/functions 在池/条目行', () => {
    const json = {
        type: 'minecraft:chest',
        pools: [
            { rolls: 1, entries: [{ type: 'minecraft:item', name: 'a', functions: [{ function: 'f' }] }] },
        ],
    };
    const layers = LT.toLayers(json);
    assert.ok(!('entries' in layers.pools[0]), 'pool 行不该有 entries');
    assert.ok(!('functions' in layers.entries[0]), 'entry 行不该有 functions');
});

test('fromLayers 还原（含多 pool/多 entry/多 function）', () => {
    const json = {
        type: 'minecraft:chest',
        pools: [
            { rolls: 1, entries: [
                { type: 'minecraft:item', name: 'a', weight: 1, functions: [{ function: 'f1' }, { function: 'f2' }] },
                { type: 'minecraft:item', name: 'b', weight: 2 },
            ] },
            { rolls: 2, entries: [
                { type: 'minecraft:item', name: 'c', weight: 3 },
            ] },
        ],
    };
    const layers = LT.toLayers(json);
    const back = LT.fromLayers(layers);
    assert.deepStrictEqual(back, json);
});

console.log('=== 3. diff 检测差异 ===');
test('diff 检测 weight 变化', () => {
    const a = { type: 'minecraft:chest', pools: [{ rolls: 1, entries: [{ type: 'minecraft:item', name: 'a', weight: 0.5 }] }] };
    const b = { type: 'minecraft:chest', pools: [{ rolls: 1, entries: [{ type: 'minecraft:item', name: 'a', weight: 0.6 }] }] };
    const diffs = LT.diffLootTable(a, b);
    assert.strictEqual(diffs.length, 1);
    assert.strictEqual(diffs[0].path, 'pools[0].entries[0].weight');
    assert.strictEqual(diffs[0].a, 0.5);
    assert.strictEqual(diffs[0].b, 0.6);
});

test('diff 检测新增 entry', () => {
    const a = { type: 'minecraft:chest', pools: [{ rolls: 1, entries: [{ type: 'minecraft:item', name: 'a' }] }] };
    const b = { type: 'minecraft:chest', pools: [{ rolls: 1, entries: [{ type: 'minecraft:item', name: 'a' }, { type: 'minecraft:item', name: 'b' }] }] };
    const diffs = LT.diffLootTable(a, b);
    assert.strictEqual(diffs.length, 1);
    assert.strictEqual(diffs[0].path, 'pools[0].entries[1]');
    assert.strictEqual(diffs[0].b.name, 'b');
});

test('diff 检测删除字段', () => {
    const a = { type: 'minecraft:chest', pools: [{ rolls: 1, entries: [{ type: 'minecraft:item', name: 'a', weight: 1 }] }] };
    const b = { type: 'minecraft:chest', pools: [{ rolls: 1, entries: [{ type: 'minecraft:item', name: 'a' }] }] };
    const diffs = LT.diffLootTable(a, b);
    assert.strictEqual(diffs.length, 1);
    assert.strictEqual(diffs[0].path, 'pools[0].entries[0].weight');
    assert.strictEqual(diffs[0].a, 1);
    assert.strictEqual(diffs[0].b, undefined);
});

test('diff 无变化返回空', () => {
    const a = { type: 'minecraft:chest', pools: [{ rolls: 1, entries: [{ type: 'minecraft:item', name: 'a', weight: 1 }] }] };
    const b = JSON.parse(JSON.stringify(a));
    assert.deepStrictEqual(LT.diffLootTable(a, b), []);
});

console.log('=== 4. 校验（坏数据） ===');
test('pools 缺失 → 抛错', () => {
    assert.throws(() => LT.toLayers({ type: 'minecraft:chest' }), /pools/);
});
test('非对象 → 抛错', () => {
    assert.throws(() => LT.toLayers('nope'), /掉落表不是对象/);
});
test('entry 不是对象 → 抛错', () => {
    assert.throws(() => LT.toLayers({ type: 'minecraft:chest', pools: [{ rolls: 1, entries: ['x'] }] }), /entry 不是对象/);
});

console.log('=== 5. 真实包表 round-trip ===');
const base = path.join(__dirname, '../../../contentpacks-source/sagittarius-pack/data/sagittarius/loot_table/material');
const files = ['t3_loot', 't3_treasure', 't4_loot', 't4_treasure', 't5_loot', 't5_treasure', 't6_loot'];
for (const f of files) {
    test(`${f}.json round-trip 无损`, () => {
        const p = path.join(base, f + '.json');
        if (!fs.existsSync(p)) { console.log(`    (跳过：${p} 不存在)`); return; }
        const json = JSON.parse(fs.readFileSync(p, 'utf-8'));
        assert.deepStrictEqual(LT.verifyRoundTrip(json), []);
    });
}

console.log(`\n${passed} passed, ${failed} failed`);
if (failed > 0) process.exit(1);
