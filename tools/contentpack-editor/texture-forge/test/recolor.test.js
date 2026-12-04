// recolor.test.js - 派生/色板投影（自包含）
const assert = require('assert');
const Spec = require('../core/spec');
const Recolor = require('../core/recolor');
const Render = require('../core/render');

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
const RAMP = ['#000000', '#808080', '#FFFFFF'];

console.log('=== 1. recolorImage ===');
test('每个不透明像素投到最近 ramp 色', () => {
    const im = img(2, 1, (x) => (x === 0 ? [10, 10, 10, 255] : [200, 200, 200, 255]));
    const out = Recolor.recolorImage(im, RAMP);
    assert.deepStrictEqual([...out.data.slice(0, 4)], [0, 0, 0, 255]);
    assert.deepStrictEqual([...out.data.slice(4, 8)], [255, 255, 255, 255]);
});
test('透明像素保持全透明', () => {
    const im = img(2, 1, (x) => (x === 0 ? null : [128, 128, 128, 255]));
    const out = Recolor.recolorImage(im, RAMP);
    assert.strictEqual(out.data[3], 0);
    assert.deepStrictEqual([...out.data.slice(4, 8)], [128, 128, 128, 255]);
});
test('alpha 原样保留', () => {
    const im = img(1, 1, () => [255, 255, 255, 128]);
    const out = Recolor.recolorImage(im, RAMP);
    assert.strictEqual(out.data[3], 128);
});
test('目标色板为空 → 报错', () => {
    assert.throws(() => Recolor.recolorImage(img(1, 1), []), /色板为空/);
});
test('bias>1 压暗：中间调落到更低级', () => {
    const im = img(3, 1, (x) => [x === 0 ? 0 : x === 1 ? 128 : 255, x === 0 ? 0 : x === 1 ? 128 : 255, x === 0 ? 0 : x === 1 ? 128 : 255, 255]);
    const flat = Recolor.recolorImage(im, RAMP);
    const dark = Recolor.recolorImage(im, RAMP, { bias: 4 });
    const avg = (buf) => (buf[4] + buf[5] + buf[6]) / 3;
    assert.deepStrictEqual([...flat.data.slice(4, 7)], [128, 128, 128]);
    assert.ok(avg(dark.data) < avg(flat.data), 'bias 后应更暗');
});

console.log('=== 2. recolorSpec ===');
const SPEC = Spec.validateSpec({
    schema: 1, canvas: [4, 4],
    palette: { '.': null, a: '#101010', b: '#E0E0E0' },
    rows: ['aaaa', 'abba', 'abba', '....'],
});
test('形状不变（透明遮罩一致）', () => {
    const out = Recolor.recolorSpec(SPEC, RAMP);
    assert.deepStrictEqual(out.canvas, [4, 4]);
    out.rows.forEach((r, y) => {
        for (let x = 0; x < 4; x++) assert.strictEqual(r[x] === '.', SPEC.rows[y][x] === '.');
    });
});
test('palette 变成 ramp 色（≤ 级数）', () => {
    const out = Recolor.recolorSpec(SPEC, RAMP);
    const hexes = Object.values(out.palette).filter(Boolean);
    assert.ok(hexes.length <= RAMP.length, JSON.stringify(hexes));
    assert.ok(hexes.includes('#000000') && hexes.includes('#FFFFFF'));
});
test('可复现：同样输入两次结果相同', () => {
    const a = Recolor.recolorSpec(SPEC, RAMP);
    const b = Recolor.recolorSpec(SPEC, RAMP);
    assert.deepStrictEqual(a.rows, b.rows);
});
test('单级 ramp → 全图同色', () => {
    const out = Recolor.recolorSpec(SPEC, ['#7F5AAF']);
    const used = new Set();
    out.rows.forEach((r) => [...r].forEach((ch) => { if (ch !== '.') used.add(ch); }));
    assert.strictEqual(used.size, 1);
});
test('半透明源 → 输出声明 translucent', () => {
    const s = Spec.validateSpec({
        schema: 1, canvas: [2, 1], alpha: 'translucent',
        palette: { '.': null, a: '#00000080' }, rows: ['aa'],
    });
    const out = Recolor.recolorSpec(s, RAMP);
    assert.strictEqual(out.alpha, 'translucent');
    assert.ok(Object.values(out.palette).some((h) => h && h.length === 9));
});
test('保留 target / source', () => {
    const s = Spec.validateSpec(Object.assign({}, SPEC, { target: { kind: 'item', name: 'x' }, source: { texture: 'minecraft:item/iron_ingot' } }));
    const out = Recolor.recolorSpec(s, RAMP);
    assert.deepStrictEqual(out.target, { kind: 'item', name: 'x' });
    assert.strictEqual(out.source.texture, 'minecraft:item/iron_ingot');
});
test('渲染结果与投影一致（像素来自 ramp）', () => {
    const out = Recolor.recolorSpec(SPEC, RAMP);
    const r = Render.render(out);
    for (let i = 0; i < r.data.length; i += 4) {
        if (r.data[i + 3] === 0) continue;
        const hex = '#' + [r.data[i], r.data[i + 1], r.data[i + 2]].map((v) => v.toString(16).padStart(2, '0')).join('').toUpperCase();
        assert.ok(RAMP.includes(hex), hex);
    }
});

console.log(`\n结果: ${passed} 通过, ${failed} 失败`);
if (failed) process.exit(1);
