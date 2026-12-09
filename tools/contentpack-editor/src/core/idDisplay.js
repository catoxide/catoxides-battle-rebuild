// idDisplay.js - 长 id 的显示格式化（浏览器 + Node 共用）
//
// 问题（2026-12-07 用户反馈）：内容包/物品的 id 是 `命名空间:路径`，命名空间动辄
// `catoxidesbattlerebuild`、`tech_tree_pack` 这种十几二十个字符，列表行宽有限时
// **尾部（真正区分物品的路径）先被挤掉**，看起来"后面啥都看不见"。
//
// 通用解法：命名空间只截短它自己，路径永不截断；整串再统一用 CSS ellipsis 兜底。
//   formatId('catoxidesbattlerebuild:very_long_item')  →  'catoxides…:very_long_item'
//   formatId('tech_tree_pack:node')                    →  'tech_tree…:node'
// 完整 id 由调用方放进 title（悬停可看），不丢信息。
'use strict';

/**
 * 截短命名空间：保留前 max-1 个字符 + '…'
 * @param {string} ns
 * @param {number} max 最大显示宽度（含省略号），默认 10
 */
function shortNs(ns, max = 10) {
    const s = String(ns || '');
    if (!max || max < 2 || s.length <= max) return s;
    return s.slice(0, max - 1) + '…';
}

/**
 * 格式化 `ns:path`：命名空间截短、路径原样保留。
 * 不是 `ns:path` 形态（没有冒号）时按路径处理，不改动。
 * @param {string} id
 * @param {number} [maxNs=10]
 */
function formatId(id, maxNs = 10) {
    const s = String(id || '');
    const i = s.indexOf(':');
    if (i <= 0) return s;
    return shortNs(s.slice(0, i), maxNs) + ':' + s.slice(i + 1);
}

/**
 * 中间省略（用于路径本身就很长的场合：保留头尾、丢中间）。
 * @param {string} s
 * @param {number} max 最大长度（含省略号）
 */
function middleEllipsis(s, max = 32) {
    const str = String(s || '');
    if (!max || max < 5 || str.length <= max) return str;
    const keep = max - 1;              // 省略号占 1 个字符
    const head = Math.ceil(keep / 2);
    const tail = keep - head;
    return str.slice(0, head) + '…' + str.slice(str.length - tail);
}

/** 列表项用：显示串 + 完整 id（给 title） */
function forList(id, maxNs = 10) {
    const full = String(id || '');
    return { text: formatId(full, maxNs), title: full };
}

const IdDisplay = { shortNs, formatId, middleEllipsis, forList };

if (typeof module === 'object' && module.exports) module.exports = IdDisplay;
if (typeof self !== 'undefined') self.IdDisplay = IdDisplay;
if (typeof window !== 'undefined') window.IdDisplay = IdDisplay;
