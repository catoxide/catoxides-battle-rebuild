// palette.test.js - 多来源合并 / N 级 ramp / 覆盖报告（自包含）
const assert = require('assert');
const Palette = require('../core/palette');

let passed = 0, failed = 0;
function test(name, fn) {
    try { fn(); passed++; console.log(`  ✓ ${name}`); }
    catch (e) { failed++; console.log(`  ✗ ${name}\n    ${e.message}`); }
}

console.log('=== 1. buildRamp ===');
test('按明度排序（暗→亮）', () => {
    const r = Palette.buildRamp(['#FFFFFF', '#000000', '#808080']);
    assert.deepStrictEqual(r.map((e) => e.hex), ['#000000', '#808080', '#FFFFFF']);
});
test('N 级等距取点', () => {
    const r = Palette.buildRamp(['#000000', '#404040', '#808080', '#C0C0C0', '#FFFFFF'], 3);
    assert.strictEqual(r.length, 3);
    assert.strictEqual(r[0].hex, '#000000');
    assert.strictEqual(r[2].hex, '#FFFFFF');
});
test('近色去重（<0.008）', () => {
    const r = Palette.buildRamp(['#808080', '#818181', '#FFFFFF']);
    assert.strictEqual(r.length, 2);
});
test('n >= 数量时全给', () => {
    const r = Palette.buildRamp(['#000000', '#FFFFFF'], 8);
    assert.strictEqual(r.length, 2);
});
test('空输入 → 空 ramp', () => { assert.deepStrictEqual(Palette.buildRamp([]), []); });

console.log('=== 2. coverage（--gaps）===');
test('缺暗部被点名', () => {
    const c = Palette.coverage(['#808080', '#A0A0A0', '#C0C0C0', '#FFFFFF']);
    assert.ok(c.notes.some((n) => n.includes('缺暗部')), JSON.stringify(c.notes));
});
test('缺亮部被点名', () => {
    const c = Palette.coverage(['#000000', '#202020', '#404040', '#606060']);
    assert.ok(c.notes.some((n) => n.includes('缺亮部')), JSON.stringify(c.notes));
});
test('色阶断层被点名', () => {
    const c = Palette.coverage(['#000000', '#FFFFFF']);
    assert.ok(c.notes.some((n) => n.includes('断层')), JSON.stringify(c.notes));
});
test('完整 ramp 不报缺暗/缺亮', () => {
    const c = Palette.coverage(['#100C1C', '#3B2754', '#6F4FAB', '#8D6ACC', '#B38EF3', '#FECBE6']);
    assert.ok(!c.notes.some((n) => n.includes('缺暗部')), JSON.stringify(c.notes));
    assert.ok(!c.notes.some((n) => n.includes('缺亮部')), JSON.stringify(c.notes));
    assert.strictEqual(c.count, 6);
});
test('L 范围与相邻差有数值', () => {
    const c = Palette.coverage(['#000000', '#808080', '#FFFFFF']);
    assert.strictEqual(c.Lmin, 0);
    assert.strictEqual(c.Lmax, 1);
    assert.strictEqual(c.adjacent.length, 2);
    assert.ok(c.maxDE > c.minDE);
});

console.log(`\n结果: ${passed} 通过, ${failed} 失败`);
if (failed) process.exit(1);
