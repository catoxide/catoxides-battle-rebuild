// report.test.js - 体检指标单测（自包含）
const assert = require('assert');
const Spec = require('../core/spec');
const Report = require('../core/report');

let passed = 0, failed = 0;
function test(name, fn) {
    try { fn(); passed++; console.log(`  ✓ ${name}`); }
    catch (e) { failed++; console.log(`  ✗ ${name}\n    ${e.message}`); }
}
const mk = (rows, palette, extra) => Spec.validateSpec(Object.assign({
    schema: 1, canvas: [rows[0].length, rows.length], palette, rows,
}, extra || {}));
const P = { '.': null, '0': '#000000', '1': '#FFFFFF' };

console.log('=== 1. 形状 ===');
test('包围盒与填充率', () => {
    const r = Report.analyze(mk(['....', '.00.', '.00.', '....'], P));
    assert.deepStrictEqual(r.bbox, [1, 1, 2, 2]);
    assert.strictEqual(r.fillRatio, 1);
});
test('空图 → bbox null + 提示', () => {
    const r = Report.analyze(mk(['..', '..'], P));
    assert.strictEqual(r.bbox, null);
    assert.ok(r.issues.some((i) => i.code === 'W-SHAPE-EMPTY'));
});
test('左右对称 = 1', () => {
    const r = Report.analyze(mk(['.00.', '0110', '.00.', '....'], P));
    assert.strictEqual(r.symmetry.horizontal, 1);
});

console.log('=== 2. 像素问题（带坐标）===');
test('孤立像素被点名', () => {
    const r = Report.analyze(mk(['....', '.0..', '....', '....'], P));
    assert.strictEqual(r.isolated.count, 1);
    assert.deepStrictEqual(r.isolated.sample[0], [1, 1]);
    assert.ok(r.issues.some((i) => i.code === 'W-PIXEL-ISOLATED' && i.count === 1));
});
test('近色对被点名', () => {
    const r = Report.analyze(mk(['01', '10'], { '.': null, '0': '#808080', '1': '#808081' }));
    assert.strictEqual(r.palette.nearDuplicates.length, 1);
    assert.ok(r.issues.some((i) => i.code === 'W-PALETTE-NEAR-DUP'));
});
test('未使用符号被点名', () => {
    const r = Report.analyze(mk(['00', '00'], P));
    assert.deepStrictEqual(r.palette.unused, ['1', '.']); // 整数键在对象里排最前
    assert.ok(r.issues.some((i) => i.code === 'W-PALETTE-UNUSED'));
});

console.log('=== 3. 边缘 / 平铺 ===');
test('边框计数', () => {
    const r = Report.analyze(mk(['00', '00'], P));
    assert.deepStrictEqual(r.border, { top: 2, bottom: 2, left: 2, right: 2 });
});
test('物品贴边 → W-SHAPE-CLIPPED', () => {
    const r = Report.analyze(mk(['00', '00'], P, { target: { kind: 'item', name: 'x' } }));
    assert.ok(r.issues.some((i) => i.code === 'W-SHAPE-CLIPPED'));
});
test('方块接缝明显 → W-TILE-SEAM', () => {
    // 内部两行相同，只有首尾行不同 → 拼接后接缝差是平均相邻差的数倍
    const r = Report.analyze(mk(['00', '00', '00', '11'], P, { target: { kind: 'block', name: 'x' } }));
    assert.ok(r.seam.vertical > 2.5, 'seam=' + r.seam.vertical);
    assert.ok(r.issues.some((i) => i.code === 'W-TILE-SEAM'));
});
test('均匀图无接缝提示', () => {
    const r = Report.analyze(mk(['00', '00', '00', '00'], P, { target: { kind: 'block', name: 'x' } }));
    assert.ok(!r.issues.some((i) => i.code === 'W-TILE-SEAM'));
});

console.log('=== 4. 透明统计 ===');
test('不透明/透明/半透明计数', () => {
    const r = Report.analyze(Spec.validateSpec({
        schema: 1, canvas: [2, 1], alpha: 'translucent',
        palette: { '.': null, a: '#FF0000', b: '#FF000080' },
        rows: ['ab'],
    }));
    assert.deepStrictEqual(r.alpha, { opaque: 2, transparent: 0, partial: 1, mode: 'translucent' });
    assert.strictEqual(r.palette.size, 3);
});

console.log(`\n结果: ${passed} 通过, ${failed} 失败`);
if (failed) process.exit(1);
