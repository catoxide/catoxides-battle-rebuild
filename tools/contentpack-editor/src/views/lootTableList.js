// lootTableList.js - 中栏：掉落表列表（与实体/结构/物品列表共用 #entityList 容器）
// 数据源：main.js lootTable:list —— 包内 data/**/loot_table/**/*.json（正式包，无暂存区）
// 依赖 window.api / window.showError / window.AppState（app.js 定义）
// 暴露 window.LootTableList.init({ onSelect, onNew }) / loadLootTables(packDir)

window.LootTableList = (function () {
    'use strict';
    const t = (k) => (window.I18n ? window.I18n.t(k) : k);

    let handlers = { onSelect: null, onNew: null };
    let currentPackDir = null;

    async function loadLootTables(packDir) {
        currentPackDir = packDir;
        const listEl = document.getElementById('entityList');
        listEl.innerHTML = '';
        if (!packDir) return;
        const res = await window.api.listLootTables(packDir);
        if (!res || !res.ok) {
            window.showError('加载掉落表列表失败: ' + ((res && res.error) || ''));
            return;
        }
        const tables = res.data || [];
        window.AppState.lootTables = tables;
        if (!tables.length) {
            const empty = document.createElement('div');
            empty.className = 'li-sub';
            empty.style.padding = '12px';
            empty.textContent = '（这个包还没有掉落表：data/<ns>/loot_table/ 下没有 .json）';
            listEl.appendChild(empty);
            return;
        }
        for (const tb of tables) {
            const row = document.createElement('div');
            row.className = 'list-item';
            const main = document.createElement('div');
            main.className = 'li-main';
            const textBox = document.createElement('div');
            textBox.className = 'li-text';
            const title = document.createElement('div');
            title.className = 'li-title';
            title.textContent = '📜 ' + (tb.name || tb.rel);
            const sub = document.createElement('div');
            sub.className = 'li-sub';
            sub.textContent = tb.rel;
            textBox.appendChild(title);
            textBox.appendChild(sub);
            main.appendChild(textBox);
            row.appendChild(main);

            const actions = document.createElement('div');
            actions.className = 'li-actions';
            const editBtn = document.createElement('button');
            editBtn.className = 'btn ghost small act-edit';
            editBtn.textContent = t('dyn.edit');
            actions.appendChild(editBtn);
            row.appendChild(actions);

            const open = () => { if (handlers.onSelect) handlers.onSelect(currentPackDir, { rel: tb.rel }); };
            editBtn.addEventListener('click', (e) => {
                if (e && e.stopPropagation) e.stopPropagation();
                open();
            });
            row.addEventListener('click', open);
            listEl.appendChild(row);
        }
    }

    function init(cb) {
        handlers = cb || {};
    }

    return { init, loadLootTables };
})();
