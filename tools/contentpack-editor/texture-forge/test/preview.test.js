// preview.test.js - 放大预览（最近邻）+ 棋盘底（自包含）
const assert = require('assert');
const Preview = require('../core/preview');

let passed = 0, failed = 0;
function test(name, fn) {
    try { fn(); passed++; console.log(`  ✓ ${name}`); }
    catch (e) { failed++; console.log(`  ✗ ${name}\n    ${e.message}`); }
}
const img = (w, h, fill) => {
    const fn = fill || (() => null);
    const data = Buffer.alloc(w * h * 4);
    for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) {
        const c = fn(x, y) || [0, 0, 0, 0];
        const i = (y * w + x) * 4;
        for (let k = 0; k < 4; k++) data[i + k] = c[k];
    }
    return { width: w, height: h, data };
};

console.log('=== 1. 尺寸与最近邻 ===');
test('2× 放大尺寸正确', () => {
    const out = Preview.upscale(img(2, 2, () => [255, 0, 0, 255]), 2, { bg: 'none' });
    assert.strictEqual(out.width, 4);
    assert.strictEqual(out.height, 4);
});
test('最近邻：每个源像素复制成 S×S 块', () => {
    const im = img(2, 1, (x) => (x === 0 ? [255, 0, 0, 255] : [0, 0, 255, 255]));
    const out = Preview.upscale(im, 3, { bg: 'none' });
    // (0,0)-(2,2) 红，(3,0)-(5,2) 蓝
    for (const [x, y, rgb] of [[0, 0, [255, 0, 0]], [2, 2, [255, 0, 0]], [3, 0, [0, 0, 255]], [5, 2, [0, 0, 255]]]) {
        const o = (y * out.width + x) * 4;
        assert.deepStrictEqual([...out.data.slice(o, o + 3)], rgb);
    }
});
test('scale 夹到 1..32', () => {
    assert.strictEqual(Preview.upscale(img(1, 1), 0, { bg: 'none' }).width, 1);
    assert.strictEqual(Preview.upscale(img(1, 1), 99, { bg: 'none' }).width, 32);
});

console.log('=== 2. 背景与透明 ===');
test('bg=none 保留透明', () => {
    const out = Preview.upscale(img(1, 1, () => null), 2, { bg: 'none' });
    assert.strictEqual(out.data[3], 0);
});
test('bg=checker 透明区被棋盘填充（不透明）', () => {
    const out = Preview.upscale(img(2, 2, () => null), 4, { bg: 'checker', checker: 4 });
    assert.strictEqual(out.data[3], 255);
    const a = out.data[0], b = out.data[(0 * out.width + 4) * 4];
    assert.notStrictEqual(a, b, '相邻棋盘块应不同色');
});
test('bg=dark 填充深色', () => {
    const out = Preview.upscale(img(1, 1, () => null), 2, { bg: 'dark' });
    assert.deepStrictEqual([...out.data.slice(0, 3)], [0x1b, 0x1d, 0x23]);
});
test('半透明像素与底色混合而非直接覆盖', () => {
    const out = Preview.upscale(img(1, 1, () => [255, 255, 255, 128]), 1, { bg: 'dark' });
    assert.ok(out.data[0] > 0x1b && out.data[0] < 255, '应介于底色与白之间: ' + out.data[0]);
});

console.log(`\n结果: ${passed} 通过, ${failed} 失败`);
if (failed) process.exit(1);
