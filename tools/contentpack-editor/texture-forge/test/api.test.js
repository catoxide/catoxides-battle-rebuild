// api.test.js - texture-forge 命令端到端（editorApi 同一代码路径；临时目录，无 jar 依赖）
const assert = require('assert');
const fs = require('fs');
const os = require('os');
const path = require('path');
const editorApi = require('../../src/core/editorApi');
const PNG = require('../../texture-editor/core/png.js');

let passed = 0, failed = 0;
const tests = [];
function test(name, fn) { tests.push({ name, fn }); }

const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'tf-api-'));
const root = path.join(tmp, 'proj');
const packsSourceDir = path.join(root, 'contentpacks-source');
const packDir = path.join(packsSourceDir, 'demo-pack');
fs.mkdirSync(path.join(packDir, 'assets'), { recursive: true });
fs.mkdirSync(path.join(root, 'contentpacks'), { recursive: true });
const ctx = { root, packsSourceDir, packsOutDir: path.join(root, 'contentpacks') };

const SPEC = {
    schema: 1,
    canvas: [4, 4],
    palette: { '.': null, '0': '#101010', '1': '#F0F0F0' },
    rows: ['0000', '0110', '0110', '0000'],
    target: { namespace: 'demo', kind: 'item', name: 'widget' },
};
const invoke = (cmd, args) => editorApi.invoke(cmd, args, ctx);

test('texture.validate：内联 spec 通过', async () => {
    const r = await invoke('texture.validate', { spec: SPEC });
    assert.ok(r.ok, r.error);
    assert.strictEqual(r.data.valid, true);
    assert.deepStrictEqual(r.data.canvas, [4, 4]);
});
test('texture.validate：越界行报错且带坐标', async () => {
    const bad = JSON.parse(JSON.stringify(SPEC));
    bad.rows[2] = '01x0';
    const r = await invoke('texture.validate', { spec: bad });
    assert.strictEqual(r.ok, false);
    assert.ok(/rows\[2\]\[2\]/.test(r.error), r.error);
});
test('texture.report：返回体检指标', async () => {
    const r = await invoke('texture.report', { spec: SPEC });
    assert.ok(r.ok, r.error);
    assert.deepStrictEqual(r.data.bbox, [0, 0, 3, 3]);
    assert.ok(Array.isArray(r.data.issues));
});
test('texture.render：内联 spec 必须给 out', async () => {
    const r = await invoke('texture.render', { spec: SPEC });
    assert.strictEqual(r.ok, false);
    assert.ok(/out/.test(r.error));
});
test('texture.render：写 PNG 且像素正确', async () => {
    const r = await invoke('texture.render', { spec: SPEC, out: 'out/widget.png' });
    assert.ok(r.ok, r.error);
    assert.ok(fs.existsSync(r.data.file));
    const img = PNG.decode(fs.readFileSync(r.data.file));
    assert.strictEqual(img.width, 4);
    assert.deepStrictEqual([...img.data.slice(0, 4)], [0x10, 0x10, 0x10, 255]);
    assert.deepStrictEqual([...img.data.slice(20, 24)], [0xF0, 0xF0, 0xF0, 255]); // 第二行第二列 = '1'
});
test('texture.write：落进包 assets/<ns>/textures/item/<name>.png', async () => {
    const r = await invoke('texture.write', { pack: 'demo-pack', spec: SPEC });
    assert.ok(r.ok, r.error);
    assert.strictEqual(r.data.rel, 'assets/demo/textures/item/widget.png');
    assert.ok(fs.existsSync(r.data.abs));
    assert.strictEqual(r.data.target.kind, 'item');
});
test('texture.import：PNG → spec 无损', async () => {
    const png = path.join(packDir, 'assets/demo/textures/item/widget.png');
    const r = await invoke('texture.import', { file: png, out: 'out/widget.spec.json' });
    assert.ok(r.ok, r.error);
    assert.strictEqual(r.data.lossless, true);
    assert.strictEqual(r.data.colors, 2);
    assert.deepStrictEqual(r.data.spec.rows, SPEC.rows);
    assert.ok(fs.existsSync(path.join(root, 'out/widget.spec.json')));
});
test('texture.palette：从文件抽色板', async () => {
    const png = path.join(packDir, 'assets/demo/textures/item/widget.png');
    const r = await invoke('texture.palette', { ref: png });
    assert.ok(r.ok, r.error);
    assert.strictEqual(r.data.distinct, 2);
    const hexes = r.data.entries.map((e) => e.hex);
    assert.ok(hexes.includes('#101010') && hexes.includes('#F0F0F0'), JSON.stringify(hexes));
});
test('texture.palette：按包内 ns:path 解析（--pack）', async () => {
    const r = await invoke('texture.palette', { ref: 'demo:item/widget', pack: 'demo-pack' });
    assert.ok(r.ok, r.error);
    assert.strictEqual(r.data.source, 'pack');
});
test('texture.list：包内 spec 清单', async () => {
    fs.mkdirSync(path.join(packDir, 'textures'), { recursive: true });
    fs.writeFileSync(path.join(packDir, 'textures', 'widget.json'), JSON.stringify(SPEC, null, 2));
    const r = await invoke('texture.list', { pack: 'demo-pack' });
    assert.ok(r.ok, r.error);
    assert.strictEqual(r.data.length, 1);
    assert.strictEqual(r.data[0].ok, true);
    assert.deepStrictEqual(r.data[0].canvas, [4, 4]);
});
test('texture.render：相对 spec 文件 → 默认输出同目录同名 .png', async () => {
    const file = path.join(packDir, 'textures', 'widget.json');
    const r = await invoke('texture.render', { file: path.relative(root, file) });
    assert.ok(r.ok, r.error);
    assert.ok(fs.existsSync(path.join(packDir, 'textures', 'widget.png')));
});
test('texture.write：kind 非法 → 响亮失败', async () => {
    const r = await invoke('texture.write', { pack: 'demo-pack', spec: SPEC, kind: 'entity' });
    assert.strictEqual(r.ok, false);
    assert.ok(/kind/.test(r.error), r.error);
});
test('texture.write：包名带路径分隔符 → 拒绝', async () => {
    const r = await invoke('texture.write', { pack: '../evil', spec: SPEC });
    assert.strictEqual(r.ok, false);
    assert.ok(/包名非法|包路径越界/.test(r.error), r.error);
});

// ---------- preview / recolor / palette --from ----------
const solidPng = (file, hex) => {
    const h = hex.replace('#', '');
    const c = [parseInt(h.slice(0, 2), 16), parseInt(h.slice(2, 4), 16), parseInt(h.slice(4, 6), 16), 255];
    const W = 4, H = 4, data = Buffer.alloc(W * H * 4);
    for (let i = 0; i < W * H; i++) data.set(c, i * 4);
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, PNG.encode(W, H, data));
    return file;
};

test('texture.preview：放大 PNG（scale）+ ascii', async () => {
    const r = await invoke('texture.preview', { spec: SPEC, out: 'out/widget.preview.png', scale: 4, mode: 'both' });
    assert.ok(r.ok, r.error);
    const img = PNG.decode(fs.readFileSync(r.data.file));
    assert.strictEqual(img.width, SPEC.canvas[0] * 4);
    assert.strictEqual(img.height, SPEC.canvas[1] * 4);
    assert.strictEqual(r.data.ascii.length, SPEC.canvas[1]);
    assert.strictEqual(r.data.ascii[0].length, SPEC.canvas[0]);
});
test('texture.report --ascii：附带字符矩阵', async () => {
    const r = await invoke('texture.report', { spec: SPEC, ascii: true });
    assert.ok(r.ok, r.error);
    assert.deepStrictEqual(r.data.ascii.length, SPEC.canvas[1]);
});

test('texture.recolor：形状不变、颜色投到 from 的 ramp', async () => {
    const deep = solidPng(path.join(root, 'out', 'ref_deep.png'), '#2B1B3D');
    const light = solidPng(path.join(root, 'out', 'ref_light.png'), '#D9C2FF');
    const src = path.join(root, 'out', 'recolor_src.json');
    fs.writeFileSync(src, JSON.stringify(SPEC));
    const r = await invoke('texture.recolor', { file: src, from: [deep, light], levels: 2, out: 'out/recolored.json' });
    assert.ok(r.ok, r.error);
    assert.strictEqual(r.data.levels, 2);
    assert.deepStrictEqual(r.data.spec.canvas, SPEC.canvas);
    // 透明遮罩不变
    r.data.spec.rows.forEach((row, y) => {
        for (let x = 0; x < row.length; x++) assert.strictEqual(row[x] === '.', SPEC.rows[y][x] === '.');
    });
    // 只出现 ramp 里的颜色
    const allowed = new Set(['#2B1B3D', '#D9C2FF']);
    for (const hex of Object.values(r.data.spec.palette)) if (hex) assert.ok(allowed.has(hex), hex);
    assert.ok(fs.existsSync(path.join(root, 'out/recolored.json')));
});

test('texture.palette：--from 多来源 + --levels + --gaps', async () => {
    const deep = path.join(root, 'out', 'ref_deep.png');
    const light = path.join(root, 'out', 'ref_light.png');
    const r = await invoke('texture.palette', { from: [deep, light], levels: 2, gaps: true });
    assert.ok(r.ok, r.error);
    assert.strictEqual(r.data.entries.length, 2);
    assert.strictEqual(r.data.refs.length, 2);
    assert.ok(r.data.gaps && r.data.gaps.count === 2);
    assert.deepStrictEqual(r.data.entries.map((e) => e.hex).sort(), ['#2B1B3D', '#D9C2FF']);
});

(async () => {
    for (const t of tests) {
        try { await t.fn(); passed++; console.log('  ✓ ' + t.name); }
        catch (e) { failed++; console.log('  ✗ ' + t.name + '\n    ' + e.message); }
    }
    try { fs.rmSync(tmp, { recursive: true, force: true }); } catch { /* 忽略 */ }
    console.log(`\n结果: ${passed} 通过, ${failed} 失败`);
    process.exit(failed ? 1 : 0);
})();
