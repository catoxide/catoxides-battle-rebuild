// instanceCatalog.test.js - 实例注册表快照（离线）测试
// 运行: node test/instanceCatalog.test.js
//
// 覆盖：方块引用解析/校验、按名查找、快照定位与新鲜度、真实例冒烟。
'use strict';

const fs = require('fs');
const os = require('os');
const path = require('path');
const C = require('../src/core/instanceCatalog');

const REPO = path.resolve(__dirname, '..', '..', '..');

let pass = 0, fail = 0;
function ok(name, cond, extra) {
    if (cond) { pass++; console.log('  ✓ ' + name); }
    else { fail++; console.log('  ✗ ' + name + (extra ? '  → ' + extra : '')); }
}

/** 合成一个最小快照（items/blocks 只放测试需要的） */
function mkCatalog(overrides = {}) {
    return {
        items: [
            { id: 'minecraft:stick', name: '木棍', group: 'vanilla', modId: 'minecraft', blockItem: false },
            { id: 'minecraft:oak_planks', name: '橡木木板', group: 'vanilla', modId: 'minecraft', blockItem: true },
            { id: 'quark:cobblestone_bricks', name: '圆石砖', group: 'mod', modId: 'quark', blockItem: true },
        ],
        blocks: [
            { id: 'minecraft:oak_stairs', name: '橡木楼梯', group: 'vanilla', modId: 'minecraft', properties: { facing: { type: 'enum', values: ['north', 'south', 'west', 'east'], default: 'north' }, half: { type: 'enum', values: ['top', 'bottom'], default: 'bottom' } } },
            { id: 'quark:cobblestone_bricks_stairs', name: '圆石砖楼梯', group: 'mod', modId: 'quark', properties: { facing: { type: 'enum', values: ['north', 'south', 'west', 'east'], default: 'north' }, half: { type: 'enum', values: ['top', 'bottom'], default: 'bottom' } } },
            ...(overrides.blocks || []),
        ],
        ...overrides,
    };
}

// ==================== A. 引用解析 ====================
console.log('=== A1. parseBlockRef ===');
{
    ok('无属性', JSON.stringify(C.parseBlockRef('minecraft:stone')) === '{"id":"minecraft:stone","props":null}');
    ok('缺命名空间补 minecraft', C.parseBlockRef('stone').id === 'minecraft:stone');
    ok('带属性', JSON.stringify(C.parseBlockRef('q:b_stairs[half=top,facing=west]').props) === '{"half":"top","facing":"west"}');
    ok('属性里多余空格', C.parseBlockRef('q:x[half = top]').props.half === 'top');
    ok('空串不抛', C.parseBlockRef('').id === 'minecraft:');
}

// ==================== B. 校验 ====================
console.log('=== B1. validateBlockRef ===');
{
    const cat = { blocks: new Map(mkCatalog().blocks.map((b) => [b.id, b])) };

    const good = C.validateBlockRef(cat, 'minecraft:oak_stairs[half=top,facing=west]');
    ok('合法状态 ok', good.ok === true && good.registered === true, JSON.stringify(good.errors));
    ok('返回中文名', good.name === '橡木楼梯');
    ok('省略属性也算合法（有默认值）', C.validateBlockRef(cat, 'minecraft:oak_stairs').ok === true);

    const unknown = C.validateBlockRef(cat, 'quark:not_installed');
    ok('未注册方块 → block-unknown', unknown.ok === false && unknown.errors[0].code === 'block-unknown', JSON.stringify(unknown.errors));

    const badProp = C.validateBlockRef(cat, 'minecraft:oak_stairs[axis=y]');
    ok('未知属性 → prop-unknown', badProp.errors.some((e) => e.code === 'prop-unknown' && e.prop === 'axis'), JSON.stringify(badProp.errors));

    const badVal = C.validateBlockRef(cat, 'minecraft:oak_stairs[half=middle]');
    ok('非法取值 → value-invalid 且列出合法值', badVal.errors.some((e) => e.code === 'value-invalid' && e.message.includes('top/bottom')), JSON.stringify(badVal.errors));

    ok('无快照（cat=null）不炸', C.validateBlockRef(null, 'a:b').ok === false);
}

// ==================== C. 查找 ====================
console.log('=== C1. searchItems（id / 中文名 / 上限）===');
{
    const cat = { items: new Map(mkCatalog().items.map((i) => [i.id, i])) };
    ok('按 id 子串', C.searchItems(cat, 'cobblestone').some((i) => i.id === 'quark:cobblestone_bricks'));
    ok('按中文名', C.searchItems(cat, '圆石').some((i) => i.id === 'quark:cobblestone_bricks'));
    ok('忽略大小写', C.searchItems(cat, 'STICK').some((i) => i.id === 'minecraft:stick'));
    ok('空查询 → 空', C.searchItems(cat, '   ').length === 0);
    ok('limit 生效', C.searchItems(cat, 'minecraft', 1).length === 1);
}

// ==================== D. 快照定位 / 新鲜度 ====================
console.log('=== D1. load（run/<side> 布局）===');
{
    const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'instcat-'));
    const inst = path.join(tmp, 'run', 'client');
    const cfg = path.join(inst, C.CATALOG_REL);
    fs.mkdirSync(path.dirname(cfg), { recursive: true });
    fs.mkdirSync(path.join(inst, 'mods'), { recursive: true });
    const snap = Object.assign(mkCatalog(), { formatVersion: 1, generatedAt: 'T', instance: { directory: inst } });
    fs.writeFileSync(cfg, JSON.stringify(snap));

    ok('findCatalog 找到 run/client', C.findCatalog(tmp) && C.findCatalog(tmp).instanceDir === inst);
    const fresh = C.load(tmp);
    ok('items/blocks 建索引', fresh && fresh.items.size === 3 && fresh.blocks.size === 2, fresh && fresh.items.size + '/' + fresh.blocks.size);
    ok('刚写的快照不 stale', fresh.stale === false, JSON.stringify(fresh.reasons));
    ok('stats 汇总', C.stats(fresh).items === 3 && C.stats(fresh).blocks === 2);

    const jar = path.join(inst, 'mods', 'new.jar');
    fs.writeFileSync(jar, 'x');
    const future = Date.now() + 60000;
    fs.utimesSync(jar, new Date(future), new Date(future));
    const stale = C.load(tmp);
    ok('jar 比快照新 → stale', stale.stale === true && stale.reasons.some((r) => r.includes('new.jar')), JSON.stringify(stale.reasons));

    snap.instance.directory = path.join(tmp, 'run', 'server');
    fs.writeFileSync(cfg, JSON.stringify(snap));
    fs.utimesSync(cfg, new Date(future + 60000), new Date(future + 60000));
    const wrong = C.load(tmp);
    ok('实例目录不一致 → stale', wrong.stale === true && wrong.reasons.some((r) => r.includes('server')), JSON.stringify(wrong.reasons));
    fs.rmSync(tmp, { recursive: true, force: true });
}

console.log('=== D2. 坏数据不炸 ===');
{
    const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'instcat-empty-'));
    ok('无快照 → null', C.load(tmp) === null);
    const cfg = path.join(tmp, 'run', 'client', C.CATALOG_REL);
    fs.mkdirSync(path.dirname(cfg), { recursive: true });
    fs.writeFileSync(cfg, '{ not json');
    ok('坏 JSON → null', C.load(tmp) === null);
    fs.writeFileSync(cfg, JSON.stringify({ items: [], blocks: [] }));
    ok('空快照可读', C.load(tmp) && C.load(tmp).items.size === 0);
    fs.rmSync(tmp, { recursive: true, force: true });
}

// ==================== E. 真实例冒烟 ====================
console.log('=== E1. 本机实例（无快照则跳过）===');
{
    const cat = C.get(REPO);
    if (!cat) {
        console.log('  - 跳过：本机 run/ 下没有 block-catalog.json');
    } else {
        ok('物品/方块数量合理', cat.items.size > 1000 && cat.blocks.size > 500, cat.items.size + '/' + cat.blocks.size);
        ok('名字已解析（非 id 回显）', [...cat.items.values()].some((i) => i.name !== i.id));
        const q = cat.blocks.get('quark:cobblestone_bricks_stairs');
        ok('快照里的 quark 方块带状态属性', !!q && Object.keys(q.properties).length > 0, q && JSON.stringify(Object.keys(q.properties)));
        if (q && q.missingMod) {
            const r = C.validateBlockRef(cat, 'quark:cobblestone_bricks_stairs[half=top,facing=west]');
            ok('快照里有、实例没装的方块 → mod-missing', r.ok === false && r.errors[0].code === 'mod-missing', JSON.stringify(r.errors));
        } else if (q) {
            const r = C.validateBlockRef(cat, 'quark:cobblestone_bricks_stairs[half=top,facing=west]');
            ok('真实状态校验通过', r.ok === true, JSON.stringify(r.errors));
        }
        ok('未装 mod 列表与快照一致（有则必须报出来）',
            Array.isArray(cat.missingMods) && (cat.missingMods.length === 0 || cat.reasons.some((x) => x.includes('没装'))),
            JSON.stringify(cat.missingMods));
        ok('按中文名能搜到', C.searchItems(cat, '圆石').length > 0);
        console.log('  · 实例: ' + cat.instanceDir + '  items=' + cat.items.size + ' blocks=' + cat.blocks.size
            + ' stale=' + cat.stale + (cat.stale ? '（' + cat.reasons.join('; ') + '）' : '')
            + (cat.missingMods && cat.missingMods.length ? ' 缺 mod=' + cat.missingMods.join(',') : ''));
    }
}

console.log('\n' + (fail === 0 ? 'PASS' : 'FAIL') + '  pass=' + pass + ' fail=' + fail);
process.exit(fail === 0 ? 0 : 1);
