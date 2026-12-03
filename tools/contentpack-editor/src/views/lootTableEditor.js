// lootTableEditor.js - 右栏：掉落表图形化编辑器（层状：池 / 条目 / 函数 三张表）
// 数据源：pack 内 data/<ns>/loot_table/**/*.json（正式包，无暂存区）
// 核心：window.LT（src/core/lootTable.js）— toLayers / fromLayers / diffLootTable / verifyRoundTrip
// 保存：直写正式包（saveLootTable），不经暂存区
// 暴露 window.LootTableEditor.open({pack, rel, json}) / close() / hasActiveTab() / init({onListChanged})

window.LootTableEditor = (function () {
    'use strict';
    const t = (k) => (window.I18n ? window.I18n.t(k) : k);
    const LT = window.LT;

    const COMMON_ITEMS = [
        'quark:ancient_tome', 'minecraft:enchanted_book', 'minecraft:book', 'minecraft:stick',
        'minecraft:iron_ingot', 'minecraft:gold_ingot', 'minecraft:diamond', 'minecraft:emerald',
        'minecraft:quartz', 'minecraft:obsidian', 'minecraft:coal', 'minecraft:bone',
    ];
    const COMMON_FUNCTIONS = [
        'quark:tome_enchant', 'minecraft:enchant', 'minecraft:apply_enchant', 'minecraft:set_nbt',
        'minecraft:repair', 'minecraft:apply', 'minecraft:filter', 'minecraft:keep_loot',
        'minecraft:remove', 'minecraft:set_count',
    ];

    const ID_KEYS = ['function', 'pool_index', 'entry_index', 'function_index'];

    const S = {
        pack: null,
        rel: null,
        original: null,   // 原始 JSON 字符串
        layers: null,     // 当前层状结构（唯一数据源）
        active: false,
        history: [],      // 子池跳转栈：[{pack, rel, json}]（保留已编辑状态）
        colWidths: {},    // 按表名保存列宽 {pools:[...], entries:[...], functions:[...]}
        handlers: { onListChanged: null },
    };

    // ---------- 小工具 ----------
    function el(tag, cls, text) {
        const e = document.createElement(tag);
        if (cls) e.className = cls;
        if (text !== undefined) e.textContent = text;
        return e;
    }

    // 把一个控件包进 <td>。表头列与数据列必须一一对应，控件必须放进单元格内，
    // 否则它直接挂在 <tr> 上、既不成列、宽度也调不到。
    function cell(input) {
        const td = el('td');
        td.appendChild(input);
        return td;
    }

    function numInput(value) {
        const i = el('input', 'f-input');
        i.type = 'number';
        i.value = value == null ? '' : String(value);
        return i;
    }

    // rolls/bonus_rolls 在本包里两种形态都出现：数字（514 处）或 {min,max,type} 对象（35 处）。
    // 数字 → 单个数字输入；对象 → min/max/type 三字段，回写时保持对象结构，保证 round-trip 无损。
    function rangeField(value, setter) {
        const cell = el('td');
        if (value != null && typeof value === 'object') {
            const wrap = el('div', 'rolls-range');
            const min = numInput(value.min);
            const max = numInput(value.max);
            const type = select(
                [{ value: 'minecraft:uniform', label: 'minecraft:uniform' }, { value: 'minecraft:constant', label: 'minecraft:constant' }],
                value.type);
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
            cell.appendChild(wrap);
        } else {
            const i = numInput(value);
            i.addEventListener('input', () => { setter(i.value === '' ? undefined : parseFloat(i.value)); });
            cell.appendChild(i);
        }
        return cell;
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
    }

    // 参数 = function 对象中除 identity 字段（function/pool_index/entry_index/function_index）外的全部键
    function getParams(f) {
        const out = {};
        for (const k of Object.keys(f)) if (!ID_KEYS.includes(k)) out[k] = f[k];
        return out;
    }
    function setParams(f, params) {
        for (const k of Object.keys(f)) if (!ID_KEYS.includes(k)) delete f[k];
        for (const k of Object.keys(params)) f[k] = params[k];
    }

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
    }

    // ---------- reindex：增删/移动后让索引与 fromLayers 的语义一致 ----------
    function reindex() {
        // 1) 把每个 function 解析到它对应的 entry 对象（按当前 pool_index+entry_index）
        const entryByIndex = {};
        for (const e of S.layers.entries) entryByIndex[e.pool_index + ':' + e.entry_index] = e;
        const fnToEntry = new Map();
        for (const f of S.layers.functions) {
            const entry = entryByIndex[f.pool_index + ':' + f.entry_index];
            if (entry) fnToEntry.set(f, entry);
        }
        // 2) 按池内顺序重算 entry_index
        const entriesByPool = {};
        for (const e of S.layers.entries) (entriesByPool[e.pool_index] = entriesByPool[e.pool_index] || []).push(e);
        for (const pi of Object.keys(entriesByPool)) entriesByPool[pi].forEach((e, i) => { e.entry_index = i; });
        // 3) 把 function 的 entry_index 更新到对应 entry 的新索引
        for (const [f, entry] of fnToEntry) f.entry_index = entry.entry_index;
        // 4) 按 entry 内顺序重算 function_index
        const functionsByEntry = {};
        for (const f of S.layers.functions) (functionsByEntry[f.pool_index + ':' + f.entry_index] = functionsByEntry[f.pool_index + ':' + f.entry_index] || []).push(f);
        for (const key of Object.keys(functionsByEntry)) functionsByEntry[key].forEach((f, i) => { f.function_index = i; });
        // 5) 派生计数
        const entryCount = {};
        for (const e of S.layers.entries) entryCount[e.pool_index] = (entryCount[e.pool_index] || 0) + 1;
        for (const p of S.layers.pools) p.entry_count = entryCount[p.pool_index] || 0;
        const funcCount = {};
        for (const f of S.layers.functions) funcCount[f.pool_index + ':' + f.entry_index] = (funcCount[f.pool_index + ':' + f.entry_index] || 0) + 1;
        for (const e of S.layers.entries) e.function_count = funcCount[e.pool_index + ':' + e.entry_index] || 0;
    }

    // ---------- 渲染 ----------
    function render() {
        const container = document.getElementById('lootTableEditorContent');
        if (!container) return;
        container.innerHTML = '';
        ensureDatalists();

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
        actions.appendChild(backBtn);
        actions.appendChild(saveBtn);
        actions.appendChild(compareBtn);
        header.appendChild(actions);
        container.appendChild(header);

        container.appendChild(renderPools());
        container.appendChild(renderEntries());
        container.appendChild(renderFunctions());

        const status = el('div', 'status');
        status.id = 'lootTableStatus';
        status.textContent = '';
        container.appendChild(status);
        const diff = el('pre', 'out');
        diff.id = 'lootTableDiff';
        diff.style.display = 'none';
        container.appendChild(diff);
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
            const th = el('th', null, col);
            // 整个表头都可拖拽调列宽（固定表布局下，首行 th 的宽即决定列宽）
            th.addEventListener('mousedown', (ev) => startResizeColumn(name, ci, thEls, ev));
            thEls.push(th);
            tr.appendChild(th);
        });
        thead.appendChild(tr);
        table.appendChild(thead);
        // 恢复上次保存的列宽
        const savedWidths = S.colWidths && S.colWidths[name];
        if (savedWidths) savedWidths.forEach((w, i) => { if (thEls[i] && w != null) thEls[i].style.width = w + 'px'; });
        const tbody = el('tbody');
        for (let i = 0; i < rows.length; i++) tbody.appendChild(buildRow(rows[i], i));
        table.appendChild(tbody);
        wrap.appendChild(table);
        return wrap;
    }

    // 拖动表头调整该列宽度，并记住到 S.colWidths（下次重渲染恢复）
    function startResizeColumn(name, ci, thEls, ev) {
        ev.preventDefault();
        const th = thEls[ci];
        const startX = ev.clientX;
        const startWidth = th.offsetWidth;
        const onMove = (e) => {
            const w = Math.max(30, startWidth + (e.clientX - startX));
            th.style.width = w + 'px';
            if (!S.colWidths) S.colWidths = {};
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

    function renderPools() {
        return makeTable('pools', '池 (pools)', t('loottable.addPool'), () => addPool(),
            ['池#', 'rolls', 'bonus_rolls', 'random_chance', '条目数', '操作'],
            S.layers.pools,
            (p) => {
                const tr = el('tr');
                tr.appendChild(el('td', null, String(p.pool_index)));
                tr.appendChild(rangeField(p.rolls, (v) => { p.rolls = v; }));
                const bonus = numInput(p.bonus_rolls);
                bonus.addEventListener('input', () => { p.bonus_rolls = (bonus.value === '' ? undefined : parseFloat(bonus.value)); });
                tr.appendChild(cell(bonus));
                const chance = numInput(p.random_chance);
                chance.addEventListener('input', () => { p.random_chance = (chance.value === '' ? undefined : parseFloat(chance.value)); });
                tr.appendChild(cell(chance));
                tr.appendChild(el('td', null, String(p.entry_count || 0)));
                const op = el('td');
                const del = el('button', 'btn ghost small', t('loottable.del'));
                del.addEventListener('click', () => deletePool(p.pool_index));
                op.appendChild(del);
                tr.appendChild(op);
                return tr;
            });
    }

    function renderEntries() {
        return makeTable('entries', '条目 (entries)', t('loottable.addEntry'), () => addEntry(),
            ['条目#', '池#', 'type', 'name', '子池', 'weight', 'random_chance', 'bonus_rolls', '函数数', '操作'],
            S.layers.entries,
            (e, i) => {
                const tr = el('tr');
                tr.appendChild(el('td', null, String(i)));
                const poolSel = select(Array.from({ length: S.layers.pools.length }, (_, pi) => ({ value: pi, label: String(pi) })), e.pool_index);
                poolSel.addEventListener('change', () => { e.pool_index = parseInt(poolSel.value, 10); reindex(); render(); });
                tr.appendChild(cell(poolSel));
                const typeSel = select(
                    [
                        { value: 'minecraft:item', label: 'minecraft:item' },
                        { value: 'minecraft:group', label: 'minecraft:group' },
                        { value: 'minecraft:loot_table', label: 'minecraft:loot_table' },
                        { value: 'minecraft:empty', label: 'minecraft:empty' },
                    ],
                    e.type);
                typeSel.addEventListener('change', () => { e.type = typeSel.value; });
                tr.appendChild(cell(typeSel));
                const name = textInput(e.name, 'item / group id', 'dtItems');
                name.addEventListener('input', () => { e.name = name.value; });
                tr.appendChild(cell(name));
                // 子池：loot_table 条目用 value 字段引用另一张掉落表，可编辑 value、可点击跳转
                const valCell = el('td');
                if (e.type === 'minecraft:loot_table') {
                    const wrap = el('div', 'subpool-cell');
                    const valInput = textInput(e.value, 'namespace:path', null);
                    valInput.addEventListener('input', () => { e.value = valInput.value; });
                    const jumpBtn = el('button', 'btn ghost small', '→');
                    jumpBtn.title = t('loottable.jumpTip');
                    jumpBtn.addEventListener('click', () => jumpToLootTable(e.value));
                    wrap.appendChild(valInput);
                    wrap.appendChild(jumpBtn);
                    valCell.appendChild(wrap);
                } else {
                    valCell.appendChild(el('span', 'muted', ''));
                }
                tr.appendChild(valCell);
                const weight = numInput(e.weight);
                weight.addEventListener('input', () => { e.weight = (weight.value === '' ? undefined : parseFloat(weight.value)); });
                tr.appendChild(cell(weight));
                const chance = numInput(e.random_chance);
                chance.addEventListener('input', () => { e.random_chance = (chance.value === '' ? undefined : parseFloat(chance.value)); });
                tr.appendChild(cell(chance));
                const bonus = numInput(e.bonus_rolls);
                bonus.addEventListener('input', () => { e.bonus_rolls = (bonus.value === '' ? undefined : parseFloat(bonus.value)); });
                tr.appendChild(cell(bonus));
                tr.appendChild(el('td', null, String(e.function_count || 0)));
                const op = el('td');
                const del = el('button', 'btn ghost small', t('loottable.del'));
                del.addEventListener('click', () => deleteEntry(i));
                op.appendChild(del);
                tr.appendChild(op);
                return tr;
            });
    }

    function globalEntryIndexOf(f) {
        const e = S.layers.entries.find((e) => e.pool_index === f.pool_index && e.entry_index === f.entry_index);
        return e ? S.layers.entries.indexOf(e) : -1;
    }

    function renderFunctions() {
        return makeTable('functions', '函数 (functions)', t('loottable.addFunction'), () => addFunction(),
            ['函数#', '条目#', 'function', '参数', '操作'],
            S.layers.functions,
            (f, i) => {
                const tr = el('tr');
                tr.appendChild(el('td', null, String(i)));
                // 条目选择：按全局条目序号 0..entries.length-1 列出；选中后同步 pool_index + entry_index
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
                const op = el('td');
                const del = el('button', 'btn ghost small', t('loottable.del'));
                del.addEventListener('click', () => deleteFunction(i));
                op.appendChild(del);
                tr.appendChild(op);
                return tr;
            });
    }

    // ---------- 增删（级联删除 + reindex） ----------
    function addPool() {
        const pi = S.layers.pools.length;
        S.layers.pools.push({ rolls: 1, pool_index: pi, entry_count: 0 });
        reindex();
        render();
    }
    function addEntry() {
        const pi = S.layers.pools.length - 1;
        if (pi < 0) { statusMsg('请先添加一个池', false); return; }
        const entryCount = S.layers.entries.filter((e) => e.pool_index === pi).length;
        S.layers.entries.push({ type: 'minecraft:item', pool_index: pi, entry_index: entryCount, function_count: 0 });
        reindex();
        render();
    }
    function addFunction() {
        const lastEntry = S.layers.entries[S.layers.entries.length - 1];
        if (!lastEntry) { statusMsg('请先添加一个条目', false); return; }
        const funcCount = S.layers.functions.filter((f) => f.pool_index === lastEntry.pool_index && f.entry_index === lastEntry.entry_index).length;
        S.layers.functions.push({ function: '', pool_index: lastEntry.pool_index, entry_index: lastEntry.entry_index, function_index: funcCount });
        reindex();
        render();
    }
    function deletePool(pi) {
        S.layers.pools = S.layers.pools.filter((p) => p.pool_index !== pi);
        S.layers.entries = S.layers.entries.filter((e) => e.pool_index !== pi);
        S.layers.functions = S.layers.functions.filter((f) => f.pool_index !== pi);
        reindex();
        render();
    }
    function deleteEntry(globalIndex) {
        const e = S.layers.entries[globalIndex];
        if (!e) return;
        S.layers.entries = S.layers.entries.filter((x) => x !== e);
        S.layers.functions = S.layers.functions.filter((f) => !(f.pool_index === e.pool_index && f.entry_index === e.entry_index));
        reindex();
        render();
    }
    function deleteFunction(globalIndex) {
        const f = S.layers.functions[globalIndex];
        if (!f) return;
        S.layers.functions = S.layers.functions.filter((x) => x !== f);
        reindex();
        render();
    }

    // ---------- 子池跳转（loot_table 条目 value → 另一张掉落表） ----------
    async function jumpToLootTable(value) {
        if (!value) { statusMsg(t('loottable.noSubpool'), false); return; }
        const idx = value.indexOf(':');
        const ns = idx < 0 ? value : value.slice(0, idx);
        const p = idx < 0 ? '' : value.slice(idx + 1);
        const rel = 'data/' + ns + '/loot_table/' + p + '.json';
        // 记录当前（已编辑）状态，便于返回
        reindex();
        const currentJson = JSON.stringify(LT.fromLayers(S.layers));
        S.history.push({ pack: S.pack, rel: S.rel, json: currentJson });
        const res = await window.api.readLootTable(S.pack.dir, rel);
        if (!res || !res.ok) {
            S.history.pop();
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
        reindex();
        const recomp = LT.fromLayers(S.layers);
        const content = JSON.stringify(recomp, null, 2);
        try {
            const res = await window.api.saveLootTable(S.pack.dir, S.rel, content);
            if (!res || !res.ok) { statusMsg('保存失败: ' + (res && res.error), false); return; }
            statusMsg('已保存 ' + S.rel, true);
            if (S.handlers.onListChanged) S.handlers.onListChanged();
        } catch (e) {
            statusMsg('保存失败: ' + String(e.message || e), false);
        }
    }

    function doCompare() {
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

    // ---------- 生命周期 ----------
    function open({ pack, rel, json, mode }) {
        S.pack = pack;
        S.rel = rel;
        S.original = json;
        S.layers = LT.toLayers(JSON.parse(json));
        S.active = true;
        if (mode === 'jump' || mode === 'back') {
            // 子池跳转 / 返回：历史栈由调用方维护
        } else {
            S.history = [];
        }
        render();
        if (window.applyEditorVisibility) window.applyEditorVisibility();
    }
    function close() {
        S.active = false;
        S.layers = null;
        S.history = [];
        const container = document.getElementById('lootTableEditorContent');
        if (container) container.innerHTML = '';
    }
    function hasActiveTab() {
        return S.active;
    }
    function init(cb) {
        S.handlers = cb || {};
    }

    return { init, open, close, hasActiveTab };
})();
