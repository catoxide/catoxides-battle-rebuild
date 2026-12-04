// render.test.js - 渲染确定性 + PNG 反推 spec 无损往返（自包含，无 jar 依赖）
const assert = require('assert');
const Spec = require('../core/spec');
const Render = require('../core/render');
const Import = require('../core/import');

let passed = 0, failed = 0;
function test(name, fn) {
    try { fn(); passed++; console.log(`  ✓ ${name}`); }
    catch (e) { failed++; console.log(`  ✗ ${name}\n    ${e.message}`); }
}

function makeImage(w, h, fill) {
    const data = Buffer.alloc(w * h * 4);
    for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
        const c = fill(x, y) || [0, 0, 0, 0];
        const i = (y * w + x) * 4;
        data[i] = c[0]; data[i + 1] = c[1]; data[i + 2] = c[2]; data[i + 3] = c[3];
    }
    return { width: w, height: h, data };
}
const visibleEqual = (a, b) => {
    if (a.length !== b.length) return false;
    for (let i = 0; i < a.length; i += 4) {
        if (a[i + 3] === 0 && b[i + 3] === 0) continue; // 透明像素的 RGB 不可见
        for (let k = 0; k < 4; k++) if (a[i + k] !== b[i + k]) return false;
    }
    return true;
};

console.log('=== 1. 渲染 ===');
const spec = Spec.validateSpec({
    schema: 1, canvas: [2, 2],
    palette: { '.': null, a: '#FF0000', b: '#00FF00CC' },
    alpha: 'translucent',
    rows: ['ab', '.a'],
});
test('像素颜色/透明度精确', () => {
    const r = Render.render(spec);
    assert.strictEqual(r.width, 2);
    assert.deepStrictEqual([...r.data.slice(0, 4)], [255, 0, 0, 255]);
    assert.deepStrictEqual([...r.data.slice(4, 8)], [0, 255, 0, 204]);
    assert.deepStrictEqual([...r.data.slice(8, 12)], [0, 0, 0, 0]);
    assert.deepStrictEqual([...r.data.slice(12, 16)], [255, 0, 0, 255]);
});
test('两次渲染逐字节相同', () => {
    assert.ok(Buffer.from(Render.render(spec).data).equals(Buffer.from(Render.render(spec).data)));
});

console.log('=== 2. PNG → spec（import）===');
const img = makeImage(4, 4, (x, y) => {
    if (y === 3 || (y === 2 && x >= 2)) return [0, 0, 0, 0];
    if (x < 2) return [0x10, 0x20, 0x30, 255];
    return [0xFF, 0x00, 0x00, 255];
});
test('无损往返（渲染回来逐像素相同）', () => {
    const r = Import.toSpec(img);
    assert.strictEqual(r.lossless, true);
    assert.strictEqual(r.colors, 2);
    const back = Render.render(Spec.validateSpec(r.spec));
    assert.ok(visibleEqual(back.data, img.data), '渲染结果与原图不一致');
});
test('透明像素统一记成 .，且不进色板', () => {
    const r = Import.toSpec(img);
    assert.strictEqual(r.spec.palette['.'], null);
    assert.ok(r.spec.rows[3] === '....');
});
test('颜色按出现频次分配符号（高频先）', () => {
    const r = Import.toSpec(img);
    // 注意：数字符号在 JS 对象里永远排在最前（整数键序），所以按值断言而不是按键序
    assert.strictEqual(r.spec.palette['0'], '#102030'); // 6 次 > 4 次
    assert.strictEqual(r.spec.palette['1'], '#FF0000');
});
test('半透明图自动声明 alpha=translucent', () => {
    const im = makeImage(2, 1, (x) => [255, 0, 0, x === 0 ? 128 : 255]);
    const r = Import.toSpec(im);
    assert.strictEqual(r.spec.alpha, 'translucent');
    Spec.validateSpec(r.spec); // 不抛错
});
test('颜色超过 62 种直接报错（不偷偷量化）', () => {
    const im = makeImage(64, 1, (x) => [x * 4, 0, 0, 255]);
    assert.throws(() => Import.toSpec(im), /超过单张 spec 上限/);
});
test('import 出的 spec 全部通过校验', () => {
    const im = makeImage(16, 16, (x, y) => (x + y) % 3 === 0 ? [0, 0, 0, 0] : [(x % 2) * 255, (y % 2) * 255, 128, 255]);
    const r = Import.toSpec(im);
    assert.ok(Spec.validateSpec(r.spec));
});

console.log(`\n结果: ${passed} 通过, ${failed} 失败`);
if (failed) process.exit(1);
