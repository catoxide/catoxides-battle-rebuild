// ascii.test.js - 字符矩阵 + 形状 diff（自包含）
const assert = require('assert');
const Spec = require('../core/spec');
const Ascii = require('../core/ascii');

let passed = 0, failed = 0;
function test(name, fn) {
    try { fn(); passed++; console.log(`  ✓ ${name}`); }
    catch (e) { failed++; console.log(`  ✗ ${name}\n    ${e.message}`); }
}
const mk = (rows, palette) => Spec.validateSpec({ schema: 1, canvas: [rows[0].length, rows.length], palette, rows });

console.log('=== 1. toAscii ===');
test('黑=0 / 白=9 / 透明=.', () => {
    const a = Ascii.toAscii(mk(['0.9', '999'], { '0': '#000000', '9': '#FFFFFF', '.': null }));
    assert.deepStrictEqual(a, ['0.9', '999']);
});
test('中间灰落在 0-9 之间', () => {
    const a = Ascii.toAscii(mk(['5'], { '5': '#808080' }));
    assert.ok(Number(a[0]) >= 4 && Number(a[0]) <= 6, a[0]);
});
test('行宽与行数保持', () => {
    const a = Ascii.toAscii(mk(['00', '00', '..'], { '0': '#000000', '.': null }));
    assert.strictEqual(a.length, 3);
    assert.strictEqual(a[0].length, 2);
});

console.log('=== 2. diff ===');
const A = ['012', '345', '...'];
test('相同图 changed=0', () => {
    const d = Ascii.diff(A, A);
    assert.strictEqual(d.changed, 0);
    assert.ok(d.sameSize);
});
test('单像素不同 → changed=1 且标 #', () => {
    const B = ['012', '395', '...'];
    const d = Ascii.diff(A, B);
    assert.strictEqual(d.changed, 1);
    assert.ok(d.rows[1].includes('#'));
    assert.strictEqual(d.rows[0], '···');
});
test('尺寸不同标记 sameSize=false', () => {
    const d = Ascii.diff(A, ['012']);
    assert.strictEqual(d.sameSize, false);
    assert.ok(d.rows.length >= 3);
});

console.log(`\n结果: ${passed} 通过, ${failed} 失败`);
if (failed) process.exit(1);
