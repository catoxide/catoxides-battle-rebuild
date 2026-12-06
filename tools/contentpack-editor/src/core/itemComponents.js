// itemComponents.js - 物品「数据组件」（DataComponents，1.20.5+ 取代旧 Item NBT）的读写/预览
//
// 1.21.1 的掉落表里，给物品加 NBT 的旧写法 minecraft:set_nbt 已经在 1.20.5 移除；
// 现在用这些函数写组件：
//   minecraft:set_components       { components: { "minecraft:custom_name": {...}, ... } }
//   minecraft:set_name             { name: <文本组件> }
//   minecraft:set_lore             { lore: [<文本组件>, ...] }
//   minecraft:set_custom_data      { tag: {...} }        → minecraft:custom_data
// 本模块把它们统一读成「组件表」，并提供：
//   - previewStack(entry)        物品栏预览（名称/颜色/描述/附魔/数量/徽标）
//   - setComponent(entry,id,v)   写回正确的函数（能走专用函数的走专用函数）
//   - migrateLegacyNbt(entry)    set_nbt → components（旧包迁移）
//   - validateComponent / parseComponentInput / sampleFor / COMPONENT_LIBRARY
//
// 条目对象 = 含 functions 数组的对象（与掉落表 JSON 的 entry 同形）。
// 浏览器挂 window.ItemComponents；node 侧 module.exports。

'use strict';

// 同上：经典 <script> 下必须用 IIFE 隔离顶层声明，否则与其它模块撞名。
(function () {

function isObj(v) { return v !== null && typeof v === 'object' && !Array.isArray(v); }

const MC_COLORS = {
    black: '#000000', dark_blue: '#0000aa', dark_green: '#00aa00', dark_aqua: '#00aaaa',
    dark_red: '#aa0000', dark_purple: '#aa00aa', gold: '#ffaa00', gray: '#aaaaaa',
    dark_gray: '#555555', blue: '#5555ff', green: '#55ff55', aqua: '#55ffff',
    red: '#ff5555', light_purple: '#ff55ff', yellow: '#ffff55', white: '#ffffff',
};

// 常用组件清单。kind 决定「添加时给什么默认值」与输入解析方式，不做完整 schema 校验
// （组件的字段在各小版本间会变，编辑器只保证 JSON 合法、不替用户猜版本）。
const COMPONENT_LIBRARY = [
    { id: 'minecraft:custom_name', kind: 'text', label: { zh: '自定义名称', en: 'Custom name' }, sample: { text: '示例名称', color: 'gold', italic: false } },
    { id: 'minecraft:item_name', kind: 'text', label: { zh: '物品名称（不含样式）', en: 'Item name' }, sample: { text: '示例名称' } },
    { id: 'minecraft:lore', kind: 'lore', label: { zh: '描述（每行一条）', en: 'Lore' }, sample: [{ text: '第一行说明', color: 'gray', italic: false }] },
    { id: 'minecraft:enchantments', kind: 'object', label: { zh: '附魔', en: 'Enchantments' }, sample: { levels: { 'minecraft:sharpness': 3 } } },
    { id: 'minecraft:stored_enchantments', kind: 'object', label: { zh: '储存的附魔（附魔书）', en: 'Stored enchantments' }, sample: { levels: { 'minecraft:sharpness': 3 } } },
    { id: 'minecraft:unbreakable', kind: 'object', label: { zh: '无法破坏', en: 'Unbreakable' }, sample: { show_in_tooltip: true } },
    { id: 'minecraft:damage', kind: 'number', label: { zh: '已损耐久', en: 'Damage' }, sample: 10 },
    { id: 'minecraft:max_damage', kind: 'number', label: { zh: '最大耐久', en: 'Max damage' }, sample: 250 },
    { id: 'minecraft:max_stack_size', kind: 'number', label: { zh: '最大堆叠', en: 'Max stack size' }, sample: 16 },
    { id: 'minecraft:rarity', kind: 'enum', label: { zh: '稀有度', en: 'Rarity' }, values: ['common', 'uncommon', 'rare', 'epic'], sample: 'rare' },
    { id: 'minecraft:custom_data', kind: 'object', label: { zh: '自定义数据', en: 'Custom data' }, sample: { tag: 'value' } },
    { id: 'minecraft:custom_model_data', kind: 'number', label: { zh: '自定义模型数据（1.21.1 为整数）', en: 'Custom model data (int in 1.21.1)' }, sample: 1 },
    { id: 'minecraft:repair_cost', kind: 'number', label: { zh: '修复惩罚', en: 'Repair cost' }, sample: 1 },
    { id: 'minecraft:hide_tooltip', kind: 'object', label: { zh: '隐藏工具提示', en: 'Hide tooltip' }, sample: {} },
    { id: 'minecraft:enchantment_glint_override', kind: 'boolean', label: { zh: '附魔光效覆盖', en: 'Enchantment glint override' }, sample: true },
    { id: 'minecraft:dyed_color', kind: 'number', label: { zh: '染色（RGB 整数）', en: 'Dyed color (RGB int)' }, sample: 16711680 },
    { id: 'minecraft:potion_contents', kind: 'object', label: { zh: '药水内容', en: 'Potion contents' }, sample: { potion: 'minecraft:swiftness' } },
    { id: 'minecraft:food', kind: 'object', label: { zh: '食物属性', en: 'Food' }, sample: { nutrition: 4, saturation: 0.3 } },
    { id: 'minecraft:tool', kind: 'object', label: { zh: '工具属性', en: 'Tool' }, sample: { damage_per_block: 1, rules: [] } },
    { id: 'minecraft:attribute_modifiers', kind: 'object', label: { zh: '属性修饰符', en: 'Attribute modifiers' }, sample: { modifiers: [], show_in_tooltip: true } },
    { id: 'minecraft:container', kind: 'array', label: { zh: '容器内容', en: 'Container' }, sample: [] },
    { id: 'minecraft:trim', kind: 'object', label: { zh: '盔甲纹饰', en: 'Trim' }, sample: { material: 'minecraft:gold', pattern: 'minecraft:sentry' } },
    { id: 'minecraft:banner_patterns', kind: 'array', label: { zh: '旗帜图案', en: 'Banner patterns' }, sample: [] },
    { id: 'minecraft:fireworks', kind: 'object', label: { zh: '烟花', en: 'Fireworks' }, sample: { flight_duration: 1, explosions: [] } },
    { id: 'minecraft:profile', kind: 'object', label: { zh: '玩家头颅档案', en: 'Profile' }, sample: { name: 'Steve' } },
    { id: 'minecraft:note_block_sound', kind: 'string', label: { zh: '头颅音符盒音色', en: 'Note block sound' }, sample: 'minecraft:block.note_block.harp' },
];

function libraryEntry(id) { return COMPONENT_LIBRARY.find((c) => c.id === id) || null; }

function sampleFor(id) {
    const def = libraryEntry(id);
    return def ? JSON.parse(JSON.stringify(def.sample)) : {};
}

function labelFor(id, lang) {
    const def = libraryEntry(id);
    if (!def) return id;
    const l = def.label || {};
    return (lang === 'en' ? l.en : l.zh) || id;
}

// ---------- 文本组件 ----------

/** 文本组件 → 纯文本（兼容 {"text"} / {"translate"} / {"extra"} / JSON 字符串） */
function textOf(v) {
    if (v === undefined || v === null) return '';
    if (typeof v === 'string') {
        const s = v.trim();
        if ((s.startsWith('{') && s.endsWith('}')) || (s.startsWith('[') && s.endsWith(']')) || (s.startsWith('"') && s.endsWith('"'))) {
            try { return textOf(JSON.parse(s)); } catch { /* 当普通字符串 */ }
        }
        return v;
    }
    if (Array.isArray(v)) return v.map(textOf).join('');
    if (typeof v === 'object') {
        let s = '';
        if (typeof v.text === 'string') s += v.text;
        else if (typeof v.translate === 'string') s += v.translate;
        else if (typeof v.fallback === 'string') s += v.fallback;
        if (Array.isArray(v.extra)) s += v.extra.map(textOf).join('');
        return s;
    }
    return String(v);
}

function colorOf(v) {
    if (!isObj(v) || typeof v.color !== 'string') return null;
    const c = v.color.toLowerCase();
    if (MC_COLORS[c]) return MC_COLORS[c];
    if (/^#[0-9a-f]{6}$/.test(c)) return c;
    return null;
}

function italicOf(v) { return isObj(v) && v.italic === true; }

/** lore → 每行纯文本（兼容 1.21.1 的「一行一个组件」与 1.21.5 的「一行一个组件数组」） */
function loreLines(v) {
    if (!Array.isArray(v)) return v === undefined || v === null ? [] : [textOf(v)];
    return v.map((line) => (Array.isArray(line) ? line.map(textOf).join('') : textOf(line))).filter((s) => s !== '');
}

function parseEnchantments(v) {
    if (!isObj(v)) return [];
    let src = v.levels !== undefined ? v.levels : v;
    if (Array.isArray(src)) {
        return src
            .filter((e) => isObj(e) && typeof e.id === 'string')
            .map((e) => ({ id: e.id, level: Number(e.level || e.lvl || 1) }));
    }
    if (!isObj(src)) return [];
    return Object.entries(src)
        .filter(([, lv]) => Number.isFinite(Number(lv)))
        .map(([id, lv]) => ({ id, level: Number(lv) }));
}

function roman(n) {
    const table = [[10, 'X'], [9, 'IX'], [5, 'V'], [4, 'IV'], [1, 'I']];
    let out = '';
    for (const [v, s] of table) while (n >= v) { out += s; n -= v; }
    return out;
}

function prettyName(id) {
    const s = String(id || '').replace(/^.*:/, '').replace(/[_-]+/g, ' ');
    return s.replace(/\b\w/g, (c) => c.toUpperCase());
}

// ---------- 读组件 ----------

/**
 * 把条目上的函数整理成组件表（后写的覆盖先写的，与游戏执行顺序一致）。
 * @returns {{components: Array<{id,value,via,source}>, legacyNbt: boolean, notes: Array}}
 */
function readComponents(entry) {
    const fns = Array.isArray(entry && entry.functions) ? entry.functions : [];
    const map = new Map();
    const notes = [];
    let legacyNbt = false;
    for (const fn of fns) {
        if (!isObj(fn)) continue;
        if (fn.function === 'minecraft:set_components' && isObj(fn.components)) {
            for (const [id, value] of Object.entries(fn.components)) {
                map.set(id, { id, value, via: 'set_components', source: 'minecraft:set_components' });
            }
        } else if (fn.function === 'minecraft:set_name') {
            if (fn.name !== undefined) {
                map.set('minecraft:custom_name', { id: 'minecraft:custom_name', value: fn.name, via: 'set_name', source: 'minecraft:set_name' });
            }
        } else if (fn.function === 'minecraft:set_lore') {
            if (fn.lore !== undefined) {
                map.set('minecraft:lore', { id: 'minecraft:lore', value: fn.lore, via: 'set_lore', source: 'minecraft:set_lore' });
            }
        } else if (fn.function === 'minecraft:set_custom_data') {
            if (fn.tag !== undefined) {
                map.set('minecraft:custom_data', { id: 'minecraft:custom_data', value: fn.tag, via: 'set_custom_data', source: 'minecraft:set_custom_data' });
            }
        } else if (fn.function === 'minecraft:set_nbt') {
            legacyNbt = true;
            notes.push({ level: 'warn', code: 'legacy-nbt', message: '检测到 1.20.5 前的 minecraft:set_nbt：1.21.1 已改用数据组件，可一键转换' });
        } else if (fn.function === 'minecraft:copy_components') {
            notes.push({ level: 'info', code: 'copy-components', message: 'copy_components 在运行期从别的物品复制组件，这里不展开' });
        }
    }
    return { components: [...map.values()], legacyNbt, notes };
}

function getComponent(entry, id) {
    return readComponents(entry).components.find((c) => c.id === id) || null;
}

// ---------- 写组件 ----------

function ensureFunctions(entry) {
    if (!Array.isArray(entry.functions)) entry.functions = [];
    return entry.functions;
}

function removeFunction(entry, fn) {
    const fns = ensureFunctions(entry);
    const i = fns.indexOf(fn);
    if (i >= 0) fns.splice(i, 1);
}

function findSetComponents(entry, create) {
    const fns = ensureFunctions(entry);
    let fn = fns.find((f) => isObj(f) && f.function === 'minecraft:set_components');
    if (!fn && create) {
        fn = { function: 'minecraft:set_components', components: {} };
        fns.push(fn);
    }
    return fn || null;
}

function removeFromSetComponents(entry, id) {
    const fn = findSetComponents(entry, false);
    if (!fn || !isObj(fn.components)) return;
    delete fn.components[id];
    if (Object.keys(fn.components).length === 0) removeFunction(entry, fn);
}

/** 写专用函数（set_name / set_lore / set_custom_data）；value === undefined = 删除该函数 */
function setManaged(entry, fnName, field, value) {
    const fns = ensureFunctions(entry);
    let fn = fns.find((f) => isObj(f) && f.function === fnName);
    if (value === undefined) {
        if (fn) removeFunction(entry, fn);
        return null;
    }
    if (!fn) {
        fn = { function: fnName };
        fns.push(fn);
    }
    fn[field] = value;
    return fn;
}

/**
 * 设置/删除一个组件。custom_name / lore / custom_data 会写进对应专用函数
 * （set_name / set_lore / set_custom_data），其余写 set_components。
 * @returns {Object|null} 被写入的 function 对象；删除时 null
 */
function setComponent(entry, id, value) {
    if (!isObj(entry)) throw new Error('条目不是对象');
    ensureFunctions(entry);
    if (id === 'minecraft:custom_name') {
        removeFromSetComponents(entry, id);
        return setManaged(entry, 'minecraft:set_name', 'name', value);
    }
    if (id === 'minecraft:lore') {
        removeFromSetComponents(entry, id);
        return setManaged(entry, 'minecraft:set_lore', 'lore', value);
    }
    if (id === 'minecraft:custom_data') {
        removeFromSetComponents(entry, id);
        return setManaged(entry, 'minecraft:set_custom_data', 'tag', value);
    }
    const fn = findSetComponents(entry, value !== undefined);
    if (!fn) return null;
    if (!isObj(fn.components)) fn.components = {};
    if (value === undefined) {
        delete fn.components[id];
        if (Object.keys(fn.components).length === 0) removeFunction(entry, fn);
        return null;
    }
    fn.components[id] = value;
    return fn;
}

function componentObject(entry) {
    const out = {};
    for (const c of readComponents(entry).components) out[c.id] = c.value;
    return out;
}

// ---------- 旧 NBT 迁移 ----------

function parseMaybeJson(v) {
    if (typeof v !== 'string') return v;
    const s = v.trim();
    if ((s.startsWith('{') && s.endsWith('}')) || (s.startsWith('[') && s.endsWith(']')) || (s.startsWith('"') && s.endsWith('"'))) {
        try { return JSON.parse(s); } catch { return v; }
    }
    return v;
}

/** 把旧 set_nbt 的 tag 映射成 1.21.1 组件 */
function legacyTagToComponents(tag) {
    const comps = {};
    const custom = {};
    const rest = isObj(tag) ? { ...tag } : {};
    const display = isObj(rest.display) ? rest.display : null;
    if (display) {
        delete rest.display;
        if (display.Name !== undefined) comps['minecraft:custom_name'] = parseMaybeJson(display.Name);
        if (display.Lore !== undefined) {
            const lore = Array.isArray(display.Lore) ? display.Lore.map(parseMaybeJson) : [parseMaybeJson(display.Lore)];
            comps['minecraft:lore'] = lore;
        }
        const extraDisplay = { ...display };
        delete extraDisplay.Name;
        delete extraDisplay.Lore;
        if (Object.keys(extraDisplay).length) custom.display = extraDisplay;
    }
    if (rest.Damage !== undefined) { comps['minecraft:damage'] = Number(rest.Damage); delete rest.Damage; }
    if (rest.Unbreakable !== undefined) {
        comps['minecraft:unbreakable'] = rest.Unbreakable ? { show_in_tooltip: true } : {};
        delete rest.Unbreakable;
    }
    if (rest.Enchantments !== undefined) {
        const levels = {};
        if (Array.isArray(rest.Enchantments)) {
            for (const e of rest.Enchantments) if (isObj(e) && e.id) levels[e.id] = Number(e.lvl || e.level || 1);
        } else if (isObj(rest.Enchantments)) {
            for (const [k, v] of Object.entries(rest.Enchantments)) levels[k] = Number(v);
        }
        comps['minecraft:enchantments'] = { levels };
        delete rest.Enchantments;
    }
    if (rest.CustomModelData !== undefined) { comps['minecraft:custom_model_data'] = Number(rest.CustomModelData); delete rest.CustomModelData; }
    if (rest.HideFlags !== undefined) delete rest.HideFlags; // 1.21 的 tooltip 由组件控制
    for (const [k, v] of Object.entries(rest)) custom[k] = v;
    if (Object.keys(custom).length) comps['minecraft:custom_data'] = custom;
    return comps;
}

/**
 * 把条目里所有 set_nbt 迁移成组件（原地修改）。
 * @returns {{migrated:number, components:Object, notes:string[]}}
 */
function migrateLegacyNbt(entry) {
    const fns = ensureFunctions(entry);
    const legacy = fns.filter((f) => isObj(f) && f.function === 'minecraft:set_nbt');
    if (!legacy.length) return { migrated: 0, components: {}, notes: [] };
    const merged = {};
    const notes = [];
    for (const fn of legacy) {
        const comps = legacyTagToComponents(fn.tag);
        for (const [id, v] of Object.entries(comps)) {
            if (id === 'minecraft:custom_data' && isObj(merged[id]) && isObj(v)) Object.assign(merged[id], v);
            else merged[id] = v;
        }
        removeFunction(entry, fn);
    }
    // 已有 set_custom_data 的键不能丢：迁移结果与它合并
    const existingData = getComponent(entry, 'minecraft:custom_data');
    if (existingData && isObj(existingData.value) && isObj(merged['minecraft:custom_data'])) {
        merged['minecraft:custom_data'] = Object.assign({}, existingData.value, merged['minecraft:custom_data']);
    }
    for (const [id, v] of Object.entries(merged)) setComponent(entry, id, v);
    notes.push('旧 NBT 已按 1.20.5 的组件规则迁移；复杂 NBT（如容器/方块实体）请人工复核');
    return { migrated: legacy.length, components: merged, notes };
}

// ---------- 输入解析 / 校验 ----------

/** 组件输入框文本 → 值。文本类允许直接写纯文本（自动包成 {"text":...}） */
function parseComponentInput(id, text) {
    const raw = String(text === undefined || text === null ? '' : text).trim();
    const def = libraryEntry(id);
    const kind = def ? def.kind : 'object';
    if (kind === 'text' && raw && !/^[{["]/.test(raw)) return { ok: true, value: { text: raw } };
    if (kind === 'number' && /^-?\d+(\.\d+)?$/.test(raw)) return { ok: true, value: Number(raw) };
    if (kind === 'boolean' && /^(true|false)$/i.test(raw)) return { ok: true, value: /^true$/i.test(raw) };
    if (kind === 'string' && raw && !/^[{[]/.test(raw)) return { ok: true, value: raw };
    if (!raw) return { ok: false, error: '值为空' };
    try {
        return { ok: true, value: JSON.parse(raw) };
    } catch (e) {
        return { ok: false, error: 'JSON 无效: ' + e.message };
    }
}

/** 基本形状校验（不追求覆盖所有小版本 schema） */
function validateComponent(id, value) {
    const out = [];
    const def = libraryEntry(id);
    const kind = def ? def.kind : null;
    if (kind === 'text') {
        if (!(typeof value === 'string' || isObj(value) || Array.isArray(value))) out.push('应为文本组件（字符串或 {"text":...}）');
    } else if (kind === 'lore') {
        if (!Array.isArray(value)) out.push('lore 应为数组（每行一条文本组件）');
    } else if (kind === 'number') {
        if (!Number.isFinite(Number(value))) out.push('应为数字');
    } else if (kind === 'boolean') {
        if (typeof value !== 'boolean') out.push('应为 true/false');
    } else if (kind === 'enum') {
        if (def.values && !def.values.includes(value)) out.push('取值应为：' + def.values.join(' / '));
    } else if (kind === 'object') {
        if (!isObj(value)) out.push('应为对象');
    } else if (kind === 'array') {
        if (!Array.isArray(value)) out.push('应为数组');
    }
    if (id === 'minecraft:max_stack_size' && Number(value) > 99) out.push('最大堆叠通常不超过 99');
    return out;
}

// ---------- 预览 ----------

function countInfo(entry) {
    const fns = Array.isArray(entry && entry.functions) ? entry.functions : [];
    let min = 1, max = 1, found = false;
    for (const fn of fns) {
        if (!isObj(fn) || fn.function !== 'minecraft:set_count') continue;
        found = true;
        const c = fn.count;
        if (isObj(c)) {
            min = Number(c.min !== undefined ? c.min : c.max !== undefined ? c.max : 1);
            max = Number(c.max !== undefined ? c.max : min);
        } else if (c !== undefined && c !== null) {
            min = max = Number(c);
        }
    }
    if (!found) return { text: '1', min: 1, max: 1 };
    return { text: min === max ? String(min) : min + '–' + max, min, max };
}

/**
 * 物品栏预览数据。
 * @returns {{id,name,color,italic,lore,enchantments,count,componentCount,badges,notes,legacyNbt,components}}
 */
function previewStack(entry) {
    const id = (entry && entry.name) || '';
    const rc = readComponents(entry);
    const comps = {};
    for (const c of rc.components) comps[c.id] = c.value;
    const nameComp = comps['minecraft:custom_name'] !== undefined ? comps['minecraft:custom_name'] : comps['minecraft:item_name'];
    const name = nameComp !== undefined ? textOf(nameComp) : prettyName(id);
    const color = nameComp !== undefined ? colorOf(nameComp) : null;
    const italic = nameComp !== undefined ? italicOf(nameComp) : null;
    const lore = loreLines(comps['minecraft:lore']);
    const enchantments = parseEnchantments(comps['minecraft:enchantments']);
    const count = countInfo(entry);
    const badges = [];
    if (comps['minecraft:unbreakable'] !== undefined) badges.push('无法破坏');
    if (comps['minecraft:damage'] !== undefined || comps['minecraft:max_damage'] !== undefined) {
        badges.push('耐久 ' + (comps['minecraft:damage'] !== undefined ? comps['minecraft:damage'] : 0) + '/' + (comps['minecraft:max_damage'] !== undefined ? comps['minecraft:max_damage'] : '?'));
    }
    if (comps['minecraft:rarity'] !== undefined) badges.push('稀有度 ' + comps['minecraft:rarity']);
    if (comps['minecraft:potion_contents'] !== undefined) badges.push('药水');
    if (comps['minecraft:custom_data'] !== undefined) {
        const cd = comps['minecraft:custom_data'];
        badges.push('custom_data ' + (isObj(cd) ? Object.keys(cd).length : 0) + ' 键');
    }
    return {
        id,
        name,
        color,
        italic,
        lore,
        enchantments,
        count: count.text,
        componentCount: rc.components.length,
        badges,
        notes: rc.notes,
        legacyNbt: rc.legacyNbt,
        components: rc.components,
    };
}

const API = {
    COMPONENT_LIBRARY,
    MC_COLORS,
    libraryEntry,
    sampleFor,
    labelFor,
    textOf,
    colorOf,
    loreLines,
    parseEnchantments,
    roman,
    prettyName,
    readComponents,
    getComponent,
    setComponent,
    componentObject,
    migrateLegacyNbt,
    legacyTagToComponents,
    parseComponentInput,
    validateComponent,
    countInfo,
    previewStack,
};

if (typeof module !== 'undefined' && module.exports) {
    module.exports = API;
} else if (typeof window !== 'undefined') {
    window.ItemComponents = API;
}

})();
