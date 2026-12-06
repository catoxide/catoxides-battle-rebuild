// lootStats.test.js - 掉落表统计：精确分数、期望产出、嵌套子池、权重整数化、批量解析
const assert = require('assert');
const fs = require('fs');
const path = require('path');

const LS = require('../src/core/lootStats');

let passed = 0, failed = 0;
function test(name, fn) {
    try { fn(); passed++; console.log(`  ✓ ${name}`); }
    catch (e) { failed++; console.log(`  ✗ ${name}\n    ${e.message}`); }
}

const { Frac } = LS;
const f = (n, d) => Frac.make(n, d === undefined ? 1 : d);
const eq = (a, b, msg) => assert.strictEqual(LS.formatFraction(a), LS.formatFraction(b), msg);

console.log('=== 1. 精确有理数（不经过浮点） ===');

test('1/3 + 1/6 正好是 1/2', () => {
    eq(Frac.add(f(1, 3), f(1, 6)), f(1, 2));
});

test('十进制字符串按字面展开（0.00625 = 1/160）', () => {
    eq(Frac.from('0.00625'), f(1, 160));
    eq(Frac.from(0.0025), f(1, 400));
});

test('三个等权重条目的概率都精确是 1/3', () => {
    const t = {
        type: 'minecraft:chest',
        pools: [{ rolls: 1, entries: [
            { type: 'minecraft:item', name: 'a' },
            { type: 'minecraft:item', name: 'b' },
            { type: 'minecraft:item', name: 'c' },
        ] }],
    };
    const r = LS.analyze(t);
    for (const e of r.pools[0].entries) eq(e.selectChance, f(1, 3));
    assert.strictEqual(LS.percentText(f(1, 3)), '33.3333%');
});

test('百分比四舍五入到指定小数位', () => {
    assert.strictEqual(LS.percentText(f(1, 6), 2), '16.67%');
    assert.strictEqual(LS.percentText(f(1, 160), 4), '0.625%');
    assert.strictEqual(LS.percentText(f(1, 1000000), 4), '0.0001%');
});

console.log('=== 2. 池 / 条目概率 ===');

test('权重 1/2/3 → 1/6、1/3、1/2（empty 也占权重）', () => {
    const t = {
        type: 'minecraft:chest',
        pools: [{ rolls: 1, entries: [
            { type: 'minecraft:item', name: 'a', weight: 1 },
            { type: 'minecraft:item', name: 'b', weight: 2 },
            { type: 'minecraft:empty', weight: 3 },
        ] }],
    };
    const r = LS.analyze(t);
    const p = r.pools[0];
    eq(p.totalWeight, f(6));
    eq(p.entries[0].selectChance, f(1, 6));
    eq(p.entries[1].selectChance, f(2, 6));
    eq(p.entries[2].selectChance, f(3, 6));
});

test('pool.random_chance 与 entry.random_chance 相乘', () => {
    const t = {
        type: 'minecraft:chest',
        pools: [{ rolls: 1, random_chance: 0.5, entries: [
            { type: 'minecraft:item', name: 'a', weight: 1, random_chance: 0.5 },
            { type: 'minecraft:item', name: 'b', weight: 1 },
        ] }],
    };
    const r = LS.analyze(t);
    eq(r.pools[0].entries[0].selectChance, f(1, 8));
    eq(r.pools[0].entries[1].selectChance, f(1, 4));
});

test('1.21.1 的 conditions.random_chance 当成概率算（不是 random_chance 字段）', () => {
    const t = {
        type: 'minecraft:chest',
        pools: [{
            rolls: 1,
            conditions: [{ condition: 'minecraft:random_chance', chance: 0.02 }],
            entries: [{ type: 'minecraft:item', name: 'a', weight: 1, conditions: [{ condition: 'minecraft:random_chance', chance: 0.5 }] }],
        }],
    };
    const r = LS.analyze(t);
    eq(r.pools[0].chance, f(1, 50));
    eq(r.pools[0].entries[0].selectChance, f(1, 100));
    assert.strictEqual(r.unmodeledConditions, 0);
});

test('未建模条件按通过计，但会给出提示', () => {
    const t = { pools: [{ entries: [{ type: 'minecraft:item', name: 'a', conditions: [{ condition: 'minecraft:entity_properties' }] }] }] };
    const r = LS.analyze(t);
    assert.ok(r.unmodeledConditions >= 1);
    assert.ok(r.issues.some((i) => i.code === 'conditions-unmodeled'));
});

test('rolls {1..3 uniform} → 期望 2 次', () => {
    const t = {
        type: 'minecraft:chest',
        pools: [{ rolls: { min: 1, max: 3, type: 'minecraft:uniform' }, entries: [{ type: 'minecraft:item', name: 'a' }] }],
    };
    const r = LS.analyze(t);
    eq(r.pools[0].expectedRolls, f(2));
    eq(r.pools[0].expectedItemsPerTable, f(2));
});

test('bonus_rolls 按 luck 缩放（默认 luck=0）', () => {
    const t = {
        type: 'minecraft:chest',
        pools: [{ rolls: 1, bonus_rolls: 2, entries: [{ type: 'minecraft:item', name: 'a' }] }],
    };
    assert.strictEqual(LS.analyze(t).pools[0].expectedRolls.n, 1n);
    assert.strictEqual(LS.analyze(t, { luck: 2 }).pools[0].expectedRolls.n, 5n);
});

console.log('=== 3. set_count 与期望数量 ===');

test('set_count add 默认 false：数量 12-16 → 期望 14，不是 15', () => {
    const entry = { type: 'minecraft:item', name: 'a', functions: [{ function: 'minecraft:set_count', count: { min: 12, max: 16, type: 'minecraft:uniform' } }] };
    eq(LS.countMean(entry), f(14));
});

test('set_count add:true → 1 + 期望数量', () => {
    const entry = { type: 'minecraft:item', name: 'a', functions: [{ function: 'minecraft:set_count', count: 4, add: true }] };
    eq(LS.countMean(entry), f(5));
});

test('每次 roll 的期望 = 选中概率 × 单份数量 × rolls', () => {
    const t = {
        type: 'minecraft:chest',
        pools: [{
            rolls: 2,
            entries: [
                { type: 'minecraft:item', name: 'a', weight: 1, functions: [{ function: 'minecraft:set_count', count: 10 }] },
                { type: 'minecraft:item', name: 'b', weight: 1 },
            ],
        }],
    };
    const r = LS.analyze(t);
    eq(r.pools[0].entries[0].expectedCountPerTable, f(10)); // 1/2 × 10 × 2
    eq(r.pools[0].entries[1].expectedCountPerTable, f(1));  // 1/2 × 1 × 2
    eq(r.totals.expectedItems, f(11));
});

console.log('=== 4. group / 嵌套子池 ===');

test('group children 与同池其它条目一起参与权重（group 自身 weight 不参与）', () => {
    const t = {
        type: 'minecraft:chest',
        pools: [{ rolls: 1, entries: [
            { type: 'minecraft:group', weight: 999, children: [
                { type: 'minecraft:item', name: 'a', weight: 1 },
                { type: 'minecraft:item', name: 'b', weight: 2 },
            ] },
            { type: 'minecraft:item', name: 'c', weight: 1 },
        ] }],
    };
    const r = LS.analyze(t);
    assert.strictEqual(r.pools[0].entries.length, 2);
    eq(r.pools[0].entries[0].selectChance, f(3, 4)); // 子条目权重和 3 / 总权重 4
    eq(r.pools[0].entries[1].selectChance, f(1, 4));
    assert.strictEqual(r.items.length, 3);
});

test('子池引用：父池概率 × 子表期望，物品汇总', () => {
    const child = {
        type: 'minecraft:chest',
        pools: [{ rolls: 2, entries: [{ type: 'minecraft:item', name: 'child:item', weight: 1 }] }],
    };
    const parent = {
        type: 'minecraft:chest',
        pools: [{ rolls: 1, entries: [
            { type: 'minecraft:loot_table', value: 'child:table', weight: 1 },
            { type: 'minecraft:item', name: 'parent:item', weight: 1 },
        ] }],
    };
    const r = LS.analyze(parent, { resolve: (ref) => (ref === 'child:table' ? child : null) });
    eq(r.pools[0].entries[0].expectedCountPerTable, f(1)); // 1/2 × 子表 2
    const byId = Object.fromEntries(r.items.map((it) => [it.id, it.expected]));
    eq(byId['child:item'], f(1));
    eq(byId['parent:item'], f(1, 2));
    eq(r.totals.expectedItems, f(3, 2));
});

test('子池缺失 → missing-reference，期望按 0', () => {
    const parent = {
        type: 'minecraft:chest',
        pools: [{ rolls: 1, entries: [{ type: 'minecraft:loot_table', value: 'nope:missing' }] }],
    };
    const r = LS.analyze(parent, { resolve: () => null });
    assert.ok(r.issues.some((i) => i.code === 'missing-reference'));
    eq(r.totals.expectedItems, f(0));
});

test('子池成环 → reference-cycle，不会无限递归', () => {
    const a = { type: 'minecraft:chest', pools: [{ rolls: 1, entries: [] }] };
    const b = { type: 'minecraft:chest', pools: [{ rolls: 1, entries: [{ type: 'minecraft:loot_table', value: 'pkg:a' }] }] };
    a.pools[0].entries.push({ type: 'minecraft:loot_table', value: 'pkg:b' });
    const r = LS.analyze(a, { resolve: (ref) => (ref === 'pkg:a' ? a : ref === 'pkg:b' ? b : null) });
    assert.ok(r.issues.some((i) => i.code === 'reference-cycle'), JSON.stringify(r.issues));
});

test('collectRefs 递归收集 group children 里的引用', () => {
    const t = { pools: [{ entries: [
        { type: 'minecraft:loot_table', value: 'a:one' },
        { type: 'minecraft:group', children: [{ type: 'minecraft:loot_table', value: 'b:two' }] },
    ] }] };
    assert.deepStrictEqual(LS.collectRefs(t).sort(), ['a:one', 'b:two']);
});

console.log('=== 5. 权重整数化 ===');

test('0.5 / 0.25 → 2 / 1，概率不变', () => {
    const pool = { rolls: 1, entries: [
        { type: 'minecraft:item', name: 'a', weight: 0.5 },
        { type: 'minecraft:item', name: 'b', weight: 0.25 },
    ] };
    const before = LS.analyze({ pools: [JSON.parse(JSON.stringify(pool))] }).pools[0].entries.map((e) => LS.formatFraction(e.selectChance));
    const r = LS.integerizePool(pool);
    assert.strictEqual(r.changed, true);
    assert.deepStrictEqual(pool.entries.map((e) => e.weight), [2, 1]);
    const after = LS.analyze({ pools: [pool] }).pools[0].entries.map((e) => LS.formatFraction(e.selectChance));
    assert.deepStrictEqual(after, before);
});

test('整数权重不被动，返回 changed:false', () => {
    const pool = { entries: [{ type: 'minecraft:item', weight: 2 }, { type: 'minecraft:item', weight: 4 }] };
    const r = LS.integerizePool(pool);
    assert.strictEqual(r.changed, false);
});

test('非整数权重产生 weight-not-integer 提示', () => {
    const r = LS.analyze({ pools: [{ entries: [{ type: 'minecraft:item', name: 'a', weight: 0.5 }] }] });
    assert.ok(r.issues.some((i) => i.code === 'weight-not-integer'));
});

console.log('=== 6. 批量文本解析 ===');

test('id / 权重 / 数量 / 区间 / 注释', () => {
    const rows = LS.parseItemLines([
        '# comment',
        'minecraft:iron_ingot',
        'minecraft:gold_ingot 5',
        'minecraft:diamond 2 3-6',
        'minecraft:stick x16',
        'minecraft:coal*32',
        'minecraft:emerald | 4 | 2-3',
        'not-an-id',
    ].join('\n'));
    assert.strictEqual(rows.length, 7);
    assert.strictEqual(rows[0].id, 'minecraft:iron_ingot');
    assert.strictEqual(rows[1].weight, 5);
    assert.deepStrictEqual(rows[2].count, { min: 3, max: 6 });
    assert.deepStrictEqual(rows[3].count, { min: 16, max: 16 });
    assert.deepStrictEqual(rows[4].count, { min: 32, max: 32 });
    assert.strictEqual(rows[5].weight, 4);
    assert.deepStrictEqual(rows[5].count, { min: 2, max: 3 });
    assert.ok(rows[6].error);
});

console.log('=== 7. 真实内容包 ===');

const packRoot = path.join(__dirname, '../../../contentpacks-source');
function loadPackTables() {
    const map = new Map();
    const walk = (dir) => {
        let entries;
        try { entries = fs.readdirSync(dir, { withFileTypes: true }); } catch { return; }
        for (const e of entries) {
            const p = path.join(dir, e.name);
            if (e.isDirectory()) walk(p);
            else if (e.name.endsWith('.json') && p.split(path.sep).includes('loot_table')) {
                const m = /data[\\/]([^\\/]+)[\\/]loot_table[\\/](.+)\.json$/.exec(p);
                if (!m) continue;
                try { map.set(m[1] + ':' + m[2].replace(/\\/g, '/'), JSON.parse(fs.readFileSync(p, 'utf-8'))); } catch { /* 跳过坏文件 */ }
            }
        }
    };
    walk(packRoot);
    return map;
}

const packTables = loadPackTables();
test(`真实包 ${packTables.size} 张表全部可统计（不抛异常、期望非负）`, () => {
    assert.ok(packTables.size > 100, '应扫到 100+ 张掉落表');
    let n = 0;
    for (const [ref, table] of packTables) {
        const r = LS.analyze(table, { resolve: (x) => packTables.get(x) || null });
        assert.ok(r.totals.expectedItems.n >= 0n, ref + ' 期望为负');
        n++;
    }
    assert.strictEqual(n, packTables.size);
});

test('真实表 t3_loot 的期望与子池统计可用', () => {
    const table = packTables.get('sagittarius:material/t3_loot') || [...packTables.entries()].find(([k]) => k.endsWith('t3_loot'))?.[1];
    if (!table) { console.log('    (跳过：t3_loot 不存在)'); return; }
    const r = LS.analyze(table, { resolve: (x) => packTables.get(x) || null });
    assert.ok(LS.Frac.cmp(r.totals.expectedItems, LS.ZERO) > 0);
    assert.ok(r.items.length > 0);
});

console.log(`\n${passed} passed, ${failed} failed`);
if (failed > 0) process.exit(1);
