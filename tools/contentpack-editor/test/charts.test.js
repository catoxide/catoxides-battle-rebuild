// charts.test.js - 纯 SVG 图表：饼图 / 横竖条形（无第三方库、文本转义）
const assert = require('assert');

const CH = require('../src/core/charts');

let passed = 0, failed = 0;
function test(name, fn) {
    try { fn(); passed++; console.log(`  ✓ ${name}`); }
    catch (e) { failed++; console.log(`  ✗ ${name}\n    ${e.message}`); }
}

const slices = [
    { label: 'a', value: 50 },
    { label: 'b', value: 30 },
    { label: 'c', value: 20 },
];

console.log('=== 1. 饼图 ===');

test('三个扇区 → 三个 path，含极坐标坐标', () => {
    const svg = CH.pieChart(slices, { size: 200 });
    assert.ok(svg.startsWith('<svg'));
    assert.strictEqual((svg.match(/<path /g) || []).length, 3);
    assert.ok(!/NaN|Infinity/.test(svg), 'SVG 里出现了 NaN/Infinity');
});

test('单一扇区画整圆（不画退化 path）', () => {
    const svg = CH.pieChart([{ label: 'all', value: 1 }]);
    assert.ok(/<circle /.test(svg));
    assert.ok(!/<path /.test(svg));
});

test('空数据 / 全 0 数据 → 占位图，不抛异常', () => {
    for (const input of [[], [{ label: 'x', value: 0 }], null]) {
        const svg = CH.pieChart(input, { emptyLabel: '无数据' });
        assert.ok(svg.includes('stroke-dasharray'));
        assert.ok(svg.includes('无数据'));
    }
});

test('标签里的 < & " 被 XML 转义', () => {
    const svg = CH.pieChart([{ label: '<script>&"', value: 1 }]);
    assert.ok(!svg.includes('<script>'));
    assert.ok(svg.includes('&lt;script&gt;'));
});

console.log('=== 2. 条形图 ===');

test('横向：每项一个 rect，宽度随 value 比例', () => {
    const svg = CH.barChart(slices, { orientation: 'horizontal', width: 400 });
    assert.strictEqual((svg.match(/<rect /g) || []).length, 3);
    assert.ok(svg.includes('bar chart'));
    // 50 的条应比 20 的条宽
    const widths = [...svg.matchAll(/<rect x="[^"]+" y="[^"]+" width="([\d.]+)"/g)].map((m) => Number(m[1]));
    assert.strictEqual(widths.length, 3);
    assert.ok(widths[0] > widths[2]);
});

test('竖向：每项一个 rect + 旋转标签', () => {
    const svg = CH.barChart(slices, { orientation: 'vertical', width: 600, height: 200 });
    assert.strictEqual((svg.match(/<rect /g) || []).length, 3);
    assert.ok(svg.includes('rotate(-35)'));
});

test('value 为负 / NaN 的项被丢弃，不会画 NaN', () => {
    const svg = CH.barChart([
        { label: 'ok', value: 5 },
        { label: 'neg', value: -3 },
        { label: 'nan', value: NaN },
    ]);
    assert.strictEqual((svg.match(/<rect /g) || []).length, 1);
    assert.ok(!/NaN/.test(svg));
});

test('自定义 formatValue 用于数值文本', () => {
    const svg = CH.barChart([{ label: 'a', value: 33.3333 }], { formatValue: (v) => v.toFixed(2) + '%' });
    assert.ok(svg.includes('33.33%'));
});

test('长标签被截断并加省略号', () => {
    assert.strictEqual(CH.trimLabel('abcdefghijklmnopqrstuvwxyz', 10), 'abcdefghi…');
    assert.ok(CH.barChart([{ label: 'a'.repeat(60), value: 1 }]).includes('…'));
});

console.log(`\n${passed} passed, ${failed} failed`);
if (failed > 0) process.exit(1);
