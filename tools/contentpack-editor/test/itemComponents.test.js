// itemComponents.test.js - 物品数据组件（components）读写 / 预览 / 旧 NBT 迁移
const assert = require('assert');

const IC = require('../src/core/itemComponents');

let passed = 0, failed = 0;
function test(name, fn) {
    try { fn(); passed++; console.log(`  ✓ ${name}`); }
    catch (e) { failed++; console.log(`  ✗ ${name}\n    ${e.message}`); }
}
const entry = (functions) => ({ type: 'minecraft:item', name: 'minecraft:diamond_sword', functions: functions || [] });

console.log('=== 1. 读组件 ===');

test('set_components 的键值全部读出', () => {
    const e = entry([{ function: 'minecraft:set_components', components: {
        'minecraft:custom_name': { text: '斩钢', color: 'gold' },
        'minecraft:unbreakable': { show_in_tooltip: true },
    } }]);
    const r = IC.readComponents(e);
    assert.deepStrictEqual(r.components.map((c) => c.id).sort(), ['minecraft:custom_name', 'minecraft:unbreakable']);
    assert.strictEqual(r.components.find((c) => c.id === 'minecraft:custom_name').via, 'set_components');
});

test('set_name / set_lore / set_custom_data 映射成对应组件', () => {
    const e = entry([
        { function: 'minecraft:set_name', name: { text: '斩钢' } },
        { function: 'minecraft:set_custom_data', tag: { role: 'quest' } },
    ]);
    const r = IC.readComponents(e);
    const byId = Object.fromEntries(r.components.map((c) => [c.id, c]));
    assert.ok(byId['minecraft:custom_name']);
    assert.ok(byId['minecraft:custom_data']);
    assert.strictEqual(byId['minecraft:custom_name'].via, 'set_name');
    assert.strictEqual(byId['minecraft:custom_data'].via, 'set_custom_data');
});

test('后写的组件覆盖先写的（与游戏执行顺序一致）', () => {
    const e = entry([
        { function: 'minecraft:set_name', name: { text: '旧名' } },
        { function: 'minecraft:set_components', components: { 'minecraft:custom_name': { text: '新名' } } },
    ]);
    const c = IC.getComponent(e, 'minecraft:custom_name');
    assert.strictEqual(IC.textOf(c.value), '新名');
});

test('旧 set_nbt 被标记并给出提示', () => {
    const e = entry([{ function: 'minecraft:set_nbt', tag: { Damage: 3 } }]);
    const r = IC.readComponents(e);
    assert.strictEqual(r.legacyNbt, true);
    assert.ok(r.notes.some((n) => n.code === 'legacy-nbt'));
});

console.log('=== 2. 写组件 ===');

test('custom_name 写进 set_name，并清掉 set_components 里的同名键', () => {
    const e = entry([{ function: 'minecraft:set_components', components: { 'minecraft:custom_name': { text: '旧' }, 'minecraft:damage': 2 } }]);
    IC.setComponent(e, 'minecraft:custom_name', { text: '新', color: 'red' });
    const fns = e.functions;
    const named = fns.find((f) => f.function === 'minecraft:set_name');
    assert.ok(named);
    assert.strictEqual(named.name.text, '新');
    const comps = fns.find((f) => f.function === 'minecraft:set_components');
    assert.ok(comps);
    assert.ok(!('minecraft:custom_name' in comps.components));
    assert.strictEqual(comps.components['minecraft:damage'], 2);
});

test('custom_data 写进 set_custom_data', () => {
    const e = entry();
    IC.setComponent(e, 'minecraft:custom_data', { a: 1 });
    assert.strictEqual(e.functions[0].function, 'minecraft:set_custom_data');
    assert.deepStrictEqual(e.functions[0].tag, { a: 1 });
});

test('普通组件写 set_components；最后一个键删掉时函数也删掉', () => {
    const e = entry();
    IC.setComponent(e, 'minecraft:damage', 7);
    assert.strictEqual(e.functions[0].function, 'minecraft:set_components');
    assert.strictEqual(e.functions[0].components['minecraft:damage'], 7);
    IC.setComponent(e, 'minecraft:damage', undefined);
    assert.strictEqual(e.functions.length, 0);
});

test('删除 custom_name 会移除 set_name 函数', () => {
    const e = entry([{ function: 'minecraft:set_name', name: { text: 'x' } }]);
    IC.setComponent(e, 'minecraft:custom_name', undefined);
    assert.ok(!e.functions.some((f) => f.function === 'minecraft:set_name'));
});

console.log('=== 3. 预览 ===');

test('名称 / 颜色 / 描述 / 附魔 / 数量 全部生效', () => {
    const e = entry([
        { function: 'minecraft:set_name', name: { text: '斩钢', color: 'gold', italic: false } },
        { function: 'minecraft:set_lore', lore: [{ text: '第一行' }, { text: '第二行' }] },
        { function: 'minecraft:set_components', components: { 'minecraft:enchantments': { levels: { 'minecraft:sharpness': 5 } } } },
        { function: 'minecraft:set_count', count: { min: 2, max: 4, type: 'minecraft:uniform' } },
    ]);
    const p = IC.previewStack(e);
    assert.strictEqual(p.name, '斩钢');
    assert.strictEqual(p.color, '#ffaa00');
    assert.deepStrictEqual(p.lore, ['第一行', '第二行']);
    assert.deepStrictEqual(p.enchantments, [{ id: 'minecraft:sharpness', level: 5 }]);
    assert.strictEqual(p.count, '2–4');
});

test('没有自定义名称时用物品 id 生成可读名称', () => {
    assert.strictEqual(IC.previewStack(entry()).name, 'Diamond Sword');
});

test('文本组件兼容 translate / extra / JSON 字符串', () => {
    assert.strictEqual(IC.textOf({ translate: 'item.foo' }), 'item.foo');
    assert.strictEqual(IC.textOf({ text: 'A', extra: [{ text: 'B' }] }), 'AB');
    assert.strictEqual(IC.textOf('{"text":"C"}'), 'C');
});

console.log('=== 4. 旧 NBT 迁移 ===');

test('display.Name / display.Lore / Damage / Enchantments / 未知键都迁移', () => {
    const e = entry([{
        function: 'minecraft:set_nbt',
        tag: {
            display: { Name: '{"text":"旧剑","color":"gold"}', Lore: ['{"text":"旧描述"}'] },
            Damage: 12,
            Enchantments: [{ id: 'minecraft:sharpness', lvl: 3 }],
            CustomModelData: 9,
            my_plugin_tag: 'abc',
        },
    }]);
    const r = IC.migrateLegacyNbt(e);
    assert.strictEqual(r.migrated, 1);
    assert.ok(!e.functions.some((f) => f.function === 'minecraft:set_nbt'));
    const obj = IC.componentObject(e);
    assert.strictEqual(IC.textOf(obj['minecraft:custom_name']), '旧剑');
    assert.deepStrictEqual(IC.loreLines(obj['minecraft:lore']), ['旧描述']);
    assert.strictEqual(obj['minecraft:damage'], 12);
    assert.deepStrictEqual(obj['minecraft:enchantments'], { levels: { 'minecraft:sharpness': 3 } });
    assert.strictEqual(obj['minecraft:custom_model_data'], 9);
    assert.strictEqual(obj['minecraft:custom_data'].my_plugin_tag, 'abc');
});

test('迁移时保留已有 set_custom_data 的键', () => {
    const e = entry([
        { function: 'minecraft:set_custom_data', tag: { keep: 1 } },
        { function: 'minecraft:set_nbt', tag: { added: 2 } },
    ]);
    IC.migrateLegacyNbt(e);
    const data = IC.componentObject(e)['minecraft:custom_data'];
    assert.deepStrictEqual(data, { keep: 1, added: 2 });
});

test('没有 set_nbt 时迁移返回 0，不动文件', () => {
    const e = entry([{ function: 'minecraft:set_count', count: 2 }]);
    const r = IC.migrateLegacyNbt(e);
    assert.strictEqual(r.migrated, 0);
    assert.strictEqual(e.functions.length, 1);
});

console.log('=== 5. 输入解析与校验 ===');

test('纯文本自动包成 {"text":...}；JSON 正常解析', () => {
    assert.deepStrictEqual(IC.parseComponentInput('minecraft:custom_name', '斩钢').value, { text: '斩钢' });
    assert.deepStrictEqual(IC.parseComponentInput('minecraft:custom_name', '{"text":"斩钢"}').value, { text: '斩钢' });
    assert.strictEqual(IC.parseComponentInput('minecraft:damage', '7').value, 7);
    assert.strictEqual(IC.parseComponentInput('minecraft:damage', 'nope').ok, false);
});

test('基本校验能抓住明显错误', () => {
    assert.ok(IC.validateComponent('minecraft:lore', { text: 'x' }).length > 0);
    assert.ok(IC.validateComponent('minecraft:max_stack_size', 100).length > 0);
    assert.ok(IC.validateComponent('minecraft:rarity', 'legendary').length > 0);
    assert.deepStrictEqual(IC.validateComponent('minecraft:damage', 3), []);
});

test('组件库有默认值且可深拷贝（不共享引用）', () => {
    const a = IC.sampleFor('minecraft:lore');
    const b = IC.sampleFor('minecraft:lore');
    assert.notStrictEqual(a, b);
    a[0].text = 'changed';
    assert.notStrictEqual(b[0].text, 'changed');
    assert.ok(IC.COMPONENT_LIBRARY.length > 15);
});

console.log(`\n${passed} passed, ${failed} failed`);
if (failed > 0) process.exit(1);
