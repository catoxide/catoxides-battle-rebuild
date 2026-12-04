// spec.test.js - 像素贴图 spec 的解析/校验单测（自包含，无 jar / 无数据集依赖）
const assert = require('assert');
const Spec = require('../core/spec');

let passed = 0, failed = 0;
function test(name, fn) {
    try { fn(); passed++; console.log(`  ✓ ${name}`); }
    catch (e) { failed++; console.log(`  ✗ ${name}\n    ${e.message}`); }
}

const base = () => ({
    schema: 1,
    canvas: [4, 4],
    palette: { '.': null, '0': '#000000', '1': '#FFFFFF' },
    rows: ['0000', '0110', '0110', '0000'],
});
const ok = (spec) => Spec.validateSpec(spec);
const bad = (spec, re) => {
    let err = null;
    try { ok(spec); } catch (e) { err = e; }
    assert.ok(err, '应当抛错但没有');
    if (re) assert.ok(re.test(err.message), '错误信息不匹配: ' + err.message);
};

console.log('=== 1. 基本形状 ===');
test('合法 spec 通过', () => { assert.ok(ok(base())); });
test('JSON 字符串可解析', () => { assert.ok(Spec.parseSpec(JSON.stringify(base()))); });
test('坏 JSON 抛错', () => { assert.throws(() => Spec.parseSpec('{bad')); });
test('schema 必须为 1', () => bad(Object.assign(base(), { schema: 2 }), /schema/));
test('canvas 非正整数抛错', () => bad(Object.assign(base(), { canvas: [0, 4] }), /canvas/));
test('canvas 单边超限抛错', () => bad(Object.assign(base(), { canvas: [257, 1] }), /256/));

console.log('=== 2. palette ===');
test('palette 为空抛错', () => bad(Object.assign(base(), { palette: {} }), /不能为空/));
test('符号双字符抛错', () => bad(Object.assign(base(), { palette: { ab: '#000000' } }), /单个/));
test('符号空格抛错', () => bad(Object.assign(base(), { palette: { ' ': '#000000' } }), /单字符|单个/));
test('颜色非法抛错', () => bad(Object.assign(base(), { palette: { '0': '#GGGGGG' } }), /非法颜色/));
test('颜色缺 # 抛错', () => bad(Object.assign(base(), { palette: { '0': '000000' } }), /非法颜色/));

console.log('=== 3. rows ===');
test('行数不符抛错', () => bad(Object.assign(base(), { rows: ['0000'] }), /rows 有 1 行/));
test('行宽不符抛错', () => bad(Object.assign(base(), { rows: ['000', '0110', '0110', '0000'] }), /rows\[0\].*长度 3/));
test('未知符号抛错（带坐标）', () => bad(Object.assign(base(), { rows: ['00x0', '0110', '0110', '0000'] }), /rows\[0\]\[2\]/));
test('行不是字符串抛错', () => bad(Object.assign(base(), { rows: [0, 1, 2, 3] }), /须为字符串/));

console.log('=== 4. alpha 策略 ===');
test('默认 binary 拒绝半透明（提示 render_type）', () => bad(Object.assign(base(), {
    palette: { '.': null, '0': '#00000080' },
    rows: ['0000', '0000', '0000', '0000'],
}), /translucent.*render_type|render_type.*translucent/s));
test('显式 alpha=translucent 允许半透明', () => {
    ok(Object.assign(base(), { alpha: 'translucent', palette: { '.': null, '0': '#00000080' }, rows: ['0000', '0000', '0000', '0000'] }));
});
test('alpha 非法值抛错', () => bad(Object.assign(base(), { alpha: 'blend' }), /alpha/));

console.log('=== 5. target / source ===');
test('target.namespace 非法抛错', () => bad(Object.assign(base(), { target: { namespace: 'Bad NS' } }), /target\.namespace/));
test('target.kind 非法抛错', () => bad(Object.assign(base(), { target: { kind: 'entity' } }), /target\.kind/));
test('target.name 含 .. 抛错', () => bad(Object.assign(base(), { target: { name: '../evil' } }), /target\.name/));
test('合法 target 通过', () => { ok(Object.assign(base(), { target: { namespace: 'demo', kind: 'block', name: 'a/b' } })); });
test('source.sha1 非法抛错', () => bad(Object.assign(base(), { source: { texture: 'minecraft:item/iron_ingot', sha1: 'xyz' } }), /sha1/));

console.log('=== 6. 工具函数 ===');
test('symbolTable 解析颜色与透明', () => {
    const t = Spec.symbolTable(ok(base()));
    assert.strictEqual(t['.'], null);
    assert.deepStrictEqual(t['0'], { r: 0, g: 0, b: 0, a: 255 });
});
test('usedSymbols 统计次数', () => {
    const u = Spec.usedSymbols(ok(base()));
    assert.strictEqual(u['0'], 12);
    assert.strictEqual(u['1'], 4);
    assert.strictEqual(u['.'], 0);
});

console.log(`\n结果: ${passed} 通过, ${failed} 失败`);
if (failed) process.exit(1);
