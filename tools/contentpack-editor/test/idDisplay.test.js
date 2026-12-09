// idDisplay.test.js - 长 id 显示格式化
// 运行: node test/idDisplay.test.js
'use strict';

const D = require('../src/core/idDisplay');

let pass = 0, fail = 0;
function ok(name, cond, extra) {
    if (cond) { pass++; console.log('  ✓ ' + name); }
    else { fail++; console.log('  ✗ ' + name + (extra ? '  → ' + extra : '')); }
}

console.log('=== 1. 命名空间截短，路径原样 ===');
{
    ok('长命名空间截短', D.formatId('catoxidesbattlerebuild:my_item') === 'catoxides…:my_item', D.formatId('catoxidesbattlerebuild:my_item'));
    ok('路径不受影响', D.formatId('catoxidesbattlerebuild:very_long_item_name_with_detail') === 'catoxides…:very_long_item_name_with_detail');
    ok('短命名空间不动', D.formatId('minecraft:stone') === 'minecraft:stone');
    ok('恰好等于上限不动', D.formatId('1234567890:x', 10) === '1234567890:x');
    ok('没有冒号原样返回', D.formatId('just_a_path') === 'just_a_path');
    ok('空串安全', D.formatId('') === '' && D.formatId(null) === '');
    ok('自定义上限', D.formatId('abcdefghij:x', 5) === 'abcd…:x', D.formatId('abcdefghij:x', 5));
}

console.log('=== 2. middleEllipsis（路径本身超长时）===');
{
    ok('超长中间省略、保留头尾', D.middleEllipsis('abcdefghijklmnop', 10) === 'abcde…mnop', D.middleEllipsis('abcdefghijklmnop', 10));
    ok('不超长原样', D.middleEllipsis('short', 10) === 'short');
    ok('上限过小原样（不产生怪串）', D.middleEllipsis('abcdef', 3) === 'abcdef');
}

console.log('=== 3. forList（列表项：显示串 + 完整 title）===');
{
    const r = D.forList('catoxidesbattlerebuild:my_item');
    ok('text 已截短', r.text === 'catoxides…:my_item', r.text);
    ok('title 是完整 id', r.title === 'catoxidesbattlerebuild:my_item');
}

console.log('=== 4. shortNs 边界 ===');
{
    ok('max<=1 不动', D.shortNs('abcdef', 1) === 'abcdef');
    ok('正好 max 长不动', D.shortNs('abcd', 4) === 'abcd');
    ok('超一字符截', D.shortNs('abcde', 4) === 'abc…');
}

console.log('\n' + (fail === 0 ? 'PASS' : 'FAIL') + '  pass=' + pass + ' fail=' + fail);
process.exit(fail === 0 ? 0 : 1);
