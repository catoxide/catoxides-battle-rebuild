// lootTableEditor.js - 右栏：掉落表编辑器
//
// 三个页签：
//   表格   —— 池 / 条目 / 函数 三张层状表（原功能），新增：单抽概率、每表期望、权重整数化、
//            批量添加、按权重排序、把条目自动封装成子池（池包池）
//   统计   —— 精确概率 + 整体期望分布（饼图 / 横向条形 / 竖向条形）+ 物品清单 + 问题列表
//   组件   —— 物品数据组件（1.20.5+ 的 components，旧 NBT 已移除）预览 / 增删改 / 旧 NBT 迁移
//
// 数据源：pack 内 data/<ns>/loot_table/**/*.json（正式包，无暂存区）
// 核心：window.LT（层状互转）/ window.LootStats（精确统计）/ window.ItemComponents / window.Charts
// 保存：直写正式包（saveLootTable），不经暂存区
// 暴露 window.LootTableEditor.open({pack, rel, json}) / close() / hasActiveTab() / init({onListChanged})

window.LootTableEditor = (function () {
    'use strict';
    const t = (k) => (window.I18n ? window.I18n.t(k) : k);
    const lang = () => (window.I18n && window.I18n.getLang ? window.I18n.getLang() : 'zh');
    const LT = window.LT;
    const LS = window.LootStats;
    const IC = window.ItemComponents;
    const CH = window.Charts;
    const UI = window.UI;
    const TR = window.LootTree;

    const COMMON_ITEMS = [
        'quark:ancient_tome', 'minecraft:enchanted_book', 'minecraft:book', 'minecraft:stick',
        'minecraft:iron_ingot', 'minecraft:gold_ingot', 'minecraft:diamond', 'minecraft:emerald',
        'minecraft:quartz', 'minecraft:obsidian', 'minecraft:coal', 'minecraft:bone',
    ];
    const COMMON_FUNCTIONS = [
        'quark:tome_enchant', 'minecraft:enchant_with_levels', 'minecraft:set_count', 'minecraft:set_components',
        'minecraft:set_name', 'minecraft:set_lore', 'minecraft:set_custom_data', 'minecraft:set_damage',
        'minecraft:set_potion', 'minecraft:apply_bonus', 'minecraft:limit_count', 'minecraft:explosion_decay',
    ];
    const ENTRY_TYPES = [
        'minecraft:item', 'minecraft:group', 'minecraft:loot_table', 'minecraft:alternatives',
        'minecraft:sequence', 'minecraft:empty', 'minecraft:dynamic',
    ];
    const CHILD_TYPES = new Set(['minecraft:group', 'minecraft:alternatives', 'minecraft:sequence']);
    const ID_KEYS = ['function', 'pool_index', 'entry_index', 'function_index'];
    // 固定列布局下给一组能用的初始列宽（用户拖过之后以 S.colWidths 为准）
    const DEFAULT_WIDTHS = {
        pools: [48, 205, 86, 96, 76, 90, 62, 90],
        entries: [50, 58, 132, 196, 68, 102, 102, 54, 104],
        functions: [50, 168, 188, 300, 92],
    };

    const S = {
        pack: null,
        rel: null,
        original: null,   // 原始 JSON 字符串
        layers: null,     // 当前层状结构（唯一数据源）
        active: false,
        history: [],      // 子池跳转栈：[{pack, rel, json}]
        colWidths: {},
        handlers: { onListChanged: null },
        tab: 'tree',      // tree | tables | stats | components
        selKey: null,     // 选中的条目 "pool:entry"（表格/组件页用）
        compKey: null,    // 组件页签选中的条目
        treeSel: '$',     // 结构页选中的节点 path
        collapsed: new Set(),   // 结构页收起的节点 path
        expandedRefs: new Set(),// 结构页内联展开的 ref path
        nestedRefs: new Set(),  // 展开的 ref 预览里再展开一层的子池 key（仅预览）
        scenario: {},     // 条件算子场景：path -> {kind,winner|passCount}
        showTrivialOps: false,  // 是否显示单 child 的 ALL 操作
        showTreeHelp: true,
        tree: null,       // 当前渲染的 LootTree
        statsBlocked: null, // {kind:'unresolved'|'ref'|'error', ...}
        statsScenario: null, // 有场景时：{decisions:...}
        conditionalNodes: [],
        knownRels: new Set(),
        refCache: new Map(),
        refToken: 0,
        refsLoading: false,
        stats: null,
        statsMap: new Map(),
        statsError: null,
        instanceLoaded: false,    // 实例注册表快照是否已拉取（惰性，一次）
        instanceItems: null,      // [{id,name,group,modId,blockItem}]
        instanceItemMap: null,    // id -> 条目（校验用；null = 还没拉到，不判）
        instanceStats: null,      // {items,blocks,stale,reasons}
    };

    // ---------- 小工具 ----------
    function isObj(v) { return v !== null && typeof v === 'object' && !Array.isArray(v); }

    function el(tag, cls, text) {
        const e = document.createElement(tag);
        if (cls) e.className = cls;
        if (text !== undefined) e.textContent = text;
        return e;
    }

    function cell(input) {
        const td = el('td');
        td.appendChild(input);
        return td;
    }

    function numInput(value, step) {
        const i = el('input', 'f-input');
        i.type = 'number';
        if (step) i.step = step;
        i.value = value == null ? '' : String(value);
        return i;
    }

    function textInput(value, placeholder, datalistId) {
        const i = el('input', 'f-input');
        i.type = 'text';
        i.value = value == null ? '' : String(value);
        if (placeholder) i.placeholder = placeholder;
        if (datalistId) i.setAttribute('list', datalistId);
        return i;
    }

    function select(options, value) {
        const s = el('select', 'f-input');
        for (const o of options) {
            const opt = el('option', null, o.label);
            opt.value = String(o.value);
            s.appendChild(opt);
        }
        if (value != null) s.value = String(value);
        return s;
    }

    function statusMsg(msg, ok) {
        if (window.showStatus) window.showStatus(msg, ok !== false);
        const box = document.getElementById('lootTableStatus');
        if (box) { box.textContent = msg; box.className = 'status ' + (ok === false ? 'err' : 'ok'); }
    }

    function pct(frac, digits) {
        try { return LS.percentText(frac, digits === undefined ? 3 : digits); } catch { return '—'; }
    }

    function frac(frac) {
        try { return LS.formatFraction(frac); } catch { return '—'; }
    }

    function countText(frac) {
        try { return LS.formatCount(frac); } catch { return '—'; }
    }

    function entryKey(pi, ei) { return pi + ':' + ei; }

    function layerEntryByKey(key) {
        if (!S.layers || key == null) return null;
        return S.layers.entries.find((e) => entryKey(e.pool_index, e.entry_index) === key) || null;
    }

    function selectedEntry() { return layerEntryByKey(S.selKey); }

    function functionsOf(e) {
        return S.layers.functions.filter((f) => f.pool_index === e.pool_index && f.entry_index === e.entry_index);
    }

    /** 条目 + 它当前的函数行（函数对象是同一引用；新增/删除后由 commitFunctions 写回） */
    function entryLike(e) {
        return Object.assign({}, e, { functions: functionsOf(e).slice() });
    }

    function commitFunctions(e, funcs) {
        for (const f of funcs) { f.pool_index = e.pool_index; f.entry_index = e.entry_index; }
        S.layers.functions = S.layers.functions
            .filter((f) => !(f.pool_index === e.pool_index && f.entry_index === e.entry_index))
            .concat(funcs);
        reindex();
    }

    function prettyId(id) { return IC ? IC.prettyName(id) : String(id || ''); }

    function ensureDatalists() {
        if (document.getElementById('dtItems')) return;
        const dtItems = el('datalist');
        dtItems.id = 'dtItems';
        for (const it of COMMON_ITEMS) dtItems.appendChild(el('option', null, it));
        document.body.appendChild(dtItems);
        const dtFunctions = el('datalist');
        dtFunctions.id = 'dtFunctions';
        for (const fn of COMMON_FUNCTIONS) dtFunctions.appendChild(el('option', null, fn));
        document.body.appendChild(dtFunctions);
        // 先用内置常用 id 顶上（同步、零等待），再异步换成实例注册表的全量物品（带中文名）
        loadItemDatalist();
    }

    const GROUP_ORDER = { contentpack: 0, vanilla: 1, mod: 2 };

    /**
     * 物品输入补全：实例注册表快照 → 全量 item id（option.label = 中文名）。
     * 失败/无快照时静默保留内置常用列表 —— 补全只是便利，不能挡住编辑。
     */
    async function loadItemDatalist() {
        if (S.instanceLoaded || !window.api || !window.api.instanceCatalog) return;
        S.instanceLoaded = true;
        let data;
        try {
            const res = await window.api.instanceCatalog();
            if (!res || !res.ok || !res.data || !res.data.found) return;
            data = res.data;
        } catch { return; }
        const items = Array.isArray(data.items) ? data.items : [];
        if (!items.length) return;
        S.instanceItems = items;
        S.instanceItemMap = new Map(items.map((it) => [it.id, it]));
        S.instanceStats = data.stats || null;

        const dt = document.getElementById('dtItems');
        if (!dt) return;
        items.sort((a, b) => {
            const ga = GROUP_ORDER[a.group] == null ? 9 : GROUP_ORDER[a.group];
            const gb = GROUP_ORDER[b.group] == null ? 9 : GROUP_ORDER[b.group];
            return ga !== gb ? ga - gb : a.id.localeCompare(b.id);
        });
        const frag = document.createDocumentFragment();
        const seen = new Set();
        for (const it of items) {
            seen.add(it.id);
            const o = el('option');
            o.value = it.id;
            if (it.name && it.name !== it.id) o.label = it.name;
            frag.appendChild(o);
        }
        // 内置常用 id 里可能有快照外/已卸载 mod 的条目，保留（用户仍然可以手写）
        for (const it of COMMON_ITEMS) {
            if (seen.has(it)) continue;
            const o = el('option');
            o.value = it;
            frag.appendChild(o);
        }
        dt.textContent = '';
        dt.appendChild(frag);
        // 已经渲染出的输入框补一次校验（表格可能先于数据就绪）
        for (const inp of document.querySelectorAll('input[data-item-id]')) validateItemId(inp);
    }

    /** 是否本实例注册过的物品 id（缺命名空间补 minecraft；无快照时不判） */
    function instanceItemOf(raw) {
        const s = String(raw || '').trim();
        if (!s) return null;
        if (!S.instanceItemMap) return null;
        const id = s.includes(':') ? s : 'minecraft:' + s;
        return S.instanceItemMap.get(id) || false;
    }

    /**
     * 物品 id 输入框的即时校验：本实例没有的 id 标红 + title 说明（不阻挡输入）。
     * 只标红「确定不在注册表」的，快照缺失/未加载时保持中性。
     */
    function validateItemId(input) {
        if (!input) return;
        const raw = input.value;
        input.dataset.itemId = '1';
        const hit = instanceItemOf(raw);
        if (!raw || !raw.trim() || hit === null) {
            input.style.borderColor = '';
            input.title = '';
            return;
        }
        if (hit) {
            if (hit.missingMod) {
                input.style.borderColor = '#fab387';
                input.title = '⚠ 所属 mod「' + hit.modId + '」当前实例没装 —— 掉落表加载时该物品会被跳过';
            } else {
                input.style.borderColor = '';
                input.title = '✓ 本实例已注册：' + hit.name;
            }
        } else {
            input.style.borderColor = '#f38ba8';
            input.title = '✗ 本实例没有这个物品 id（' + raw.trim() + '）——包加载后该条目会被跳过';
        }
    }

    // ---------- reindex：增删/移动后让索引与 fromLayers 的语义一致 ----------
    function renumberPools() {
        const map = new Map();
        S.layers.pools.forEach((p, i) => { map.set(p.pool_index, i); p.pool_index = i; });
        for (const e of S.layers.entries) {
            if (map.has(e.pool_index)) e.pool_index = map.get(e.pool_index);
        }
        for (const f of S.layers.functions) {
            if (map.has(f.pool_index)) f.pool_index = map.get(f.pool_index);
        }
    }

    function reindex() {
        renumberPools();
        const entryByIndex = {};
        for (const e of S.layers.entries) entryByIndex[e.pool_index + ':' + e.entry_index] = e;
        const fnToEntry = new Map();
        for (const f of S.layers.functions) {
            const entry = entryByIndex[f.pool_index + ':' + f.entry_index];
            if (entry) fnToEntry.set(f, entry);
        }
        const entriesByPool = {};
        for (const e of S.layers.entries) (entriesByPool[e.pool_index] = entriesByPool[e.pool_index] || []).push(e);
        for (const pi of Object.keys(entriesByPool)) entriesByPool[pi].forEach((e, i) => { e.entry_index = i; });
        for (const [f, entry] of fnToEntry) f.entry_index = entry.entry_index;
        const functionsByEntry = {};
        for (const f of S.layers.functions) {
            const k = f.pool_index + ':' + f.entry_index;
            (functionsByEntry[k] = functionsByEntry[k] || []).push(f);
        }
        for (const k of Object.keys(functionsByEntry)) functionsByEntry[k].forEach((f, i) => { f.function_index = i; });
        const entryCount = {};
        for (const e of S.layers.entries) entryCount[e.pool_index] = (entryCount[e.pool_index] || 0) + 1;
        for (const p of S.layers.pools) p.entry_count = entryCount[p.pool_index] || 0;
        const funcCount = {};
        for (const f of S.layers.functions) funcCount[f.pool_index + ':' + f.entry_index] = (funcCount[f.pool_index + ':' + f.entry_index] || 0) + 1;
        for (const e of S.layers.entries) e.function_count = funcCount[e.pool_index + ':' + e.entry_index] || 0;
    }

    // ---------- 统计 ----------
    function recomputeStats() {
        S.stats = null;
        S.statsMap = new Map();
        S.statsError = null;
        S.statsBlocked = null;
        S.statsScenario = null;
        S.tree = null;
        let raw = null;
        try {
            raw = LT.fromLayers(S.layers);
            S.tree = TR.parse(raw);
        } catch (e) {
            S.statsError = String(e.message || e);
            S.statsBlocked = { kind: 'error', message: S.statsError };
            return;
        }
        // 条件算子（alternatives / sequence）不能静态算概率：要么未决，要么按场景展开
        S.conditionalNodes = TR.conditionalNodes(raw);
        // 清理已经不存在的场景选择（增删节点后 path 会变）
        const validPaths = new Set(S.conditionalNodes.map((n) => n.path));
        for (const k of Object.keys(S.scenario)) {
            if (!validPaths.has(k)) delete S.scenario[k];
        }
        const refHit = TR.conditionalInRefs(raw, (ref) => S.refCache.get(ref) || null, 8);
        if (refHit) {
            S.statsBlocked = { kind: 'ref', ref: refHit.ref, node: refHit.node };
            return;
        }
        const resolved = TR.resolveForStats(raw, S.scenario);
        if (!resolved.ok) {
            S.statsBlocked = { kind: 'unresolved', unresolved: resolved.unresolved };
            return;
        }
        try {
            S.stats = LS.analyze(resolved.table, {
                resolve: (ref) => S.refCache.get(ref) || null,
                maxDepth: 8,
            });
            for (const p of S.stats.pools) {
                for (const e of p.entries) S.statsMap.set(entryKey(e.poolIndex, e.entryIndex), e);
            }
            const decided = Object.keys(S.scenario).length > 0;
            S.statsScenario = decided ? { decisions: Object.assign({}, S.scenario) } : null;
        } catch (e) {
            S.statsError = String(e.message || e);
            S.statsBlocked = { kind: 'error', message: S.statsError };
        }
    }

    function statsFor(poolIndex, entryIndex) {
        // 条件算子展开后，resolved 表的 entry 顺序与原树不一致：不给出错的单条概率
        if (S.conditionalNodes && S.conditionalNodes.length) return null;
        return S.statsMap.get(entryKey(poolIndex, entryIndex)) || null;
    }

    function baseName() {
        const s = String(S.rel || 'loot');
        const file = s.slice(s.lastIndexOf('/') + 1);
        return file.endsWith('.json') ? file.slice(0, -5) : file;
    }

    function refToRel(ref) {
        const s = String(ref || '');
        const i = s.indexOf(':');
        const ns = i < 0 ? 'minecraft' : s.slice(0, i);
        const path = i < 0 ? s : s.slice(i + 1);
        if (!/^[a-z0-9_.-]+$/i.test(ns)) return null;
        if (!path || !/^[a-z0-9_./-]+$/i.test(path) || path.split('/').includes('..')) return null;
        return 'data/' + ns + '/loot_table/' + path + '.json';
    }

    function relToRef(rel) {
        const m = /^data\/([^/]+)\/loot_table\/(.+)\.json$/i.exec(String(rel || ''));
        return m ? m[1] + ':' + m[2] : null;
    }

    function uniqueRel(suffix) {
        const rel = String(S.rel || '');
        const slash = rel.lastIndexOf('/');
        const dir = slash >= 0 ? rel.slice(0, slash) : 'data/minecraft/loot_table';
        const base = baseName() + '_' + (suffix || 'sub');
        for (let i = 1; i < 200; i++) {
            const candidate = dir + '/' + base + i + '.json';
            const ref = relToRef(candidate);
            if (S.knownRels.has(candidate)) continue;
            if (ref && S.refCache.has(ref)) continue;
            S.knownRels.add(candidate);
            return candidate;
        }
        return dir + '/' + base + '_' + Date.now() + '.json';
    }

    async function createSubTableFile(payload, suffix, explicitRel) {
        const rel = explicitRel || uniqueRel(suffix);
        S.knownRels.add(rel);
        const content = JSON.stringify(payload, null, 2);
        let res;
        try {
            res = await window.api.saveLootTable(S.pack.dir, rel, content);
        } catch (e) {
            res = { ok: false, error: String(e.message || e) };
        }
        if (!res || !res.ok) {
            statusMsg(t('lts.createFail') + ' ' + ((res && res.error) || ''), false);
            return null;
        }
        const ref = relToRef(rel);
        S.refCache.set(ref, payload);
        if (S.handlers.onListChanged) S.handlers.onListChanged();
        return { rel, ref, payload };
    }

    // ---------- 子池引用加载（带缓存 / 轮次令牌 / 深度上限） ----------
    async function ensureRefs() {
        const token = ++S.refToken;
        let table;
        try { table = LT.fromLayers(S.layers); } catch { return; }
        const queue = LS.collectRefs(table).map((ref) => ({ ref, depth: 0 }));
        if (!queue.length) return;
        const seen = new Set(queue.map((q) => q.ref));
        const enqueue = (child, depth) => {
            for (const r of LS.collectRefs(child)) {
                if (seen.has(r)) continue;
                seen.add(r);
                queue.push({ ref: r, depth: depth + 1 });
            }
        };
        S.refsLoading = true;
        let loaded = 0;
        while (queue.length && loaded < 300 && token === S.refToken) {
            const batch = queue.splice(0, 16);
            loaded += batch.length;
            await Promise.all(batch.map(async (it) => {
                if (S.refCache.has(it.ref)) {
                    const cached = S.refCache.get(it.ref);
                    if (cached && it.depth < 6) enqueue(cached, it.depth);
                    return;
                }
                const rel = refToRel(it.ref);
                if (!rel) { S.refCache.set(it.ref, null); return; }
                let res;
                try { res = await window.api.readLootTable(S.pack.dir, rel); } catch { res = null; }
                if (token !== S.refToken) return;
                if (res && res.ok) {
                    try {
                        const child = JSON.parse(res.data.content);
                        S.refCache.set(it.ref, child);
                        if (it.depth < 6) enqueue(child, it.depth);
                    } catch { S.refCache.set(it.ref, null); }
                } else {
                    S.refCache.set(it.ref, null);
                }
            }));
        }
        if (token !== S.refToken) return;
        S.refsLoading = false;
        if (S.active) render();
    }

    // ---------- 渲染骨架 ----------
    function render() {
        const container = document.getElementById('lootTableEditorContent');
        if (!container) return;
        container.innerHTML = '';
        ensureDatalists();

        recomputeStats();
        container.appendChild(renderHeader());
        container.appendChild(renderTabs());

        if (S.tab === 'stats') container.appendChild(renderStats());
        else if (S.tab === 'components') container.appendChild(renderComponents());
        else if (S.tab === 'tables') container.appendChild(renderTables());
        else container.appendChild(renderTree());

        const status = el('div', 'status');
        status.id = 'lootTableStatus';
        container.appendChild(status);
        const diff = el('pre', 'out');
        diff.id = 'lootTableDiff';
        diff.style.display = 'none';
        container.appendChild(diff);
    }

    function renderHeader() {
        const header = el('div', 'editor-header');
        header.appendChild(el('span', 'editor-title', S.rel || ''));
        header.appendChild(el('span', 'editor-badge', '掉落表'));
        const actions = el('div', 'editor-actions');
        const backBtn = el('button', 'btn ghost', t('loottable.back'));
        backBtn.title = t('loottable.backTip');
        backBtn.disabled = S.history.length === 0;
        backBtn.addEventListener('click', () => doBack());
        const saveBtn = el('button', 'btn accent', t('loottable.save'));
        saveBtn.title = t('loottable.saveTip');
        saveBtn.addEventListener('click', () => doSave());
        const compareBtn = el('button', 'btn ghost', t('loottable.compare'));
        compareBtn.title = t('loottable.compareTip');
        compareBtn.addEventListener('click', () => doCompare());
        const deleteBtn = el('button', 'btn ghost danger', t('lts.deleteTable'));
        deleteBtn.title = t('lts.deleteTableTip');
        deleteBtn.addEventListener('click', () => deleteCurrentTable());
        actions.appendChild(backBtn);
        actions.appendChild(saveBtn);
        actions.appendChild(compareBtn);
        actions.appendChild(deleteBtn);
        header.appendChild(actions);
        return header;
    }

    function renderTabs() {
        const bar = el('div', 'lt-tabs');
        const shape = S.tree ? TR.shape(S.tree.root.raw) : 'empty';
        const shapeLabel = t('lts.tree.shape.' + shape);
        const defs = [
            { id: 'tree', label: t('lts.tab.tree'), badge: S.layers.pools.length + ' 池 · ' + shapeLabel },
            { id: 'tables', label: t('lts.tab.tables'), badge: '原始' },
            { id: 'stats', label: t('lts.tab.stats'), badge: S.statsBlocked ? '!' : S.stats ? String(S.stats.items.length) : '—' },
            { id: 'components', label: t('lts.tab.components'), badge: (S.compKey || S.selKey) ? '1' : '—' },
        ];
        for (const d of defs) {
            const b = el('button', 'lt-tab' + (S.tab === d.id ? ' active' : ''), d.label);
            const badge = el('span', 'lt-tab-badge', d.badge);
            b.appendChild(badge);
            b.addEventListener('click', () => { S.tab = d.id; render(); });
            bar.appendChild(b);
        }
        return bar;
    }

    // ---------- 结构页（操作树） ----------
    function treeNode() { return S.tree ? S.tree.byPath.get(S.treeSel) : null; }

    function topLevelKey(node) {
        if (!node || !node.parent || node.parent.kind !== 'draw') return null;
        return entryKey(node.poolIndex, node.entryIndex);
    }

    function nodeStats(node) {
        if (!node || !S.stats) return null;
        if (node.kind === 'draw') return S.stats.pools[node.poolIndex] || null;
        if (node.parent && node.parent.kind === 'draw') return statsFor(node.poolIndex, node.entryIndex);
        return null;
    }

    function nodeSelectable(node) {
        return node && node.kind !== 'table';
    }

    function commitTree(selectPath, structural) {
        if (structural) S.scenario = {};
        try {
            S.layers = LT.toLayers(S.tree.root.raw);
            reindex();
        } catch (e) {
            statusMsg('结构提交失败: ' + String(e.message || e), false);
            return;
        }
        if (selectPath !== undefined) S.treeSel = selectPath;
        render();
    }

    // 字段级编辑：只同步 layers，不重绘（避免输入框 change → 重绘 → 点击保存按钮丢失）
    function commitTreeQuiet() {
        try {
            S.layers = LT.toLayers(S.tree.root.raw);
            reindex();
        } catch (e) {
            statusMsg('结构提交失败: ' + String(e.message || e), false);
        }
    }

    function treeAddPool() {
        const before = S.layers.pools.length;
        TR.addPool(S.tree.root.raw);
        commitTree('$.pools[' + before + ']', true);
    }

    function treeAddCandidate(kind) {
        let node = treeNode();
        if (!node) node = S.tree.root;
        if (node.kind === 'table') {
            const last = S.tree.root.children[S.tree.root.children.length - 1];
            if (!last) { treeAddPool(); return; }
            node = last;
        }
        if (node.kind !== 'draw' && !TR.isCompositeKind(node.kind)) {
            node = node.parent;
        }
        if (!node) { statusMsg(t('lts.needPool'), false); return; }
        if (node.kind === 'table') { treeAddPool(); return; }
        const list = node.kind === 'draw' ? (node.raw.entries = node.raw.entries || []) : (node.raw.children = node.raw.children || []);
        const raw = TR.addChild(node, TR.defaultEntry(kind || 'item'));
        if (!raw) { statusMsg(t('lts.needEntry'), false); return; }
        const at = list.indexOf(raw);
        const path = node.kind === 'draw'
            ? `${node.path}.entries[${at}]`
            : `${node.path}.children[${at}]`;
        commitTree(path, true);
    }

    function treeDelete(node) {
        if (!node || !node.parent) return;
        if (!window.confirm(t('lts.tree.confirmDelete'))) return;
        const parent = node.parent.path;
        if (!TR.removeNode(node)) return;
        commitTree(parent, true);
    }

    function treeDuplicate(node) {
        if (!node || !node.parent) return;
        const parent = node.parent.path;
        if (!TR.duplicateNode(node)) return;
        commitTree(parent, true);
    }

    function treeMove(node, delta) {
        if (!node || !node.parent) return;
        if (!TR.moveNode(node, delta)) return;
        commitTree(node.parent.path, true);
    }

    function selectTreeNode(node) {
        if (!node) return;
        S.treeSel = node.path;
        const key = topLevelKey(node);
        if (key) {
            S.selKey = key;
            if (node.kind === 'item') S.compKey = key;
        }
        render();
    }

    function renderStatsBlockedBanner() {
        const card = el('div', 'card lt-blocked');
        card.appendChild(el('div', 'lt-blocked-title', '⚠ ' + t('lts.tree.blocked')));
        if (S.statsBlocked && S.statsBlocked.kind === 'unresolved') {
            card.appendChild(el('div', 'note', t('lts.tree.blockedHint')));
            for (const u of S.statsBlocked.unresolved.slice(0, 8)) {
                const row = el('div', 'lt-blocked-row');
                row.appendChild(el('code', null, u.path));
                row.appendChild(el('span', null, u.kind + ' · ' + u.count + ' ' + t('lts.tree.children')));
                const go = el('button', 'btn ghost small', t('lts.tree.select'));
                go.addEventListener('click', () => {
                    const n = S.tree && S.tree.byPath.get(u.path);
                    if (n) selectTreeNode(n);
                });
                row.appendChild(go);
                card.appendChild(row);
            }
            card.appendChild(UI.btn(t('lts.tab.tree'), 'ghost small', () => { S.tab = 'tree'; render(); }));
        } else if (S.statsBlocked && S.statsBlocked.kind === 'ref') {
            card.appendChild(el('div', 'note', t('lts.tree.blockedRef').replace('{ref}', S.statsBlocked.ref)));
            const open = UI.btn(t('lts.tree.jump'), 'ghost small', () => jumpToLootTable(S.statsBlocked.ref));
            card.appendChild(open);
        } else if (S.statsBlocked && S.statsBlocked.kind === 'error') {
            card.appendChild(el('div', 'note', t('lts.statsFail') + ' ' + S.statsBlocked.message));
        }
        return card;
    }

    function renderTree() {
        const wrap = el('div', 'lt-tree-tab');
        if (!S.tree) {
            wrap.appendChild(el('div', 'card', t('lts.statsFail') + ' ' + (S.statsError || '')));
            return wrap;
        }
        const tree = S.tree;
        const shape = TR.shape(tree.root.raw);
        if (!tree.byPath.has(S.treeSel)) S.treeSel = '$';

        wrap.appendChild(renderTreeToolbar(shape));
        if (S.statsBlocked) wrap.appendChild(renderStatsBlockedBanner());

        const layout = el('div', 'lt-tree-layout');
        const main = el('div', 'lt-tree-main');
        const compositeSlot = tree.root.children.some((d) => d.children[0] && TR.isCompositeKind(d.children[0].kind));
        main.appendChild(shape === 'slots' && !compositeSlot ? renderSlots(tree) : renderNode(tree.root, tree, 0));
        layout.appendChild(main);
        layout.appendChild(renderInspector(tree));
        wrap.appendChild(layout);
        return wrap;
    }

    function renderTreeToolbar(shape) {
        const bar = el('div', 'lt-toolbar');
        bar.appendChild(UI.btn(t('lts.tree.addPool'), 'ghost small', () => treeAddPool(), t('lts.tree.addPoolTip')));
        const kindSel = select([
            { value: 'item', label: 'ITEM' },
            { value: 'ref', label: 'REF' },
            { value: 'all', label: 'ALL' },
            { value: 'first', label: 'FIRST' },
            { value: 'untilFail', label: 'UNTIL FAIL' },
            { value: 'empty', label: 'EMPTY' },
            { value: 'dynamic', label: 'DYNAMIC' },
            { value: 'tag', label: 'TAG' },
        ], 'item');
        const addBtn = UI.btn(t('lts.tree.addCandidate'), 'ghost small', () => treeAddCandidate(kindSel.value), t('lts.tree.addCandidateTip'));
        bar.appendChild(kindSel);
        bar.appendChild(addBtn);
        bar.appendChild(UI.btn(t('lts.integerize'), 'ghost small', () => integerizeAll(), t('lts.integerizeTip')));
        bar.appendChild(UI.btn(t('lts.sortWeight'), 'ghost small', () => sortByWeight(), t('lts.sortWeightTip')));
        bar.appendChild(UI.btn(t('lts.bulkAdd'), 'ghost small', () => bulkAdd(), t('lts.bulkAddTip')));
        bar.appendChild(UI.btn(t('lts.newNested'), 'ghost small', () => createNestedPool(), t('lts.newNestedTip')));
        const toggle = UI.btn(
            S.showTrivialOps ? t('lts.tree.hideTrivial') : t('lts.tree.showTrivial'),
            'ghost small',
            () => { S.showTrivialOps = !S.showTrivialOps; render(); },
            t('lts.tree.showTrivialTip'));
        bar.appendChild(toggle);
        bar.appendChild(el('span', 'lt-toolbar-note', t('lts.tree.shape.' + shape)));
        return bar;
    }

    // 槽位模式：每个池 = 一个槽位；一行显示完，不再拆成池行 + 条目行
    function renderSlots(tree) {
        const card = el('div', 'card lt-slots-card');
        const head = el('div', 'row');
        head.appendChild(el('h3', null, t('lts.tree.slotsTitle')));
        head.appendChild(el('span', 'muted', t('lts.tree.slotsNote')));
        card.appendChild(head);
        const list = el('div', 'lt-slots');
        tree.root.children.forEach((draw, i) => {
            const row = renderSlotRow(draw, tree, i);
            const wrap = el('div', 'lt-slot-wrap');
            wrap.appendChild(row);
            const entry = draw.children[0];
            if (entry && entry.kind === 'ref' && S.expandedRefs.has(entry.path)) {
                wrap.appendChild(renderRefPreview(entry));
            }
            list.appendChild(wrap);
        });
        if (!tree.root.children.length) list.appendChild(el('div', 'muted', t('lts.tree.emptyTable')));
        card.appendChild(list);
        return card;
    }

    function conditionBadge(node) {
        const conds = Array.isArray(node.raw.conditions) ? node.raw.conditions : [];
        if (!conds.length) return null;
        let chance = 1;
        let unknown = false;
        for (const c of conds) {
            if (isObj(c) && c.condition === 'minecraft:random_chance' && c.chance !== undefined) {
                chance *= Number(c.chance);
            } else unknown = true;
        }
        const text = unknown ? t('lts.tree.conditional') : 'P=' + (chance * 100).toFixed(chance < 0.01 ? 3 : 1).replace(/\.0+$/, '') + '%';
        return el('span', 'lt-badge cond', text);
    }

    function renderSlotRow(draw, tree, index) {
        const entry = draw.children[0] || null;
        const row = el('div', 'lt-slot' + (S.treeSel === (entry ? entry.path : draw.path) ? ' sel' : ''));
        row.appendChild(el('div', 'lt-slot-no', String(index + 1)));
        const head = el('div', 'lt-slot-head');
        const drawBadge = el('span', 'lt-badge draw', 'DRAW');
        drawBadge.title = t('lts.tree.explainDraw');
        drawBadge.addEventListener('click', (ev) => { ev.stopPropagation(); selectTreeNode(draw); });
        head.appendChild(drawBadge);
        const rolls = draw.raw.rolls;
        if (!TR.isDefaultRolls(rolls)) {
            head.appendChild(el('span', 'lt-slot-meta', '×' + (typeof rolls === 'object' ? (rolls.min + '–' + rolls.max) : rolls)));
        }
        const cb = conditionBadge(draw);
        if (cb) head.appendChild(cb);
        if (entry) {
            head.appendChild(renderInlineEntry(entry, tree));
        } else {
            head.appendChild(el('span', 'muted', t('lts.tree.emptySlot')));
        }
        row.appendChild(head);
        const meta = el('div', 'lt-slot-metrics');
        const st = S.stats && S.stats.pools[draw.poolIndex];
        if (st) {
            meta.appendChild(el('span', null, '≈ ' + countText(st.expectedItemsPerTable)));
            if (entry) {
                const es = statsFor(draw.poolIndex, entry.entryIndex);
                if (es) meta.appendChild(el('span', 'lt-sub', pct(es.selectChance, 2) + ' · ' + frac(es.selectChance)));
            }
        } else if (S.statsBlocked) {
            meta.appendChild(el('span', 'lt-sub', t('lts.tree.noScenario')));
        }
        row.appendChild(meta);
        const ops = el('div', 'lt-slot-ops');
        if (entry) {
            ops.appendChild(UI.btn(t('lts.tree.select'), 'ghost small', () => selectTreeNode(entry)));
            if (entry.kind === 'ref') ops.appendChild(refJumpButton(entry));
            if (entry.kind === 'ref') {
                ops.appendChild(UI.btn(S.expandedRefs.has(entry.path) ? t('lts.tree.collapse') : t('lts.tree.expand'), 'ghost small', () => {
                    if (S.expandedRefs.has(entry.path)) S.expandedRefs.delete(entry.path);
                    else { S.expandedRefs.add(entry.path); loadRefForPreview(entry.raw.value); }
                    render();
                }));
            }
            if (entry.kind === 'item') {
                const cb = componentButton(entry);
                if (cb) ops.appendChild(cb);
            }
        }
        ops.appendChild(UI.btn('✕', 'ghost small', () => treeDelete(draw), t('loottable.del')));
        row.appendChild(ops);
        row.addEventListener('click', (ev) => {
            if (ev.target && ev.target.closest && ev.target.closest('button,select,input,textarea')) return;
            selectTreeNode(entry || draw);
        });
        return row;
    }

    function renderInlineEntry(node, tree) {
        const span = el('span', 'lt-inline-entry');
        span.appendChild(entryBadge(node.kind));
        if (node.kind === 'item') {
            span.appendChild(el('b', null, node.raw.name || '(未命名)'));
            span.appendChild(el('span', 'lt-sub', '×' + TR.countText(node.raw)));
            if (node.raw.weight !== undefined) span.appendChild(el('span', 'lt-sub', 'w=' + node.raw.weight));
        } else if (node.kind === 'ref') {
            span.appendChild(el('span', null, node.raw.value || '(空引用)'));
            const n = countRef(node.raw.value);
            if (n > 1) span.appendChild(el('span', 'lt-sub', t('lts.tree.refCount').replace('{n}', String(n))));
        } else if (TR.isCompositeKind(node.kind)) {
            span.appendChild(el('span', null, opLabel(node.kind)));
            span.appendChild(el('span', 'lt-sub', String(node.children.length) + ' ' + t('lts.tree.children')));
            const cond = conditionBadge(node);
            if (cond) span.appendChild(cond);
            if (node.kind === 'first' || node.kind === 'untilFail') span.appendChild(renderScenarioControl(node));
        } else if (node.kind === 'empty') {
            span.appendChild(el('span', 'muted', t('lts.tree.emptyEntry')));
        } else {
            span.appendChild(el('span', null, String(node.raw.type || '')));
        }
        return span;
    }

    function countRef(value) {
        if (!S.tree || !value) return 0;
        return S.tree.nodes.filter((n) => n.kind === 'ref' && n.raw.value === value).length;
    }

    function refJumpButton(node) {
        const b = UI.btn(t('lts.tree.jump'), 'ghost small', () => jumpToLootTable(node.raw.value), t('loottable.jumpTip'));
        return b;
    }

    function componentButton(node) {
        const key = topLevelKey(node);
        if (!key) return null;
        return UI.btn(t('lts.tab.components'), 'ghost small', () => {
            S.selKey = key;
            S.compKey = key;
            S.tab = 'components';
            render();
        }, t('lts.comp.title'));
    }

    function entryBadge(kind) {
        const b = el('span', 'lt-badge ' + kind, kind === 'untilFail' ? 'UNTIL FAIL' : kind.toUpperCase());
        return b;
    }

    function opLabel(kind) {
        if (kind === 'all') return 'ALL';
        if (kind === 'first') return 'FIRST';
        if (kind === 'untilFail') return 'UNTIL FAIL';
        return kind;
    }

    function chevron(node) {
        const collapsed = S.collapsed.has(node.path);
        const b = el('button', 'lt-chevron', collapsed ? '▸' : '▾');
        b.title = collapsed ? t('lts.tree.expand') : t('lts.tree.collapse');
        b.addEventListener('click', (ev) => {
            ev.stopPropagation();
            if (collapsed) S.collapsed.delete(node.path); else S.collapsed.add(node.path);
            render();
        });
        return b;
    }

    function renderNode(node, tree, depth) {
        if (!node) return el('div');
        if (node.kind === 'table') return renderTableCard(node, tree);
        if (node.kind === 'draw') return renderDrawCard(node, tree, depth);
        if (node.kind === 'all' && node.children.length === 1 && !S.showTrivialOps && !TR.hasConditions(node)) {
            const wrap = el('div', 'lt-op-collapsed');
            wrap.appendChild(el('span', 'lt-op-mini all', 'ALL'));
            wrap.appendChild(renderNode(node.children[0], tree, depth));
            return wrap;
        }
        if (TR.isCompositeKind(node.kind)) return renderCompositeCard(node, tree, depth);
        return renderLeaf(node, tree, depth);
    }

    function renderTableCard(node, tree) {
        const card = el('div', 'card lt-tree-card lt-table-card');
        const head = el('div', 'lt-tree-head');
        head.appendChild(el('span', 'lt-badge table', 'TABLE'));
        head.appendChild(el('span', 'lt-tree-title', S.rel || ''));
        head.appendChild(el('span', 'lt-sub', String(tree.root.raw.type || '')));
        const shape = TR.shape(tree.root.raw);
        head.appendChild(el('span', 'lt-badge shape', t('lts.tree.shape.' + shape)));
        const ops = el('div', 'lt-tree-actions');
        ops.appendChild(UI.btn(t('lts.tree.addPool'), 'ghost small', () => treeAddPool()));
        head.appendChild(ops);
        card.appendChild(head);
        card.appendChild(el('div', 'lt-tree-desc', t('lts.tree.explainTable')));
        const body = el('div', 'lt-tree-body');
        if (!node.children.length) {
            body.appendChild(el('div', 'muted', t('lts.tree.emptyTable')));
        } else {
            for (const child of node.children) body.appendChild(renderNode(child, tree, 1));
        }
        card.appendChild(body);
        return card;
    }

    function renderDrawCard(node, tree, depth) {
        const card = el('div', 'lt-tree-card lt-draw-card' + (S.treeSel === node.path ? ' sel' : ''));
        const head = el('div', 'lt-tree-head');
        head.appendChild(chevron(node));
        head.appendChild(el('span', 'lt-badge draw', 'DRAW'));
        head.appendChild(el('span', 'lt-tree-title', t('lts.tree.poolNo').replace('{n}', String(node.poolIndex))));
        const rolls = node.raw.rolls;
        head.appendChild(el('span', 'lt-sub', t('lts.tree.rollsShort').replace('{r}', typeof rolls === 'object' ? (rolls.min + '–' + rolls.max) : String(rolls === undefined ? 1 : rolls))));
        const cb = conditionBadge(node);
        if (cb) head.appendChild(cb);
        const st = S.stats && S.stats.pools[node.poolIndex];
        if (st) head.appendChild(el('span', 'lt-metric', '≈ ' + countText(st.expectedItemsPerTable)));
        const ops = el('div', 'lt-tree-actions');
        ops.appendChild(UI.btn(t('lts.tree.addChild'), 'ghost small', () => treeAddCandidate('item')));
        ops.appendChild(UI.btn('⧉', 'ghost small', () => treeDuplicate(node), t('lts.tree.dup')));
        ops.appendChild(UI.btn('✕', 'ghost small', () => treeDelete(node), t('lts.tree.del')));
        head.appendChild(ops);
        head.addEventListener('click', (ev) => {
            if (ev.target && ev.target.closest && ev.target.closest('button,select,input,textarea')) return;
            selectTreeNode(node);
        });
        card.appendChild(head);
        if (!S.collapsed.has(node.path)) {
            const body = el('div', 'lt-tree-body');
            if (!node.children.length) body.appendChild(el('div', 'muted', t('lts.tree.emptyPool')));
            for (const child of node.children) body.appendChild(renderNode(child, tree, depth + 1));
            card.appendChild(body);
        }
        return card;
    }

    function renderCompositeCard(node, tree, depth) {
        const card = el('div', 'lt-tree-card lt-op-card lt-op-' + node.kind + (S.treeSel === node.path ? ' sel' : ''));
        const head = el('div', 'lt-tree-head');
        head.appendChild(chevron(node));
        head.appendChild(el('span', 'lt-badge ' + node.kind, opLabel(node.kind)));
        head.appendChild(el('span', 'lt-tree-title', t('lts.tree.op.' + node.kind)));
        head.appendChild(el('span', 'lt-tree-desc-inline', t('lts.tree.explain.' + node.kind)));
        const cond = conditionBadge(node);
        if (cond) head.appendChild(cond);
        if (node.kind === 'first' || node.kind === 'untilFail') head.appendChild(renderScenarioControl(node));
        const ops = el('div', 'lt-tree-actions');
        ops.appendChild(UI.btn(t('lts.tree.addChild'), 'ghost small', () => treeAddCandidate('item')));
        ops.appendChild(UI.btn('⧉', 'ghost small', () => treeDuplicate(node), t('lts.tree.dup')));
        ops.appendChild(UI.btn('✕', 'ghost small', () => treeDelete(node), t('lts.tree.del')));
        head.appendChild(ops);
        head.addEventListener('click', (ev) => {
            if (ev.target && ev.target.closest && ev.target.closest('button,select,input,textarea')) return;
            selectTreeNode(node);
        });
        card.appendChild(head);
        if (!S.collapsed.has(node.path)) {
            const body = el('div', 'lt-tree-body lt-op-body');
            node.children.forEach((child, i) => {
                if (node.kind === 'first') {
                    const hasCond = TR.hasConditions(child);
                    const label = hasCond ? (i === 0 ? 'if' : 'elif') : (i === node.children.length - 1 ? 'else' : 'else (!)');
                    const dec = S.scenario[node.path];
                    const winner = dec && dec.kind === 'first' ? dec.winner : undefined;
                    const excluded = winner !== undefined && (winner === 'none' || i !== winner);
                    const wrap = el('div', 'lt-branch' + (excluded ? ' lt-branch-excluded' : ''));
                    wrap.appendChild(el('span', 'lt-branch-label', label));
                    wrap.appendChild(renderNode(child, tree, depth + 1));
                    if (!hasCond && i !== node.children.length - 1) {
                        wrap.appendChild(el('span', 'lt-warn', t('lts.tree.unreachable')));
                    }
                    body.appendChild(wrap);
                } else if (node.kind === 'untilFail') {
                    const dec = S.scenario[node.path];
                    const pass = dec && dec.kind === 'untilFail' ? dec.passCount : undefined;
                    const excluded = pass !== undefined && i >= pass;
                    const failed = pass !== undefined && i === pass;
                    const wrap = el('div', 'lt-branch' + (excluded ? ' lt-branch-excluded' : ''));
                    wrap.appendChild(el('span', 'lt-branch-label', String.fromCharCode(0x2460 + Math.min(i, 19))));
                    if (failed) wrap.appendChild(el('span', 'lt-branch-fail', t('lts.tree.failHere')));
                    wrap.appendChild(renderNode(child, tree, depth + 1));
                    body.appendChild(wrap);
                    if (failed) body.appendChild(el('div', 'lt-stop-line', t('lts.tree.stopLine')));
                } else {
                    body.appendChild(renderNode(child, tree, depth + 1));
                }
            });
            if (node.kind === 'untilFail' && !S.scenario[node.path]) {
                body.appendChild(el('div', 'lt-sub', t('lts.tree.untilHint')));
            }
            if (!node.children.length) body.appendChild(el('div', 'muted', t('lts.tree.emptyOp')));
            card.appendChild(body);
        }
        return card;
    }

    function renderScenarioControl(node) {
        const count = node.children.length;
        const cur = S.scenario[node.path];
        const opts = [{ value: '', label: t('lts.tree.scenarioUnknown') }];
        if (node.kind === 'first') {
            for (let i = 0; i < count; i++) {
                const has = TR.hasConditions(node.children[i]);
                const label = has ? ((i === 0 ? 'if ' : 'elif ') + '#' + (i + 1)) : (i === count - 1 ? 'else' : 'else (!)');
                opts.push({ value: 'w' + i, label });
            }
            opts.push({ value: 'none', label: t('lts.tree.allFail') });
        } else {
            for (let i = 0; i <= count; i++) opts.push({ value: 'p' + i, label: t('lts.tree.passN').replace('{n}', String(i)) });
        }
        let value = '';
        if (cur) value = cur.kind === 'first' ? (cur.winner === 'none' ? 'none' : 'w' + cur.winner) : 'p' + cur.passCount;
        const sel = select(opts, value);
        sel.className = 'f-input lt-scenario';
        sel.title = t('lts.tree.scenarioTip');
        sel.addEventListener('click', (ev) => ev.stopPropagation());
        sel.addEventListener('change', () => {
            const v = sel.value;
            if (!v) delete S.scenario[node.path];
            else if (node.kind === 'first') S.scenario[node.path] = { kind: 'first', winner: v === 'none' ? 'none' : Number(v.slice(1)) };
            else S.scenario[node.path] = { kind: 'untilFail', passCount: Number(v.slice(1)) };
            render();
        });
        return sel;
    }

    function renderLeaf(node, tree, depth) {
        const row = el('div', 'lt-leaf lt-kind-' + node.kind + (S.treeSel === node.path ? ' sel' : ''));
        row.appendChild(el('span', 'lt-leaf-indent', ''));
        row.appendChild(entryBadge(node.kind));
        const title = el('span', 'lt-leaf-title');
        const fmt = (s) => (window.IdDisplay ? window.IdDisplay.formatId(s) : s);
        if (node.kind === 'item') { title.textContent = fmt(node.raw.name || '(未命名物品)'); title.title = node.raw.name || ''; }
        else if (node.kind === 'ref') { title.textContent = '→ ' + fmt(node.raw.value || '(空引用)'); title.title = node.raw.value || ''; }
        else if (node.kind === 'empty') title.textContent = t('lts.tree.emptyEntry');
        else if (node.kind === 'dynamic') title.textContent = 'dynamic:' + (node.raw.name || '?');
        else if (node.kind === 'tag') title.textContent = 'tag:' + (node.raw.name || '?') + (node.raw.expand ? ' (expand)' : '');
        else title.textContent = String(node.raw.type || '');
        row.appendChild(title);

        const meta = el('span', 'lt-leaf-meta');
        if (TR.isWeightedKind(node.kind) && node.raw.weight !== undefined) meta.appendChild(el('span', 'lt-sub', 'w=' + node.raw.weight));
        if (node.kind === 'item') meta.appendChild(el('span', 'lt-sub', '×' + TR.countText(node.raw)));
        if (node.kind === 'ref') {
            const n = countRef(node.raw.value);
            if (n > 1) meta.appendChild(el('span', 'lt-sub', t('lts.tree.refCount').replace('{n}', String(n))));
        }
        const fns = Array.isArray(node.raw.functions) ? node.raw.functions.length : 0;
        if (fns) meta.appendChild(el('span', 'lt-sub', 'fn ' + fns));
        if (Array.isArray(node.raw.conditions) && node.raw.conditions.length) {
            const cb = conditionBadge(node);
            if (cb) meta.appendChild(cb);
        }
        row.appendChild(meta);

        const st = nodeStats(node);
        const metric = el('span', 'lt-leaf-metric');
        if (st && st.selectChance) {
            metric.appendChild(el('span', null, pct(st.selectChance, 2)));
            metric.appendChild(el('span', 'lt-sub', '≈ ' + countText(st.expectedCountPerTable)));
        } else if (S.statsBlocked) {
            metric.appendChild(el('span', 'lt-sub', t('lts.tree.noScenario')));
        } else {
            metric.appendChild(el('span', 'lt-sub', '—'));
        }
        row.appendChild(metric);

        const ops = el('div', 'lt-leaf-ops');
        if (node.kind === 'ref') {
            ops.appendChild(refJumpButton(node));
            ops.appendChild(UI.btn(S.expandedRefs.has(node.path) ? t('lts.tree.collapse') : t('lts.tree.expand'), 'ghost small', () => {
                if (S.expandedRefs.has(node.path)) S.expandedRefs.delete(node.path);
                else { S.expandedRefs.add(node.path); loadRefForPreview(node.raw.value); }
                render();
            }));
        }
        if (node.kind === 'item') {
            const cb = componentButton(node);
            if (cb) ops.appendChild(cb);
            const key = topLevelKey(node);
            if (key) {
                ops.appendChild(UI.btn('⤵', 'ghost small', () => {
                    const e = S.layers.entries.find((x) => entryKey(x.pool_index, x.entry_index) === key);
                    if (e) wrapEntry(e);
                }, t('lts.wrapTip')));
            }
        }
        ops.appendChild(UI.btn('⧉', 'ghost small', () => treeDuplicate(node), t('lts.tree.dup')));
        ops.appendChild(UI.btn('✕', 'ghost small', () => treeDelete(node), t('lts.tree.del')));
        row.appendChild(ops);

        row.addEventListener('click', (ev) => {
            if (ev.target && ev.target.closest && ev.target.closest('button,select,input,textarea')) return;
            selectTreeNode(node);
        });
        if (node.kind === 'ref' && S.expandedRefs.has(node.path)) {
            const wrap = el('div', 'lt-ref-wrap');
            wrap.appendChild(row);
            wrap.appendChild(renderRefPreview(node));
            return wrap;
        }
        return row;
    }

    async function loadRefForPreview(ref) {
        if (!ref || S.refCache.get(ref)) return;
        const rel = refToRel(ref);
        if (!rel) return;
        try {
            const res = await window.api.readLootTable(S.pack.dir, rel);
            if (res && res.ok) S.refCache.set(ref, JSON.parse(res.data.content));
        } catch { /* 预览加载失败就保持未加载 */ }
        if (S.active && S.tab === 'tree') render();
    }

    function renderRefPreview(node, depth) {
        const level = depth || 0;
        const ref = node.raw.value;
        const child = S.refCache.get(ref);
        const box = el('div', 'lt-ref-preview');
        if (!child) {
            box.appendChild(el('span', 'muted', t('lts.tree.refNotLoaded')));
            const b = UI.btn(t('lts.tree.load'), 'ghost small', () => loadRefForPreview(ref));
            box.appendChild(b);
            return box;
        }
        const shape = TR.shape(child);
        box.appendChild(el('span', 'lt-ref-file', '↳ ' + ref + ' · ' + t('lts.tree.shape.' + shape)));
        const entries = [];
        for (const p of (child.pools || [])) for (const e of (p.entries || [])) entries.push(e);
        const items = entries.filter((e) => e.type === 'minecraft:item').map((e) => e.name).slice(0, 8);
        if (items.length) box.appendChild(el('span', 'lt-sub', items.join(' · ') + (entries.length > 8 ? ' …' : '')));

        // 只允许再嵌套一层：展开 ref 后，子表里的 ref 可以继续展开一次，纯只读预览。
        // level 0 的预览里列出直接子池；level 1 的预览不再继续往下。
        if (level === 0) {
            const nestedRefs = [...new Set(LS.collectRefs(child))];
            if (nestedRefs.length) {
                const nested = el('div', 'lt-ref-nested');
                nested.appendChild(el('span', 'lt-ref-file', t('lts.tree.nestedRefs')));
                for (const nestedRef of nestedRefs) {
                    const key = String(node.path || ref) + '|' + nestedRef;
                    const open = S.nestedRefs.has(key);
                    const line = el('div', 'lt-ref-nested-line');
                    line.appendChild(el('span', 'lt-ref-file', '↳ ' + nestedRef));
                    line.appendChild(UI.btn(open ? t('lts.tree.collapse') : t('lts.tree.expand'), 'ghost small', () => {
                        if (S.nestedRefs.has(key)) S.nestedRefs.delete(key);
                        else { S.nestedRefs.add(key); loadRefForPreview(nestedRef); }
                        render();
                    }));
                    line.appendChild(UI.btn(t('lts.tree.jump'), 'ghost small', () => jumpToLootTable(nestedRef)));
                    nested.appendChild(line);
                    if (open) {
                        const sub = renderRefPreview({ raw: { value: nestedRef }, path: key }, level + 1);
                        sub.classList.add('lt-ref-preview-nested');
                        nested.appendChild(sub);
                    }
                }
                box.appendChild(nested);
            }
        }

        const b = UI.btn(t('lts.tree.jump'), 'ghost small', () => jumpToLootTable(ref));
        box.appendChild(b);
        return box;
    }

    // ---------- 结构页：检查器 ----------
    function field(label, control) {
        const row = el('div', 'lt-field');
        row.appendChild(el('label', null, label));
        row.appendChild(control);
        return row;
    }

    function jsonArea(value, rows, onChange) {
        const ta = el('textarea', 'lt-json-input');
        ta.rows = rows || 3;
        ta.spellcheck = false;
        ta.value = value === undefined || value === null ? '' : JSON.stringify(value, null, 2);
        ta.addEventListener('change', () => {
            const s = ta.value.trim();
            if (!s) { onChange(undefined); return; }
            try { onChange(JSON.parse(s)); } catch (e) { statusMsg('JSON 无效: ' + String(e.message || e), false); }
        });
        return ta;
    }

    function conditionJsonArea(node) {
        const wrap = el('div');
        wrap.appendChild(jsonArea(node.raw.conditions, 3, (v) => {
            if (v === undefined) delete node.raw.conditions; else node.raw.conditions = v;
            commitTreeQuiet();
        }));
        const quick = el('div', 'lt-inline');
        const add = UI.btn('＋ random_chance', 'ghost small', () => {
            const arr = Array.isArray(node.raw.conditions) ? node.raw.conditions : [];
            arr.push({ condition: 'minecraft:random_chance', chance: 0.5 });
            node.raw.conditions = arr;
            commitTreeQuiet();
        });
        quick.appendChild(add);
        wrap.appendChild(quick);
        return wrap;
    }

    function functionJsonArea(node) {
        return jsonArea(node.raw.functions, 4, (v) => {
            if (v === undefined) delete node.raw.functions; else node.raw.functions = v;
            commitTreeQuiet();
        });
    }

    function rollsEditor(node) {
        const raw = node.raw;
        const wrap = el('div', 'lt-rolls-editor');
        function rebuild() {
            wrap.innerHTML = '';
            if (raw.rolls != null && typeof raw.rolls === 'object') {
                const min = numInput(raw.rolls.min);
                const max = numInput(raw.rolls.max);
                const type = select([{ value: 'minecraft:uniform', label: 'uniform' }, { value: 'minecraft:constant', label: 'constant' }], raw.rolls.type || 'minecraft:uniform');
                function apply() {
                    raw.rolls = { min: min.value === '' ? undefined : Number(min.value), max: max.value === '' ? undefined : Number(max.value), type: type.value };
                    commitTreeQuiet();
                }
                min.addEventListener('change', apply); max.addEventListener('change', apply); type.addEventListener('change', apply);
                wrap.appendChild(min); wrap.appendChild(max); wrap.appendChild(type);
                const toNum = UI.btn(t('lts.tree.toNumber'), 'ghost small', () => { raw.rolls = 1; commitTreeQuiet(); });
                wrap.appendChild(toNum);
            } else {
                const n = numInput(raw.rolls === undefined ? 1 : raw.rolls);
                n.addEventListener('change', () => {
                    const v = n.value === '' ? 1 : Number(n.value);
                    if (v === 1) delete raw.rolls; else raw.rolls = v;
                    commitTreeQuiet();
                });
                wrap.appendChild(n);
                const toRange = UI.btn(t('lts.tree.toRange'), 'ghost small', () => {
                    const v = Number(raw.rolls === undefined ? 1 : raw.rolls) || 1;
                    raw.rolls = { min: v, max: v, type: 'minecraft:uniform' };
                    commitTreeQuiet();
                });
                wrap.appendChild(toRange);
            }
        }
        rebuild();
        return wrap;
    }

    function countEditor(node) {
        const info = IC.countInfo(node.raw);
        const fn = (node.raw.functions || []).find((f) => f.function === 'minecraft:set_count');
        const add = !!(fn && fn.add === true);
        const wrap = el('div', 'lt-inline');
        const min = numInput(info.min);
        const max = numInput(info.max);
        const addLabel = el('label', 'chk');
        const addBox = el('input');
        addBox.type = 'checkbox';
        addBox.checked = add;
        addLabel.appendChild(addBox);
        addLabel.appendChild(el('span', null, t('lts.comp.countAdd')));
        function apply() {
            const lo = min.value === '' ? null : Number(min.value);
            const hi = max.value === '' ? null : Number(max.value);
            const funcs = (node.raw.functions || []).filter((f) => f.function !== 'minecraft:set_count');
            if (lo !== null || hi !== null) {
                const a = lo === null ? (hi || 0) : lo;
                const b = hi === null ? a : hi;
                const count = a === b ? a : { min: Math.min(a, b), max: Math.max(a, b), type: 'minecraft:uniform' };
                funcs.push({ function: 'minecraft:set_count', count, add: addBox.checked });
            }
            if (funcs.length) node.raw.functions = funcs; else delete node.raw.functions;
            commitTreeQuiet();
        }
        min.addEventListener('change', apply);
        max.addEventListener('change', apply);
        addBox.addEventListener('change', apply);
        wrap.appendChild(el('span', null, t('lts.comp.countMin')));
        wrap.appendChild(min);
        wrap.appendChild(el('span', null, t('lts.comp.countMax')));
        wrap.appendChild(max);
        wrap.appendChild(addLabel);
        return wrap;
    }

    function renderInspector(tree) {
        const node = tree.byPath.get(S.treeSel) || tree.root;
        const card = el('div', 'card lt-inspector');
        const head = el('div', 'row');
        head.appendChild(el('h3', null, t('lts.tree.inspector')));
        head.appendChild(el('span', 'lt-badge ' + node.kind, node.kind === 'table' ? 'TABLE' : opLabel(node.kind)));
        card.appendChild(head);
        card.appendChild(el('div', 'lt-inspector-path', node.path));

        if (node.kind === 'table') {
            const typeIn = textInput(node.raw.type || '', 'minecraft:chest');
            typeIn.addEventListener('change', () => { node.raw.type = typeIn.value; commitTreeQuiet(); });
            card.appendChild(field(t('lts.tree.type'), typeIn));
            const seq = textInput(node.raw.random_sequence || '', 'namespace:path');
            seq.addEventListener('change', () => {
                if (seq.value.trim()) node.raw.random_sequence = seq.value.trim(); else delete node.raw.random_sequence;
                commitTreeQuiet();
            });
            card.appendChild(field('random_sequence', seq));
            card.appendChild(field(t('lts.tree.functions'), functionJsonArea(node)));
        } else if (node.kind === 'draw') {
            card.appendChild(field(t('lts.tree.rolls'), rollsEditor(node)));
            const bonus = numInput(node.raw.bonus_rolls);
            bonus.addEventListener('change', () => {
                if (bonus.value === '') delete node.raw.bonus_rolls; else node.raw.bonus_rolls = Number(bonus.value);
                commitTreeQuiet();
            });
            card.appendChild(field(t('lts.tree.bonus'), bonus));
            card.appendChild(field(t('lts.tree.conditions'), conditionJsonArea(node)));
            card.appendChild(field(t('lts.tree.functions'), functionJsonArea(node)));
            const st = S.stats && S.stats.pools[node.poolIndex];
            if (st) card.appendChild(el('div', 'note', t('lts.col.expected') + '：' + countText(st.expectedItemsPerTable) + ' · ' + t('lts.tree.rollsShort').replace('{r}', countText(st.expectedRolls))));
        } else if (TR.isCompositeKind(node.kind)) {
            card.appendChild(el('div', 'note', t('lts.tree.explain.' + node.kind)));
            card.appendChild(field(t('lts.tree.children'), el('span', null, String(node.children.length))));
            if (node.kind === 'first' || node.kind === 'untilFail') {
                card.appendChild(field(t('lts.tree.scenario'), renderScenarioControl(node)));
            }
            card.appendChild(field(t('lts.tree.conditions'), conditionJsonArea(node)));
            card.appendChild(el('div', 'note', t('lts.tree.noWeight')));
        } else {
            if (TR.isWeightedKind(node.kind)) {
                const w = numInput(node.raw.weight);
                w.addEventListener('change', () => {
                    if (w.value === '') delete node.raw.weight; else node.raw.weight = Number(w.value);
                    commitTreeQuiet();
                });
                card.appendChild(field(t('lts.tree.weight'), w));
                const q = numInput(node.raw.quality);
                q.addEventListener('change', () => {
                    if (q.value === '') delete node.raw.quality; else node.raw.quality = Number(q.value);
                    commitTreeQuiet();
                });
                card.appendChild(field(t('lts.tree.quality'), q));
            }
            if (node.kind === 'item') {
                const name = textInput(node.raw.name || '', 'item id', 'dtItems');
                name.addEventListener('change', () => { node.raw.name = name.value.trim(); commitTreeQuiet(); });
                name.addEventListener('input', () => validateItemId(name));
                validateItemId(name);
                card.appendChild(field(t('lts.tree.item'), name));
                card.appendChild(field(t('lts.tree.count'), countEditor(node)));
                if (topLevelKey(node)) {
                    const cb = componentButton(node);
                    if (cb) card.appendChild(cb);
                } else card.appendChild(el('div', 'note', t('lts.tree.nestedItem')));
            } else if (node.kind === 'ref') {
                const val = textInput(node.raw.value || '', 'namespace:path', null);
                val.addEventListener('change', () => { node.raw.value = val.value.trim(); commitTreeQuiet(); });
                card.appendChild(field(t('lts.tree.ref'), val));
                card.appendChild(el('div', 'note', t('lts.tree.refCount').replace('{n}', String(countRef(node.raw.value)))));
            } else if (node.kind === 'dynamic' || node.kind === 'tag') {
                const name = textInput(node.raw.name || '', 'name');
                name.addEventListener('change', () => { node.raw.name = name.value.trim(); commitTreeQuiet(); });
                card.appendChild(field('name', name));
                if (node.kind === 'tag') {
                    const label = el('label', 'chk');
                    const box = el('input'); box.type = 'checkbox'; box.checked = !!node.raw.expand;
                    label.appendChild(box); label.appendChild(el('span', null, 'expand'));
                    box.addEventListener('change', () => { node.raw.expand = box.checked; commitTreeQuiet(); });
                    card.appendChild(field('expand', label));
                }
            }
            card.appendChild(field(t('lts.tree.conditions'), conditionJsonArea(node)));
            card.appendChild(field(t('lts.tree.functions'), functionJsonArea(node)));
        }

        const ops = el('div', 'lt-toolbar');
        if (node.parent) {
            ops.appendChild(UI.btn('↑', 'ghost small', () => treeMove(node, -1), '上移'));
            ops.appendChild(UI.btn('↓', 'ghost small', () => treeMove(node, 1), '下移'));
            ops.appendChild(UI.btn('⧉', 'ghost small', () => treeDuplicate(node), t('lts.tree.dup')));
            ops.appendChild(UI.btn('✕', 'ghost small', () => treeDelete(node), t('lts.tree.del')));
        }
        if (node.kind === 'ref') ops.appendChild(refJumpButton(node));
        card.appendChild(ops);
        return card;
    }


    function renderTables() {
        const wrap = el('div');
        if (S.statsBlocked) wrap.appendChild(renderStatsBlockedBanner());
        wrap.appendChild(renderToolbar());
        wrap.appendChild(renderPools());
        wrap.appendChild(renderEntries());
        wrap.appendChild(renderFunctions());
        return wrap;
    }

    function renderToolbar() {
        const bar = el('div', 'lt-toolbar');
        bar.appendChild(UI.btn(t('lts.sortWeight'), 'ghost small', () => sortByWeight(), t('lts.sortWeightTip')));
        const intBtn = UI.btn(t('lts.integerize'), 'ghost small', () => integerizeAll(), t('lts.integerizeTip'));
        bar.appendChild(intBtn);
        bar.appendChild(UI.btn(t('lts.bulkAdd'), 'ghost small', () => bulkAdd(), t('lts.bulkAddTip')));
        bar.appendChild(UI.btn(t('lts.newNested'), 'ghost small', () => createNestedPool(), t('lts.newNestedTip')));
        const hint = el('span', 'lt-toolbar-note', t('lts.toolbarNote'));
        bar.appendChild(hint);
        return bar;
    }

    function makeTable(name, title, addLabel, onAdd, columns, rows, buildRow) {
        const wrap = el('div', 'card loot-table-card');
        const head = el('div', 'row');
        head.appendChild(el('h3', null, title));
        const addBtn = el('button', 'btn ghost small', addLabel);
        addBtn.addEventListener('click', onAdd);
        head.appendChild(addBtn);
        wrap.appendChild(head);
        const table = el('table', 'loot-table');
        const thead = el('thead');
        const tr = el('tr');
        const thEls = [];
        columns.forEach((col, ci) => {
            const th = el('th', null, typeof col === 'string' ? col : col.label);
            th.addEventListener('mousedown', (ev) => startResizeColumn(name, ci, thEls, ev));
            thEls.push(th);
            tr.appendChild(th);
        });
        thead.appendChild(tr);
        table.appendChild(thead);
        const savedWidths = (S.colWidths && S.colWidths[name]) || DEFAULT_WIDTHS[name];
        if (savedWidths) savedWidths.forEach((w, i) => { if (thEls[i] && w != null) thEls[i].style.width = w + 'px'; });
        const tbody = el('tbody');
        for (let i = 0; i < rows.length; i++) tbody.appendChild(buildRow(rows[i], i));
        table.appendChild(tbody);
        wrap.appendChild(table);
        return wrap;
    }

    function startResizeColumn(name, ci, thEls, ev) {
        ev.preventDefault();
        const th = thEls[ci];
        const startX = ev.clientX;
        const startWidth = th.offsetWidth;
        const onMove = (e) => {
            const w = Math.max(30, startWidth + (e.clientX - startX));
            th.style.width = w + 'px';
            if (!S.colWidths[name]) S.colWidths[name] = new Array(thEls.length);
            S.colWidths[name][ci] = w;
        };
        const onUp = () => {
            document.removeEventListener('mousemove', onMove);
            document.removeEventListener('mouseup', onUp);
        };
        document.addEventListener('mousemove', onMove);
        document.addEventListener('mouseup', onUp);
    }

    function rangeField(value, setter) {
        const td = el('td');
        if (value != null && typeof value === 'object') {
            const wrap = el('div', 'rolls-range');
            const min = numInput(value.min);
            const max = numInput(value.max);
            const type = select(
                [{ value: 'minecraft:uniform', label: 'uniform' }, { value: 'minecraft:constant', label: 'constant' }],
                value.type || 'minecraft:uniform');
            function apply() {
                setter({
                    min: min.value === '' ? undefined : parseFloat(min.value),
                    max: max.value === '' ? undefined : parseFloat(max.value),
                    type: type.value,
                });
            }
            min.addEventListener('input', apply);
            max.addEventListener('input', apply);
            type.addEventListener('change', apply);
            wrap.appendChild(min);
            wrap.appendChild(max);
            wrap.appendChild(type);
            td.appendChild(wrap);
        } else {
            const i = numInput(value);
            i.addEventListener('input', () => { setter(i.value === '' ? undefined : parseFloat(i.value)); });
            td.appendChild(i);
        }
        return td;
    }

    function renderPools() {
        return makeTable('pools', '池 (pools)', t('loottable.addPool'), () => addPool(),
            ['池#', 'rolls', 'bonus_rolls', 'conditions', t('lts.col.weight'), t('lts.col.expected'), '条目数', '操作'],
            S.layers.pools,
            (p) => {
                const tr = el('tr');
                tr.appendChild(el('td', null, String(p.pool_index)));
                tr.appendChild(rangeField(p.rolls, (v) => { p.rolls = v; }));
                const bonus = numInput(p.bonus_rolls);
                bonus.addEventListener('input', () => { p.bonus_rolls = (bonus.value === '' ? undefined : parseFloat(bonus.value)); });
                tr.appendChild(cell(bonus));
                const condBtn = el('button', 'btn ghost small', t('lts.tree.conditions'));
                condBtn.title = t('lts.tree.scenarioTip');
                condBtn.addEventListener('click', () => {
                    S.tab = 'tree';
                    S.treeSel = '$.pools[' + p.pool_index + ']';
                    render();
                });
                tr.appendChild(cell(condBtn));
                const st = S.stats && S.stats.pools[p.pool_index];
                tr.appendChild(el('td', 'lt-num', st ? frac(st.totalWeight) : '—'));
                tr.appendChild(el('td', 'lt-num', st ? countText(st.expectedItemsPerTable) : '—'));
                tr.appendChild(el('td', null, String(p.entry_count || 0)));
                const op = el('td', 'lt-ops');
                const intBtn = el('button', 'btn ghost small', '✂');
                intBtn.title = t('lts.integerizeTip');
                intBtn.addEventListener('click', () => integerizePool(p));
                const nestBtn = el('button', 'btn ghost small', '⤵');
                nestBtn.title = t('lts.newNestedTip');
                nestBtn.addEventListener('click', () => createNestedPool(p.pool_index));
                const del = el('button', 'btn ghost small', '✕');
                del.title = t('loottable.del');
                del.addEventListener('click', () => deletePool(p.pool_index));
                op.appendChild(intBtn);
                op.appendChild(nestBtn);
                op.appendChild(del);
                tr.appendChild(op);
                return tr;
            });
    }

    function renderEntries() {
        const columns = ['条目#', '池#', 'type', 'name / 子池', 'weight', t('lts.col.chance'), t('lts.col.tableExpected'), t('lts.col.functions'), t('lts.col.ops')];
        return makeTable('entries', '条目 (entries)', t('loottable.addEntry'), () => addEntry(), columns,
            S.layers.entries,
            (e, i) => {
                const tr = el('tr');
                tr.dataset.key = entryKey(e.pool_index, e.entry_index);
                if (S.selKey === tr.dataset.key) tr.classList.add('lt-row-sel');
                tr.appendChild(el('td', null, String(i)));
                const poolSel = select(Array.from({ length: S.layers.pools.length }, (_, pi) => ({ value: pi, label: String(pi) })), e.pool_index);
                poolSel.addEventListener('change', () => {
                    e.pool_index = parseInt(poolSel.value, 10);
                    S.selKey = entryKey(e.pool_index, e.entry_index);
                    reindex();
                    render();
                });
                tr.appendChild(cell(poolSel));
                const typeSel = select(ENTRY_TYPES.map((v) => ({ value: v, label: v })), e.type);
                typeSel.addEventListener('change', () => {
                    e.type = typeSel.value;
                    if (CHILD_TYPES.has(e.type) && !Array.isArray(e.children)) e.children = [];
                    if (e.type !== 'minecraft:item') delete e.name;
                    if (e.type !== 'minecraft:loot_table') delete e.value;
                    render();
                });
                tr.appendChild(cell(typeSel));
                tr.appendChild(renderEntryNameCell(e));
                const weight = numInput(e.weight, '1');
                if (e.weight != null && !Number.isInteger(Number(e.weight))) weight.classList.add('lt-input-warn');
                weight.addEventListener('input', () => {
                    e.weight = weight.value === '' ? undefined : Number(weight.value);
                    weight.classList.toggle('lt-input-warn', e.weight != null && !Number.isInteger(e.weight));
                });
                weight.addEventListener('change', () => render());
                tr.appendChild(cell(weight));
                const st = statsFor(e.pool_index, e.entry_index);
                const chanceTd = el('td', 'lt-num');
                if (st) {
                    chanceTd.appendChild(el('div', null, pct(st.selectChance, 3)));
                    chanceTd.appendChild(el('div', 'lt-sub', frac(st.selectChance)));
                } else chanceTd.textContent = '—';
                tr.appendChild(chanceTd);
                const expTd = el('td', 'lt-num');
                if (st) {
                    expTd.appendChild(el('div', null, countText(st.expectedCountPerTable)));
                    if (st.countMean != null && st.countMean.n !== 1n) expTd.appendChild(el('div', 'lt-sub', '×' + countText(st.countMean)));
                } else expTd.textContent = '—';
                tr.appendChild(expTd);
                const fnTd = el('td');
                fnTd.appendChild(el('span', null, String(e.function_count || 0)));
                tr.appendChild(fnTd);
                const op = el('td', 'lt-ops');
                const condBtn = el('button', 'btn ghost small', t('lts.tree.conditions'));
                condBtn.title = t('lts.tree.scenarioTip');
                condBtn.addEventListener('click', () => {
                    S.tab = 'tree';
                    S.treeSel = '$.pools[' + e.pool_index + '].entries[' + e.entry_index + ']';
                    render();
                });
                const dup = el('button', 'btn ghost small', '⧉');
                dup.title = t('lts.dupTip');
                dup.addEventListener('click', () => duplicateEntry(e));
                const wrapBtn = el('button', 'btn ghost small', '⤵');
                wrapBtn.title = t('lts.wrapTip');
                wrapBtn.addEventListener('click', () => wrapEntry(e));
                const del = el('button', 'btn ghost small', '✕');
                del.title = t('loottable.del');
                del.addEventListener('click', () => deleteEntry(e));
                op.appendChild(condBtn);
                op.appendChild(dup);
                op.appendChild(wrapBtn);
                op.appendChild(del);
                tr.appendChild(op);
                tr.addEventListener('click', (ev) => {
                    if (ev.target && ev.target.closest && ev.target.closest('input,select,button,textarea')) return;
                    S.selKey = entryKey(e.pool_index, e.entry_index);
                    S.compKey = S.selKey;
                    render();
                });
                return tr;
            });
    }

    function renderEntryNameCell(e) {
        const td = el('td');
        if (e.type === 'minecraft:item') {
            const name = textInput(e.name, 'item id', 'dtItems');
            name.addEventListener('input', () => { e.name = name.value; validateItemId(name); });
            name.addEventListener('change', () => render());
            validateItemId(name);
            td.appendChild(name);
            return td;
        }
        if (e.type === 'minecraft:loot_table') {
            const wrap = el('div', 'subpool-cell');
            const valInput = textInput(e.value, 'namespace:path', null);
            valInput.addEventListener('input', () => { e.value = valInput.value; });
            const jumpBtn = el('button', 'btn ghost small', '→');
            jumpBtn.title = t('loottable.jumpTip');
            jumpBtn.addEventListener('click', () => jumpToLootTable(e.value));
            wrap.appendChild(valInput);
            wrap.appendChild(jumpBtn);
            td.appendChild(wrap);
            return td;
        }
        if (CHILD_TYPES.has(e.type)) {
            const n = Array.isArray(e.children) ? e.children.length : 0;
            const wrap = el('div', 'subpool-cell');
            wrap.appendChild(el('span', 'muted', (e.type === 'minecraft:group' ? 'group' : e.type.replace('minecraft:', '')) + ' · ' + n + ' 子条目'));
            const edit = el('button', 'btn ghost small', t('lts.editChildren'));
            edit.addEventListener('click', () => editChildren(e));
            wrap.appendChild(edit);
            td.appendChild(wrap);
            return td;
        }
        td.appendChild(el('span', 'muted', e.type === 'minecraft:empty' ? '（空条目，占权重）' : '—'));
        return td;
    }

    function renderFunctions() {
        return makeTable('functions', '函数 (functions)', t('loottable.addFunction'), () => addFunction(),
            ['函数#', '条目#', 'function', '参数', '操作'],
            S.layers.functions,
            (f, i) => {
                const tr = el('tr');
                tr.appendChild(el('td', null, String(i)));
                const entries = S.layers.entries;
                const entryOpts = entries.map((e, ei) => ({ value: ei, label: (e.name || ('池' + e.pool_index + '-' + e.entry_index)) }));
                const entrySel = select(entryOpts, globalEntryIndexOf(f));
                entrySel.addEventListener('change', () => {
                    const e = entries[parseInt(entrySel.value, 10)];
                    if (e) { f.pool_index = e.pool_index; f.entry_index = e.entry_index; }
                    reindex(); render();
                });
                tr.appendChild(cell(entrySel));
                const fn = textInput(f.function, 'function name', 'dtFunctions');
                fn.addEventListener('input', () => { f.function = fn.value; });
                tr.appendChild(cell(fn));
                const params = textInput(JSON.stringify(getParams(f)), 'JSON 参数', null);
                params.addEventListener('input', () => {
                    const v = params.value.trim();
                    if (v === '') { setParams(f, {}); return; }
                    try { setParams(f, JSON.parse(v)); } catch { /* 保持原值 */ }
                });
                tr.appendChild(cell(params));
                const op = el('td', 'lt-ops');
                if (f.function === 'minecraft:set_components' || f.function === 'minecraft:set_nbt' || f.function === 'minecraft:set_name') {
                    const compBtn = el('button', 'btn ghost small', t('lts.tab.components'));
                    compBtn.title = t('lts.comp.title');
                    compBtn.addEventListener('click', () => {
                        S.selKey = entryKey(f.pool_index, f.entry_index);
                        S.compKey = S.selKey;
                        S.tab = 'components';
                        render();
                    });
                    op.appendChild(compBtn);
                }
                const del = el('button', 'btn ghost small', '✕');
                del.title = t('loottable.del');
                del.addEventListener('click', () => deleteFunction(f));
                op.appendChild(del);
                tr.appendChild(op);
                return tr;
            });
    }

    function globalEntryIndexOf(f) {
        const e = S.layers.entries.find((x) => x.pool_index === f.pool_index && x.entry_index === f.entry_index);
        return e ? S.layers.entries.indexOf(e) : -1;
    }

    function getParams(f) {
        const out = {};
        for (const k of Object.keys(f)) if (!ID_KEYS.includes(k)) out[k] = f[k];
        return out;
    }
    function setParams(f, params) {
        for (const k of Object.keys(f)) if (!ID_KEYS.includes(k)) delete f[k];
        for (const k of Object.keys(params)) f[k] = params[k];
    }

    // ---------- 增删改 ----------
    function addPool() {
        S.scenario = {};
        const pi = S.layers.pools.length;
        S.layers.pools.push({ rolls: 1, pool_index: pi, entry_count: 0 });
        reindex();
        render();
    }

    function targetPoolIndex() {
        const sel = selectedEntry();
        if (sel) return sel.pool_index;
        if (S.layers.pools.length) return S.layers.pools[S.layers.pools.length - 1].pool_index;
        return -1;
    }

    function addEntry() {
        S.scenario = {};
        const pi = targetPoolIndex();
        if (pi < 0) { statusMsg(t('lts.needPool'), false); return; }
        const n = S.layers.entries.filter((e) => e.pool_index === pi).length;
        S.layers.entries.push({ type: 'minecraft:item', pool_index: pi, entry_index: n, function_count: 0 });
        reindex();
        render();
    }

    function addFunction() {
        const e = selectedEntry() || S.layers.entries[S.layers.entries.length - 1];
        if (!e) { statusMsg(t('lts.needEntry'), false); return; }
        const n = S.layers.functions.filter((f) => f.pool_index === e.pool_index && f.entry_index === e.entry_index).length;
        S.layers.functions.push({ function: '', pool_index: e.pool_index, entry_index: e.entry_index, function_index: n });
        reindex();
        render();
    }

    function duplicateEntry(e) {
        S.scenario = {};
        const raw = LT.fromLayers(S.layers);
        const src = raw.pools[e.pool_index] && raw.pools[e.pool_index].entries[e.entry_index];
        if (!src) return;
        const clone = JSON.parse(JSON.stringify(src));
        const funcs = Array.isArray(clone.functions) ? clone.functions : [];
        delete clone.functions;
        const n = S.layers.entries.filter((x) => x.pool_index === e.pool_index).length;
        const row = Object.assign({}, clone, { pool_index: e.pool_index, entry_index: n, function_count: funcs.length });
        S.layers.entries.push(row);
        for (const f of funcs) S.layers.functions.push(Object.assign({}, f, { pool_index: e.pool_index, entry_index: n }));
        S.selKey = entryKey(e.pool_index, n);
        reindex();
        render();
    }

    function deletePool(pi) {
        if (!window.confirm(t('lts.confirmDeletePool'))) return;
        S.scenario = {};
        S.layers.pools = S.layers.pools.filter((p) => p.pool_index !== pi);
        S.layers.entries = S.layers.entries.filter((e) => e.pool_index !== pi);
        S.layers.functions = S.layers.functions.filter((f) => f.pool_index !== pi);
        S.selKey = null;
        reindex();
        render();
    }

    function deleteEntry(e) {
        S.scenario = {};
        S.layers.entries = S.layers.entries.filter((x) => x !== e);
        S.layers.functions = S.layers.functions.filter((f) => !(f.pool_index === e.pool_index && f.entry_index === e.entry_index));
        S.selKey = null;
        reindex();
        render();
    }

    function deleteFunction(f) {
        S.layers.functions = S.layers.functions.filter((x) => x !== f);
        reindex();
        render();
    }

    function sortByWeight() {
        S.scenario = {};
        const weightOfEntry = (e) => {
            if (e.type === 'minecraft:group' && Array.isArray(e.children)) {
                return e.children.reduce((s, ch) => LS.Frac.add(s, LS.weightOf(ch)), LS.ZERO);
            }
            return LS.weightOf(e);
        };
        const byPool = new Map();
        for (const e of S.layers.entries) {
            if (!byPool.has(e.pool_index)) byPool.set(e.pool_index, []);
            byPool.get(e.pool_index).push(e);
        }
        const flat = [];
        for (const p of S.layers.pools) {
            const list = byPool.get(p.pool_index) || [];
            list.sort((a, b) => LS.Frac.cmp(weightOfEntry(b), weightOfEntry(a)));
            flat.push(...list);
            byPool.delete(p.pool_index);
        }
        for (const list of byPool.values()) flat.push(...list);
        S.layers.entries = flat;
        reindex();
        render();
        statusMsg(t('lts.sortDone'));
    }

    function integerizePool(p) {
        // 层状结构里 pool 行不带 entries（条目在 S.layers.entries 里），这里拼一个临时池给它
        const entries = S.layers.entries.filter((e) => e.pool_index === p.pool_index);
        const r = LS.integerizePool({ entries });
        if (r.tooBig) { statusMsg(t('lts.weightTooBig'), false); return; }
        if (!r.changed) { statusMsg(t('lts.weightIntNone'), true); return; }
        reindex();
        render();
        statusMsg(t('lts.weightIntDone').replace('{n}', '1'));
    }

    function integerizeAll() {
        let n = 0;
        for (const p of S.layers.pools) {
            const entries = S.layers.entries.filter((e) => e.pool_index === p.pool_index);
            const r = LS.integerizePool({ entries });
            if (r.changed) n += 1;
        }
        reindex();
        render();
        statusMsg(n ? t('lts.weightIntDone').replace('{n}', String(n)) : t('lts.weightIntNone'), n > 0);
    }

    async function bulkAdd() {
        S.scenario = {};
        const text = await UI.openTextDialog({
            title: t('lts.bulkTitle'),
            label: t('lts.bulkLabel'),
            rows: 10,
            placeholder: 'minecraft:iron_ingot 10 12-16\nminecraft:diamond*3\nminecraft:stick',
            confirmLabel: t('lts.bulkConfirm'),
        });
        if (text === null) return;
        const parsed = LS.parseItemLines(text);
        const good = parsed.filter((x) => !x.error);
        if (!good.length) { statusMsg(t('lts.bulkNone'), false); return; }
        let pi = targetPoolIndex();
        if (pi < 0) {
            S.layers.pools.push({ rolls: 1, pool_index: 0, entry_count: 0 });
            pi = 0;
        }
        let idx = S.layers.entries.filter((e) => e.pool_index === pi).length;
        for (const it of good) {
            const entry = { type: 'minecraft:item', name: it.id, weight: it.weight, pool_index: pi, entry_index: idx, function_count: 0 };
            S.layers.entries.push(entry);
            if (it.count) {
                const count = it.count.min === it.count.max
                    ? it.count.min
                    : { min: it.count.min, max: it.count.max, type: 'minecraft:uniform' };
                S.layers.functions.push({ function: 'minecraft:set_count', count, add: false, pool_index: pi, entry_index: idx });
                entry.function_count = 1;
            }
            idx += 1;
        }
        reindex();
        render();
        statusMsg(t('lts.bulkDone').replace('{n}', String(good.length)));
    }

    async function wrapEntry(e) {
        S.scenario = {};
        const raw = LT.fromLayers(S.layers);
        const src = raw.pools[e.pool_index] && raw.pools[e.pool_index].entries[e.entry_index];
        if (!src) return;
        if (!window.confirm(t('lts.confirmWrap').replace('{name}', e.name || e.type))) return;
        const payload = { type: raw.type || 'minecraft:chest', pools: [{ rolls: 1, entries: [JSON.parse(JSON.stringify(src))] }] };
        const created = await createSubTableFile(payload, 'sub');
        if (!created) return;
        S.layers.functions = S.layers.functions.filter((f) => !(f.pool_index === e.pool_index && f.entry_index === e.entry_index));
        const replacement = {
            type: 'minecraft:loot_table',
            value: created.ref,
            weight: src.weight !== undefined ? src.weight : 1,
            pool_index: e.pool_index,
            entry_index: e.entry_index,
            function_count: 0,
        };
        const i = S.layers.entries.indexOf(e);
        if (i >= 0) S.layers.entries[i] = replacement;
        S.selKey = entryKey(e.pool_index, e.entry_index);
        reindex();
        render();
        statusMsg(t('lts.wrapDone').replace('{rel}', created.rel));
    }

    async function createNestedPool(poolIndex) {
        S.scenario = {};
        let pi = poolIndex;
        if (pi === undefined || pi === null) pi = targetPoolIndex();
        if (pi < 0) { statusMsg(t('lts.needPool'), false); return; }
        const type = LT.fromLayers(S.layers).type || 'minecraft:chest';
        const payload = {
            type,
            pools: [{ rolls: 1, entries: [{ type: 'minecraft:item', name: 'minecraft:stone', weight: 1 }] }],
        };
        const created = await createSubTableFile(payload, 'pool');
        if (!created) return;
        const n = S.layers.entries.filter((x) => x.pool_index === pi).length;
        S.layers.entries.push({ type: 'minecraft:loot_table', value: created.ref, weight: 1, pool_index: pi, entry_index: n, function_count: 0 });
        reindex();
        render();
        statusMsg(t('lts.newNestedDone').replace('{rel}', created.rel));
    }

    async function editChildren(e) {
        const text = await UI.openTextDialog({
            title: t('lts.childrenTitle'),
            label: t('lts.childrenLabel'),
            value: JSON.stringify(e.children || [], null, 2),
            rows: 14,
            confirmLabel: t('lts.childrenConfirm'),
            validate: (s) => {
                try {
                    const v = JSON.parse(s);
                    return Array.isArray(v) ? null : t('lts.childrenBad');
                } catch (err) { return String(err.message || err); }
            },
        });
        if (text === null) return;
        e.children = JSON.parse(text);
        render();
        statusMsg(t('lts.childrenSaved').replace('{n}', String(e.children.length)));
    }

    // ---------- 统计页 ----------
    function renderStats() {
        const wrap = el('div', 'lt-stats');
        if (S.statsError) {
            wrap.appendChild(el('div', 'card', t('lts.statsFail') + ' ' + S.statsError));
            return wrap;
        }
        if (S.statsBlocked) {
            wrap.appendChild(renderStatsBlockedBanner());
            return wrap;
        }
        if (!S.stats) {
            wrap.appendChild(el('div', 'card', t('lts.noStats')));
            return wrap;
        }
        if (S.statsScenario) {
            const sb = el('div', 'card lt-scenario-banner');
            sb.appendChild(el('div', 'lt-blocked-title', t('lts.tree.scenario')));
            const parts = Object.values(S.statsScenario.decisions).map((d) => d.kind === 'first' ? ('FIRST → ' + (d.winner === 'none' ? t('lts.tree.allFail') : '#' + (d.winner + 1))) : ('UNTIL → ' + t('lts.tree.passN').replace('{n}', String(d.passCount))));
            sb.appendChild(el('div', 'note', parts.join(' · ') + ' — ' + t('lts.tree.scenarioTip')));
            wrap.appendChild(sb);
        }
        const stats = S.stats;
        const missing = stats.refs.filter((r) => !S.refCache.get(r.ref));
        const uniqRefs = new Set(stats.refs.map((r) => r.ref));
        const summary = el('div', 'lt-summary');
        const chips = [
            [t('lts.summary.items'), countText(stats.totals.expectedItems)],
            [t('lts.summary.pools'), String(stats.pools.length)],
            [t('lts.summary.entries'), String(stats.pools.reduce((s, p) => s + p.entryCount, 0))],
            [t('lts.summary.kinds'), String(stats.items.length)],
            [t('lts.summary.refs'), uniqRefs.size + (missing.length ? ' (' + missing.length + ' 缺失)' : '')],
        ];
        for (const [k, v] of chips) {
            const c = el('div', 'lt-chip');
            c.appendChild(el('div', 'lt-chip-k', k));
            c.appendChild(el('div', 'lt-chip-v', v));
            summary.appendChild(c);
        }
        wrap.appendChild(summary);

        const bar = el('div', 'lt-toolbar');
        bar.appendChild(UI.btn(t('lts.refreshStats'), 'ghost small', () => render()));
        bar.appendChild(UI.btn(t('lts.copyStats'), 'ghost small', () => copyStats()));
        if (S.refsLoading) bar.appendChild(el('span', 'lt-toolbar-note', t('lts.refsLoading')));
        if (missing.length) bar.appendChild(el('span', 'lt-toolbar-note warn', t('lts.refsMissing').replace('{n}', String(missing.length))));
        if (stats.pools.some((p) => p.bonusMean.n !== 0n)) {
            bar.appendChild(el('span', 'lt-toolbar-note', t('lts.luckNote')));
        }
        wrap.appendChild(bar);

        const topItems = stats.items.slice(0, 12);
        const rest = stats.items.slice(12);
        const pieSlices = topItems.map((it) => ({ label: it.id, value: LS.Frac.toNumber(it.expected) }));
        if (rest.length) {
            pieSlices.push({ label: t('lts.other') + ' (' + rest.length + ')', value: rest.reduce((s, it) => s + LS.Frac.toNumber(it.expected), 0) });
        }
        const entryStats = [];
        for (const p of stats.pools) {
            for (const e of p.entries) {
                if (LS.Frac.toNumber(e.selectChance) > 0) {
                    entryStats.push({ label: 'P' + p.index + '·' + e.label, value: LS.Frac.toNumber(e.selectChance) * 100 });
                }
            }
        }
        entryStats.sort((a, b) => b.value - a.value);

        const charts = el('div', 'lt-charts');
        charts.appendChild(chartCard(t('lts.chart.pie'), CH.pieChart(pieSlices, { size: 230, emptyLabel: t('lts.noData') }), pieSlices, true));
        charts.appendChild(chartCard(t('lts.chart.barH'), CH.barChart(entryStats.slice(0, 12), {
            orientation: 'horizontal', width: 440, formatValue: (v) => Number(v.toFixed(2)) + '%', emptyLabel: t('lts.noData'),
        }), entryStats.slice(0, 12), false));
        wrap.appendChild(charts);

        const itemsSlices = topItems.map((it) => ({ label: it.id, value: LS.Frac.toNumber(it.expected) }));
        const vcard = el('div', 'card lt-chart-card');
        vcard.appendChild(el('h3', null, t('lts.chart.barV')));
        const vwrap = el('div', 'lt-chart-body');
        vwrap.innerHTML = CH.barChart(itemsSlices, { orientation: 'vertical', width: 760, height: 220, emptyLabel: t('lts.noData') });
        vcard.appendChild(vwrap);
        wrap.appendChild(vcard);

        wrap.appendChild(renderItemsTable(stats));
        wrap.appendChild(renderIssues(stats));
        return wrap;
    }

    function chartCard(title, svg, slices, withLegend) {
        const card = el('div', 'card lt-chart-card');
        card.appendChild(el('h3', null, title));
        const body = el('div', 'lt-chart-body' + (withLegend ? ' lt-chart-pie' : ''));
        body.innerHTML = svg;
        card.appendChild(body);
        if (!withLegend) return card;
        const legend = el('div', 'lt-legend');
        (slices || []).slice(0, 12).forEach((s, i) => {
            const row = el('div', 'lt-legend-row');
            const dot = el('span', 'lt-dot');
            dot.style.background = CH.PALETTE[i % CH.PALETTE.length];
            row.appendChild(dot);
            row.appendChild(el('span', 'lt-legend-label', String(s.label)));
            row.appendChild(el('span', 'lt-legend-val', String(Number(Number(s.value).toFixed(2)))));
            legend.appendChild(row);
        });
        card.appendChild(legend);
        return card;
    }

    function renderItemsTable(stats) {
        const card = el('div', 'card');
        card.appendChild(el('h3', null, t('lts.itemsTitle')));
        if (!stats.items.length) {
            card.appendChild(el('div', 'muted', t('lts.noData')));
            return card;
        }
        const table = el('table', 'lt-items-table');
        const thead = el('thead');
        const trh = el('tr');
        for (const h of [t('lts.col.item'), t('lts.col.perTable'), t('lts.col.share'), t('lts.col.sources')]) trh.appendChild(el('th', null, h));
        thead.appendChild(trh);
        table.appendChild(thead);
        const tbody = el('tbody');
        for (const it of stats.items) {
            const tr = el('tr');
            tr.appendChild(el('td', 'lt-item-id', it.id));
            const exp = el('td', 'lt-num');
            exp.appendChild(el('div', null, countText(it.expected)));
            exp.appendChild(el('div', 'lt-sub', frac(it.expected)));
            tr.appendChild(exp);
            const share = el('td', 'lt-num');
            share.appendChild(el('div', null, pct(it.share, 2)));
            const bar = el('div', 'lt-share-bar');
            const fill = el('div', 'lt-share-fill');
            fill.style.width = Math.max(1, Math.min(100, LS.Frac.toNumber(it.share) * 100)) + '%';
            bar.appendChild(fill);
            share.appendChild(bar);
            tr.appendChild(share);
            const src = el('td', 'lt-sources');
            for (const s of it.sources.slice(0, 3)) src.appendChild(el('div', null, s.path));
            if (it.sources.length > 3) src.appendChild(el('div', 'lt-sub', '… +' + (it.sources.length - 3)));
            tr.appendChild(src);
            tbody.appendChild(tr);
        }
        table.appendChild(tbody);
        card.appendChild(table);
        return card;
    }

    function renderIssues(stats) {
        const card = el('div', 'card');
        card.appendChild(el('h3', null, t('lts.issuesTitle')));
        if (!stats.issues.length) {
            card.appendChild(el('div', 'muted ok', t('lts.issueNone')));
            return card;
        }
        const list = el('div', 'lt-issues');
        for (const it of stats.issues.slice(0, 40)) {
            const row = el('div', 'lt-issue');
            row.appendChild(el('span', 'lt-issue-code', it.code));
            row.appendChild(el('span', 'lt-issue-path', it.path));
            row.appendChild(el('span', 'lt-issue-msg', it.message));
            list.appendChild(row);
        }
        if (stats.issues.length > 40) list.appendChild(el('div', 'muted', '… +' + (stats.issues.length - 40)));
        card.appendChild(list);
        return card;
    }

    async function copyStats() {
        if (!S.stats) return;
        const lines = ['# ' + S.rel, 'item\texpected\tshare'];
        for (const it of S.stats.items) {
            lines.push(it.id + '\t' + countText(it.expected) + '\t' + pct(it.share, 4));
        }
        const ok = await UI.copyText(lines.join('\n'));
        statusMsg(ok ? t('lts.copyStatsOk') : t('lts.copyFail'), ok);
    }

    // ---------- 组件页 ----------
    function renderComponents() {
        const wrap = el('div', 'lt-components');
        const entries = S.layers.entries;
        if (!entries.length) {
            wrap.appendChild(el('div', 'card', t('lts.needEntry')));
            return wrap;
        }
        let e = layerEntryByKey(S.compKey) || selectedEntry() || entries[0];
        if (!e) return wrap;
        S.compKey = entryKey(e.pool_index, e.entry_index);
        S.selKey = S.compKey;

        const head = el('div', 'lt-toolbar');
        head.appendChild(el('span', null, t('lts.comp.pick')));
        const sel = select(entries.map((x) => ({
            value: entryKey(x.pool_index, x.entry_index),
            label: 'P' + x.pool_index + ' · ' + (x.name || x.value || x.type) + ' #' + x.entry_index,
        })), S.compKey);
        sel.addEventListener('change', () => { S.compKey = sel.value; S.selKey = sel.value; render(); });
        head.appendChild(sel);
        if (e.type !== 'minecraft:item') head.appendChild(el('span', 'lt-toolbar-note warn', t('lts.comp.notItem')));
        wrap.appendChild(head);

        const like = entryLike(e);
        wrap.appendChild(renderPreview(e, like));
        const grid = el('div', 'lt-comp-grid');
        grid.appendChild(renderNameCard(e, like));
        grid.appendChild(renderLoreCard(e, like));
        wrap.appendChild(grid);
        wrap.appendChild(renderCountCard(e, like));
        wrap.appendChild(renderComponentTable(e, like));
        wrap.appendChild(renderRawCard(like));
        return wrap;
    }

    function renderPreview(e, like) {
        const p = IC.previewStack(like);
        const card = el('div', 'card lt-preview-card');
        card.appendChild(el('h3', null, t('lts.comp.preview')));
        const box = el('div', 'lt-preview');
        const slot = el('div', 'lt-preview-slot');
        slot.textContent = p.id ? p.id.slice(p.id.indexOf(':') + 1, p.id.indexOf(':') + 3).toUpperCase() : '??';
        box.appendChild(slot);
        const info = el('div', 'lt-preview-info');
        const name = el('div', 'lt-preview-name', p.name);
        if (p.color) name.style.color = p.color;
        if (p.italic) name.style.fontStyle = 'italic';
        info.appendChild(name);
        const meta = el('div', 'lt-preview-meta');
        meta.textContent = (p.id || '(未命名物品)') + ' ×' + p.count + ' · ' + p.componentCount + ' 个组件';
        info.appendChild(meta);
        for (const line of p.lore) info.appendChild(el('div', 'lt-preview-lore', line));
        if (p.enchantments.length) {
            info.appendChild(el('div', 'lt-preview-ench', '✦ ' + p.enchantments.map((en) => prettyId(en.id) + ' ' + IC.roman(en.level)).join(' · ')));
        }
        if (p.badges.length) {
            const badges = el('div', 'lt-badges');
            for (const b of p.badges) badges.appendChild(el('span', 'lt-badge', b));
            info.appendChild(badges);
        }
        box.appendChild(info);
        card.appendChild(box);
        if (p.legacyNbt) {
            const warn = el('div', 'lt-legacy');
            warn.appendChild(el('span', null, t('lts.comp.legacy')));
            const btn = UI.btn(t('lts.comp.migrate'), 'ghost small', () => migrateLegacy(e));
            warn.appendChild(btn);
            card.appendChild(warn);
        }
        return card;
    }

    function renderNameCard(e, like) {
        const card = el('div', 'card');
        card.appendChild(el('h3', null, t('lts.comp.name')));
        const cur = IC.getComponent(like, 'minecraft:custom_name');
        const nameVal = cur ? IC.textOf(cur.value) : '';
        const input = textInput(nameVal, t('lts.comp.namePh'), null);
        input.addEventListener('change', () => {
            const text = input.value.trim();
            if (!text) {
                IC.setComponent(like, 'minecraft:custom_name', undefined);
            } else {
                const obj = isObj(cur && cur.value) ? Object.assign({}, cur.value) : { text };
                obj.text = text;
                IC.setComponent(like, 'minecraft:custom_name', obj);
            }
            commitFunctions(e, like.functions);
            render();
        });
        card.appendChild(input);
        const colorSel = select(
            [{ value: '', label: t('lts.comp.colorDefault') }].concat(Object.keys(IC.MC_COLORS).map((c) => ({ value: c, label: c }))),
            isObj(cur && cur.value) && typeof cur.value.color === 'string' ? cur.value.color : '');
        colorSel.addEventListener('change', () => {
            const obj = isObj(cur && cur.value) ? Object.assign({}, cur.value) : { text: input.value || '名称' };
            if (colorSel.value) obj.color = colorSel.value; else delete obj.color;
            IC.setComponent(like, 'minecraft:custom_name', obj);
            commitFunctions(e, like.functions);
            render();
        });
        card.appendChild(colorSel);
        return card;
    }

    function renderLoreCard(e, like) {
        const card = el('div', 'card');
        card.appendChild(el('h3', null, t('lts.comp.lore')));
        const cur = IC.getComponent(like, 'minecraft:lore');
        const ta = el('textarea', 'lt-lore-input');
        ta.rows = 4;
        ta.value = cur ? IC.loreLines(cur.value).join('\n') : '';
        ta.placeholder = t('lts.comp.lorePh');
        ta.addEventListener('change', () => {
            const lines = ta.value.split(/\r?\n/).map((s) => s.trim()).filter(Boolean);
            if (!lines.length) IC.setComponent(like, 'minecraft:lore', undefined);
            else IC.setComponent(like, 'minecraft:lore', lines.map((s) => ({ text: s, italic: false })));
            commitFunctions(e, like.functions);
            render();
        });
        card.appendChild(ta);
        return card;
    }

    function renderCountCard(e, like) {
        const card = el('div', 'card');
        card.appendChild(el('h3', null, t('lts.comp.count')));
        const info = IC.countInfo(like);
        const fn = like.functions.find((f) => f.function === 'minecraft:set_count');
        const add = !!(fn && fn.add === true);
        const row = el('div', 'lt-inline');
        const min = numInput(info.min);
        const max = numInput(info.max);
        row.appendChild(el('span', null, t('lts.comp.countMin')));
        row.appendChild(min);
        row.appendChild(el('span', null, t('lts.comp.countMax')));
        row.appendChild(max);
        const addLabel = el('label', 'chk');
        const addBox = el('input');
        addBox.type = 'checkbox';
        addBox.checked = add;
        addLabel.appendChild(addBox);
        addLabel.appendChild(el('span', null, t('lts.comp.countAdd')));
        row.appendChild(addLabel);
        function apply() {
            const lo = min.value === '' ? null : parseInt(min.value, 10);
            const hi = max.value === '' ? null : parseInt(max.value, 10);
            const funcs = like.functions.filter((f) => f.function !== 'minecraft:set_count');
            if (lo !== null || hi !== null) {
                const a = lo === null ? (hi || 0) : lo;
                const b = hi === null ? a : hi;
                const count = a === b ? a : { min: Math.min(a, b), max: Math.max(a, b), type: 'minecraft:uniform' };
                funcs.push({ function: 'minecraft:set_count', count, add: addBox.checked });
            }
            like.functions = funcs;
            commitFunctions(e, like.functions);
            render();
        }
        min.addEventListener('change', apply);
        max.addEventListener('change', apply);
        addBox.addEventListener('change', apply);
        card.appendChild(row);
        card.appendChild(el('div', 'note', t('lts.comp.countNote')));
        return card;
    }

    function renderComponentTable(e, like) {
        const card = el('div', 'card');
        const head = el('div', 'row');
        head.appendChild(el('h3', null, t('lts.comp.components')));
        const addSel = select(IC.COMPONENT_LIBRARY.map((c) => ({ value: c.id, label: IC.labelFor(c.id, lang()) + ' · ' + c.id })), IC.COMPONENT_LIBRARY[0].id);
        head.appendChild(addSel);
        const addBtn = el('button', 'btn ghost small', t('lts.comp.add'));
        addBtn.addEventListener('click', () => {
            const id = addSel.value;
            IC.setComponent(like, id, IC.sampleFor(id));
            commitFunctions(e, like.functions);
            render();
        });
        head.appendChild(addBtn);
        card.appendChild(head);
        const comps = IC.readComponents(like).components;
        if (!comps.length) {
            card.appendChild(el('div', 'muted', t('lts.comp.empty')));
            return card;
        }
        const table = el('table', 'lt-comp-table');
        const thead = el('thead');
        const trh = el('tr');
        for (const h of [t('lts.col.item'), t('lts.comp.value'), t('lts.comp.source'), t('lts.col.ops')]) trh.appendChild(el('th', null, h));
        thead.appendChild(trh);
        table.appendChild(thead);
        const tbody = el('tbody');
        for (const c of comps) {
            const tr = el('tr');
            tr.appendChild(el('td', 'lt-item-id', c.id));
            tr.appendChild(el('td', 'lt-comp-val', JSON.stringify(c.value)));
            tr.appendChild(el('td', 'lt-sub', c.source));
            const op = el('td', 'lt-ops');
            const edit = el('button', 'btn ghost small', t('lts.comp.edit'));
            edit.addEventListener('click', async () => {
                const text = await UI.openTextDialog({
                    title: c.id,
                    label: t('lts.comp.valueLabel'),
                    value: JSON.stringify(c.value, null, 2),
                    rows: 10,
                    validate: (s) => {
                        const r = IC.parseComponentInput(c.id, s);
                        return r.ok ? null : r.error;
                    },
                });
                if (text === null) return;
                const r = IC.parseComponentInput(c.id, text);
                if (!r.ok) { statusMsg(t('lts.comp.invalid') + ' ' + r.error, false); return; }
                IC.setComponent(like, c.id, r.value);
                commitFunctions(e, like.functions);
                render();
            });
            const del = el('button', 'btn ghost small', '✕');
            del.title = t('lts.comp.remove');
            del.addEventListener('click', () => {
                if (!window.confirm(t('lts.comp.removeConfirm').replace('{id}', c.id))) return;
                IC.setComponent(like, c.id, undefined);
                commitFunctions(e, like.functions);
                render();
            });
            op.appendChild(edit);
            op.appendChild(del);
            tr.appendChild(op);
            tbody.appendChild(tr);
        }
        table.appendChild(tbody);
        card.appendChild(table);
        return card;
    }

    function renderRawCard(like) {
        const card = el('div', 'card');
        const head = el('div', 'row');
        head.appendChild(el('h3', null, t('lts.comp.raw')));
        const copy = UI.btn(t('lts.comp.copy'), 'ghost small', async () => {
            const ok = await UI.copyText(JSON.stringify(IC.componentObject(like), null, 2));
            statusMsg(ok ? t('lts.comp.copied') : t('lts.copyFail'), ok);
        });
        head.appendChild(copy);
        card.appendChild(head);
        const pre = el('pre', 'out');
        pre.style.display = 'block';
        pre.textContent = JSON.stringify(IC.componentObject(like), null, 2);
        card.appendChild(pre);
        return card;
    }

    function migrateLegacy(entry) {
        const like = entryLike(entry);
        const r = IC.migrateLegacyNbt(like);
        commitFunctions(entry, like.functions);
        render();
        statusMsg(t('lts.comp.migrated').replace('{n}', String(r.migrated)), r.migrated > 0);
    }

    // ---------- 子池跳转 ----------
    async function jumpToLootTable(value) {
        if (!value) { statusMsg(t('loottable.noSubpool'), false); return; }
        const rel = refToRel(value);
        if (!rel) { statusMsg('无法解析子池引用: ' + value, false); return; }
        reindex();
        const currentJson = JSON.stringify(LT.fromLayers(S.layers));
        S.history.push({ pack: S.pack, rel: S.rel, json: currentJson });
        let res;
        try { res = await window.api.readLootTable(S.pack.dir, rel); } catch (e) { res = { ok: false, error: String(e.message || e) }; }
        if (!res || !res.ok) {
            S.history.pop();
            const targetRel = refToRel(value);
            if (targetRel && window.confirm(t('lts.createMissing').replace('{ref}', value))) {
                const payload = { type: 'minecraft:chest', pools: [] };
                const created = await createSubTableFile(payload, null, targetRel);
                if (created) open({ pack: S.pack, rel: created.rel, json: JSON.stringify(payload, null, 2), mode: 'jump' });
                return;
            }
            statusMsg('无法跳转到子池 ' + value + ': ' + (res && res.error), false);
            return;
        }
        open({ pack: S.pack, rel, json: res.data.content, mode: 'jump' });
    }

    function doBack() {
        if (!S.history.length) return;
        const prev = S.history.pop();
        open({ pack: prev.pack, rel: prev.rel, json: prev.json, mode: 'back' });
    }

    // ---------- 保存 / 对照 ----------
    async function doSave() {
        if (S.tab === 'tree') commitTreeQuiet();
        reindex();
        const recomp = LT.fromLayers(S.layers);
        const content = JSON.stringify(recomp, null, 2);
        try {
            const res = await window.api.saveLootTable(S.pack.dir, S.rel, content);
            if (!res || !res.ok) { statusMsg('保存失败: ' + (res && res.error), false); return; }
            const ref = relToRef(S.rel);
            if (ref) S.refCache.set(ref, recomp);
            statusMsg('已保存 ' + S.rel, true);
            if (S.handlers.onListChanged) S.handlers.onListChanged();
        } catch (e) {
            statusMsg('保存失败: ' + String(e.message || e), false);
        }
    }

    function doCompare() {
        if (S.tab === 'tree') commitTreeQuiet();
        reindex();
        const recomp = LT.fromLayers(S.layers);
        let orig;
        try { orig = JSON.parse(S.original); } catch { statusMsg('原 JSON 无法解析', false); return; }
        const diff = LT.diffLootTable(orig, recomp);
        const diffEl = document.getElementById('lootTableDiff');
        const statusEl = document.getElementById('lootTableStatus');
        const rt = LT.verifyRoundTrip(recomp);
        if (diff.length === 0) {
            statusEl.textContent = t('loottable.diffEmpty');
            diffEl.textContent = t('loottable.diffEmpty');
        } else {
            diffEl.textContent = diff.map((d) => d.path + ':\n  原: ' + JSON.stringify(d.a) + '\n  新: ' + JSON.stringify(d.b)).join('\n---\n');
            statusEl.textContent = '共 ' + diff.length + ' 处差异';
        }
        diffEl.style.display = 'block';
        if (rt.length > 0) statusMsg('注意：round-trip 不是无损（' + rt.length + ' 处差异）', false);
    }

    /** 删除当前掉落表文件；不自动清理其它表里的引用（确认框里明确警告）。 */
    async function deleteCurrentTable() {
        if (!S.pack || !S.rel) return;
        const rel = S.rel;
        if (!window.confirm(t('lts.deleteTableConfirm').replace('{rel}', rel))) return;
        let res;
        try {
            res = await window.api.deleteLootTable(S.pack.dir, rel);
        } catch (e) {
            res = { ok: false, error: String(e.message || e) };
        }
        if (!res || !res.ok) {
            statusMsg(t('lts.deleteTableFail').replace('{error}', (res && res.error) || ''), false);
            return;
        }
        const ref = relToRef(rel);
        if (ref) S.refCache.delete(ref);
        S.knownRels.delete(rel);
        const hadHistory = S.history.length > 0;
        if (hadHistory) doBack();
        else {
            close();
            if (S.handlers.onListChanged) S.handlers.onListChanged();
        }
        statusMsg(t('lts.deleteTableDone').replace('{rel}', rel), true);
    }

    // ---------- 生命周期 ----------
    function open({ pack, rel, json, mode }) {
        const packChanged = !S.pack || S.pack.dir !== pack.dir;
        if (packChanged) {
            S.refCache = new Map();
            S.knownRels = new Set();
        }
        S.pack = pack;
        S.rel = rel;
        S.original = json;
        const parsed = JSON.parse(json);
        S.layers = LT.toLayers(parsed);
        const selfRef = relToRef(rel);
        if (selfRef) S.refCache.set(selfRef, parsed);
        S.active = true;
        S.tab = 'tree';
        S.selKey = null;
        S.compKey = null;
        S.treeSel = '$';
        S.collapsed = new Set();
        S.expandedRefs = new Set();
        S.nestedRefs = new Set();
        S.scenario = {};
        S.statsBlocked = null;
        S.statsScenario = null;
        S.refToken += 1;
        S.refsLoading = false;
        if (mode !== 'jump' && mode !== 'back') S.history = [];
        render();
        if (window.applyEditorVisibility) window.applyEditorVisibility();
        loadKnownRels();
        ensureRefs();
    }

    async function loadKnownRels() {
        try {
            const res = await window.api.listLootTables(S.pack.dir);
            if (res && res.ok) for (const x of (res.data || [])) S.knownRels.add(x.rel);
        } catch { /* 列表只用于避让文件名，失败不影响编辑 */ }
    }

    function close() {
        S.active = false;
        S.layers = null;
        S.tree = null;
        S.history = [];
        S.selKey = null;
        S.compKey = null;
        S.treeSel = '$';
        S.scenario = {};
        S.expandedRefs = new Set();
        S.nestedRefs = new Set();
        S.refToken += 1;
        const container = document.getElementById('lootTableEditorContent');
        if (container) container.innerHTML = '';
    }

    function hasActiveTab() { return S.active; }

    function init(cb) { S.handlers = cb || {}; }

    return { init, open, close, hasActiveTab };
})();
