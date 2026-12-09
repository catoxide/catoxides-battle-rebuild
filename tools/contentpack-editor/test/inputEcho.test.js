// inputEcho.test.js - 输入框悬浮延长条的几何计算
// 运行: node test/inputEcho.test.js
'use strict';

const E = require('../src/lib/inputEcho');

let pass = 0, fail = 0;
function ok(name, cond, extra) {
    if (cond) { pass++; console.log('  ✓ ' + name); }
    else { fail++; console.log('  ✗ ' + name + (extra ? '  → ' + extra : '')); }
}

const rect = (right, width = 160) => ({ left: right - width, right, top: 40, height: 26, width });

console.log('=== 1. 右侧空间充足：贴着输入框右边缘展开 ===');
{
    const r = E.computeEchoLayout(rect(100), 300, 1000);
    ok('显示', r.show === true);
    ok('左边缘 = 框右 + 间隙', r.left === 102, String(r.left));
    ok('宽度 = 内容 + padding', r.width === 316, String(r.width));
    ok('mode=right', r.mode === 'right');
    ok('高度/顶部跟输入框一致', r.top === 40 && r.height === 26);
}

console.log('=== 2. 右边不够：先压到屏幕内 ===');
{
    const r = E.computeEchoLayout(rect(900), 300, 1000);
    ok('仍显示', r.show === true);
    ok('宽度压到屏幕右边缘前', r.width === 90, String(r.width)); // 1000-8-902
    ok('mode=clamped', r.mode === 'clamped');
    ok('不越过视口', r.left + r.width <= 1000 - 8);
}

console.log('=== 3. 贴着右边：向左铺，保证能看尾部 ===');
{
    const r = E.computeEchoLayout(rect(980), 300, 1000);
    ok('仍显示', r.show === true);
    ok('mode=shifted', r.mode === 'shifted');
    ok('右边缘停在视口内', r.left + r.width <= 1000 - 8, String(r.left + r.width));
    ok('宽度回到可读值', r.width >= 60, String(r.width));
}

console.log('=== 4. 视口太窄：宁可不弹也不出屏 ===');
{
    const r = E.computeEchoLayout(rect(60), 300, 70);
    ok('隐藏', r.show === false && r.mode === 'hidden', JSON.stringify(r));
}

console.log('=== 5. 内容很窄 / 自定义参数 ===');
{
    const r = E.computeEchoLayout(rect(100), 10, 1000);
    ok('最小宽度兜底（内容 10 + padding 仍不足 → 60）', r.width === 60, String(r.width));
    const r2 = E.computeEchoLayout(rect(100), 300, 1000, { minWidth: 200 });
    ok('自定义 minWidth', r2.width === 316);
    const r3 = E.computeEchoLayout(rect(950), 300, 1000, { margin: 0 });
    ok('自定义 margin', r3.left + r3.width <= 1000, String(r3.left + r3.width));
}

console.log('=== 6. 顶部/高度原样透传（悬浮位置对齐输入框）===');
{
    const r = E.computeEchoLayout({ left: 10, right: 210, top: 123, height: 30, width: 200 }, 400, 1000);
    ok('top/height 透传', r.top === 123 && r.height === 30);
}

console.log('\n' + (fail === 0 ? 'PASS' : 'FAIL') + '  pass=' + pass + ' fail=' + fail);
process.exit(fail === 0 ? 0 : 1);
