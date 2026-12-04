// staging.js - 暂存区（草稿）模块
// 保存逻辑：编辑内容写入 app 私有暂存区（userData/staging/<packName>/），
// 显式"导出"才合并回正式包（contentpacks-source/<包>/），导出后回收暂存。
// 暂存区在 app 自己的数据目录（独立运行，不污染项目目录）。
const fs = require('fs');
const path = require('path');

let stagingRoot = null;

/**
 * 初始化暂存区根目录（app.getPath('userData')/staging）
 * @param {string} root
 */
function initStaging(root) {
    stagingRoot = path.join(root, 'staging');
    fs.mkdirSync(stagingRoot, { recursive: true });
}

function getStagingRoot() {
    return stagingRoot;
}

/** 包的暂存目录（按包名隔离） */
function packStagingDir(packName) {
    return path.join(stagingRoot, sanitize(packName));
}

function sanitize(name) {
    let s = String(name || 'unnamed').replace(/[\\/:*?"<>|]/g, '_');
    // REVIEW-L6：'.' / '..' 会拼出越界目录（structures/.. = staging 包根），中和掉
    if (s === '.' || s === '..' || s === '') s = '_';
    return s;
}

/**
 * 剥掉编辑器内部字段（`_staged` 等 `_` 前缀）。这些字段由 entity:read/structure:read 注入，
 * 若原样暂存 → exportStaged 整文件拷贝 → 变成正式包里的脏数据。
 */
function stripInternal(obj) {
    if (!obj || typeof obj !== 'object' || Array.isArray(obj)) return obj;
    const out = {};
    for (const [k, v] of Object.entries(obj)) {
        if (!k.startsWith('_')) out[k] = v;
    }
    return out;
}

/**
 * 写实体草稿：暂存 entities/<id>.json
 * @param {string} packName
 * @param {Object} entity 已通过校验的实体对象
 * @returns {{file:string, staged:boolean}}
 */
function stageEntity(packName, entity) {
    const dir = path.join(packStagingDir(packName), 'entities');
    fs.mkdirSync(dir, { recursive: true });
    const file = path.join(dir, sanitize(entity.id) + '.json');
    fs.writeFileSync(file, JSON.stringify(stripInternal(entity), null, 2), 'utf-8');
    return { file: path.relative(getStagingRoot(), file), staged: true };
}

/**
 * 写部位配置草稿：暂存 assets/<ns>/health_config/<id>.json
 * @param {string} packName
 * @param {string} namespace
 * @param {string} entityId
 * @param {Object} config
 */
function stageHealthConfig(packName, namespace, entityId, config) {
    const dir = path.join(packStagingDir(packName), 'assets', sanitize(namespace), 'health_config');
    fs.mkdirSync(dir, { recursive: true });
    const file = path.join(dir, sanitize(entityId) + '.json');
    fs.writeFileSync(file, JSON.stringify(config, null, 2), 'utf-8');
    return { file: path.relative(getStagingRoot(), file), staged: true };
}

/**
 * 写结构蓝图草稿：暂存 structures/<structureId>/blueprint.json
 * @param {string} packName
 * @param {Object} blueprint 已通过校验的蓝图对象
 */
function stageStructure(packName, blueprint) {
    const dir = path.join(packStagingDir(packName), 'structures', sanitize(blueprint.structureId));
    fs.mkdirSync(dir, { recursive: true });
    const file = path.join(dir, 'blueprint.json');
    fs.writeFileSync(file, JSON.stringify(stripInternal(blueprint), null, 2), 'utf-8');
    return { file: path.relative(getStagingRoot(), file), staged: true };
}

/**
 * 写物品/方块草稿：暂存 items/<id>.json 或 blocks/<id>.json
 * @param {string} packName
 * @param {'item'|'block'} kind
 * @param {Object} def 已通过校验的定义对象
 * @returns {{file:string, staged:boolean}}
 */
function stageItemBlock(packName, kind, def) {
    const dirName = kind === 'item' ? 'items' : 'blocks';
    const dir = path.join(packStagingDir(packName), dirName);
    fs.mkdirSync(dir, { recursive: true });
    const file = path.join(dir, sanitize(def.id) + '.json');
    fs.writeFileSync(file, JSON.stringify(stripInternal(def), null, 2), 'utf-8');
    return { file: path.relative(getStagingRoot(), file), staged: true };
}

/**
 * 读物品/方块草稿（存在则优先于正式包）
 * @param {string} packName
 * @param {'item'|'block'} kind
 * @param {string} id
 * @returns {Object|null}
 */
function readStagedItemBlock(packName, kind, id) {
    const dirName = kind === 'item' ? 'items' : 'blocks';
    const file = path.join(packStagingDir(packName), dirName, sanitize(id) + '.json');
    if (!fs.existsSync(file)) return null;
    try {
        const v = JSON.parse(fs.readFileSync(file, 'utf-8'));
        return v && typeof v === 'object' ? v : null;
    } catch (e) {
        console.error('[staging] 物品/方块草稿损坏: ' + file + ' — ' + (e.message || e));
        return null;
    }
}

/**
 * 读结构蓝图草稿
 * @param {string} packName
 * @param {string} structureId
 * @returns {Object|null}
 */
function readStagedStructure(packName, structureId) {
    const file = path.join(packStagingDir(packName), 'structures', sanitize(structureId), 'blueprint.json');
    if (!fs.existsSync(file)) return null;
    // 0.2.1：草稿 JSON 损坏不能让整个结构列表失败（此前 JSON.parse 抛错冒到
    // structure:list 的 catch → 列表全空，且错误写在不可见的实体状态条上）
    try {
        const bp = JSON.parse(fs.readFileSync(file, 'utf-8'));
        return bp && typeof bp === 'object' ? bp : null;
    } catch (e) {
        console.error('[staging] 草稿 JSON 损坏: ' + file + ' — ' + (e.message || e));
        return null;
    }
}

/**
 * 读实体草稿（存在则优先于正式包）
 * @param {string} packName
 * @param {string} entityId
 * @returns {Object|null}
 */
function readStagedEntity(packName, entityId) {
    const file = path.join(packStagingDir(packName), 'entities', sanitize(entityId) + '.json');
    if (!fs.existsSync(file)) return null;
    try {
        const v = JSON.parse(fs.readFileSync(file, 'utf-8'));
        return v && typeof v === 'object' ? v : null;
    } catch (e) {
        console.error('[staging] 实体草稿损坏: ' + file + ' — ' + (e.message || e));
        return null;
    }
}

/**
 * 读部位配置草稿
 * @param {string} packName
 * @param {string} namespace
 * @param {string} entityId
 * @returns {Object|null}
 */
function readStagedHealthConfig(packName, namespace, entityId) {
    const file = path.join(packStagingDir(packName), 'assets', sanitize(namespace), 'health_config', sanitize(entityId) + '.json');
    if (!fs.existsSync(file)) return null;
    try {
        const v = JSON.parse(fs.readFileSync(file, 'utf-8'));
        return v && typeof v === 'object' ? v : null;
    } catch (e) {
        console.error('[staging] 部位配置草稿损坏: ' + file + ' — ' + (e.message || e));
        return null;
    }
}

/**
 * 写任务草稿：暂存 quests/<文件名>.json（一个文件 = 一个任务定义）。
 * @param {string} packName
 * @param {Object} def 已通过校验的任务定义（id 必须合法）
 * @param {string} [fileRel] 正式包里的相对路径（保留既有文件名如 quests.json）；
 *        非法路径回落到 quests/<id>.json —— 防止路径逃逸
 * @returns {{file:string, staged:boolean}}
 */
function stageQuest(packName, def, fileRel) {
    const rel = questRelPath(fileRel) || questRelPath('quests/' + sanitize(def.id) + '.json');
    const file = path.join(packStagingDir(packName), rel);
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, JSON.stringify(stripInternal(def), null, 2), 'utf-8');
    return { file: path.relative(getStagingRoot(), file), staged: true };
}

/** quests/<name>.json 相对路径白名单（REVIEW-L6：拒绝 .. 与子目录） */
const QUEST_REL_RE = /^quests\/[a-z0-9_.\-]+\.json$/;

function questRelPath(fileRel) {
    const rel = String(fileRel || '').replace(/\\/g, '/');
    return QUEST_REL_RE.test(rel) ? rel : null;
}

function stagedQuestFiles(packName) {
    const dir = path.join(packStagingDir(packName), 'quests');
    if (!fs.existsSync(dir)) return [];
    return fs.readdirSync(dir).filter((f) => f.endsWith('.json')).map((f) => path.join(dir, f));
}

/**
 * 读任务草稿（按定义内容里的 id 匹配 —— 文件名不保证等于 id，例如历史文件 quests.json）
 * @returns {Object|null}
 */
function readStagedQuest(packName, id) {
    for (const file of stagedQuestFiles(packName)) {
        try {
            const v = JSON.parse(fs.readFileSync(file, 'utf-8'));
            if (v && typeof v === 'object' && v.id === id) return v;
        } catch (e) {
            console.error('[staging] 任务草稿损坏: ' + file + ' — ' + (e.message || e));
        }
    }
    return null;
}

/** 删除单个任务草稿（按 id 匹配内容） */
function removeStagedQuest(packName, id) {
    for (const file of stagedQuestFiles(packName)) {
        try {
            const v = JSON.parse(fs.readFileSync(file, 'utf-8'));
            if (v && v.id === id) fs.unlinkSync(file);
        } catch {
            // 损坏草稿不匹配任何 id —— 留给用户手动清理
        }
    }
    return true;
}

/**
 * 列出某包的全部暂存项
 * @param {string} packName
 * @returns {Array<{kind:'entity'|'health', id:string, namespace:string, file:string, mtime:string}>}
 */
function listStaged(packName) {
    const base = packStagingDir(packName);
    if (!fs.existsSync(base)) return [];
    const items = [];
    const entitiesDir = path.join(base, 'entities');
    if (fs.existsSync(entitiesDir)) {
        for (const f of fs.readdirSync(entitiesDir)) {
            if (!f.endsWith('.json')) continue;
            const p = path.join(entitiesDir, f);
            items.push({ kind: 'entity', id: f.slice(0, -5), namespace: null, file: path.relative(base, p), mtime: fs.statSync(p).mtime.toISOString() });
        }
    }
    const assetsDir = path.join(base, 'assets');
    if (fs.existsSync(assetsDir)) {
        walkHealth(assetsDir, (namespace, id, p) => {
            items.push({ kind: 'health', id, namespace, file: path.relative(base, p), mtime: fs.statSync(p).mtime.toISOString() });
        });
    }
    const structuresDir = path.join(base, 'structures');
    if (fs.existsSync(structuresDir)) {
        for (const dir of fs.readdirSync(structuresDir, { withFileTypes: true })) {
            if (!dir.isDirectory()) continue;
            const p = path.join(structuresDir, dir.name, 'blueprint.json');
            if (!fs.existsSync(p)) continue;
            items.push({ kind: 'structure', id: dir.name, namespace: null, file: path.relative(base, p), mtime: fs.statSync(p).mtime.toISOString() });
        }
    }
    // 物品/方块草稿
    for (const kind of ['item', 'block']) {
        const dir = path.join(base, kind === 'item' ? 'items' : 'blocks');
        if (!fs.existsSync(dir)) continue;
        for (const f of fs.readdirSync(dir)) {
            if (!f.endsWith('.json')) continue;
            const p = path.join(dir, f);
            items.push({ kind, id: f.slice(0, -5), namespace: null, file: path.relative(base, p), mtime: fs.statSync(p).mtime.toISOString() });
        }
    }
    // 任务草稿（id 取自文件内容 —— 历史文件名可以不是 <id>.json）
    for (const p of stagedQuestFiles(packName)) {
        let id = path.basename(p, '.json');
        try {
            const v = JSON.parse(fs.readFileSync(p, 'utf-8'));
            if (v && typeof v.id === 'string' && v.id) id = v.id;
        } catch { /* 损坏草稿按文件名列出，导出仍会原样拷贝 */ }
        items.push({ kind: 'quest', id, namespace: null, file: path.relative(base, p), mtime: fs.statSync(p).mtime.toISOString() });
    }
    return items;
}

// ---------- 作品暂存：画好的贴图（spec 可选；有 spec 时 PNG 由 spec 渲染） ----------
// 与其它草稿不同，作品不会随「导出」被消费：它是一份可以反复打开/改/贴给任意条目的资产，
// 只有显式「删除」或「导出到包」才离开暂存区。

function textureStagingDir(packName) {
    return path.join(packStagingDir(packName), 'textures');
}

/**
 * 存一张作品。
 * @param {string} packName
 * @param {{name:string, spec?:object, pngBuf?:Buffer}} entry
 */
function stageTexture(packName, entry) {
    const name = sanitize(entry && entry.name);
    const dir = textureStagingDir(packName);
    fs.mkdirSync(dir, { recursive: true });
    if (entry.spec) fs.writeFileSync(path.join(dir, name + '.json'), JSON.stringify(stripInternal(entry.spec), null, 2), 'utf-8');
    if (entry.pngBuf) fs.writeFileSync(path.join(dir, name + '.png'), entry.pngBuf);
    const meta = { name, target: (entry.spec && entry.spec.target) || null, stagedAt: new Date().toISOString() };
    fs.writeFileSync(path.join(dir, name + '.meta.json'), JSON.stringify(meta, null, 2), 'utf-8');
    return { name, file: path.relative(getStagingRoot(), dir) };
}

/** 作品列表 */
function listStagedTextures(packName) {
    const dir = textureStagingDir(packName);
    if (!fs.existsSync(dir)) return [];
    const out = [];
    for (const f of fs.readdirSync(dir)) {
        if (!f.endsWith('.meta.json')) continue;
        const name = f.slice(0, -'.meta.json'.length);
        let meta = {};
        try { meta = JSON.parse(fs.readFileSync(path.join(dir, f), 'utf-8')); } catch { /* 损坏草稿按名字列出 */ }
        out.push({
            kind: 'texture', name, target: meta.target || null,
            hasSpec: fs.existsSync(path.join(dir, name + '.json')),
            hasPng: fs.existsSync(path.join(dir, name + '.png')),
            mtime: fs.statSync(path.join(dir, f)).mtime.toISOString(),
        });
    }
    return out.sort((a, b) => a.name.localeCompare(b.name));
}

/** 读一张作品（spec 与 PNG 都可能没有） */
function readStagedTexture(packName, name) {
    const dir = textureStagingDir(packName);
    const safe = sanitize(name);
    const specPath = path.join(dir, safe + '.json');
    const pngPath = path.join(dir, safe + '.png');
    return {
        name: safe,
        spec: fs.existsSync(specPath) ? JSON.parse(fs.readFileSync(specPath, 'utf-8')) : null,
        png: fs.existsSync(pngPath) ? fs.readFileSync(pngPath) : null,
    };
}

/** 删一张作品 */
function removeStagedTexture(packName, name) {
    const dir = textureStagingDir(packName);
    const safe = sanitize(name);
    let removed = false;
    for (const ext of ['.json', '.png', '.meta.json']) {
        const p = path.join(dir, safe + ext);
        if (fs.existsSync(p)) { fs.unlinkSync(p); removed = true; }
    }
    return { removed };
}

function walkHealth(dir, cb) {
    for (const ns of fs.readdirSync(dir, { withFileTypes: true })) {
        if (!ns.isDirectory()) continue;
        const hcDir = path.join(dir, ns.name, 'health_config');
        if (!fs.existsSync(hcDir)) continue;
        for (const f of fs.readdirSync(hcDir)) {
            if (!f.endsWith('.json')) continue;
            cb(ns.name, f.slice(0, -5), path.join(hcDir, f));
        }
    }
}

/**
 * 某包是否有暂存
 * @param {string} packName
 */
function hasStaged(packName) {
    return listStaged(packName).length > 0;
}

/** 全部暂存包（跨包汇总，用于关闭时提示） */
function listAllStagedPacks() {
    if (!fs.existsSync(stagingRoot)) return [];
    const packs = [];
    for (const entry of fs.readdirSync(stagingRoot, { withFileTypes: true })) {
        if (!entry.isDirectory()) continue;
        const items = listStaged(entry.name);
        if (items.length) packs.push({ packName: entry.name, items });
    }
    return packs;
}

/**
 * 导出某包全部暂存 → 正式包，然后回收（删除该包暂存目录）
 * @param {string} packName
 * @param {string} packSourceDir 正式包源码目录（contentpacks-source/<包>）
 * @returns {{exported:number, files:string[]}}
 */
function exportStaged(packName, packSourceDir) {
    const items = listStaged(packName);
    if (!items.length) return { exported: 0, files: [] };
    const base = packStagingDir(packName);
    const exported = [];
    for (const item of items) {
        if (item.kind === 'entity') {
            const src = path.join(base, 'entities', item.id + '.json');
            const dest = path.join(packSourceDir, 'entities', item.id + '.json');
            fs.mkdirSync(path.dirname(dest), { recursive: true });
            fs.copyFileSync(src, dest);
            exported.push(path.relative(packSourceDir, dest));
        } else if (item.kind === 'health') {
            const src = path.join(base, 'assets', item.namespace, 'health_config', item.id + '.json');
            const dest = path.join(packSourceDir, 'assets', item.namespace, 'health_config', item.id + '.json');
            fs.mkdirSync(path.dirname(dest), { recursive: true });
            fs.copyFileSync(src, dest);
            exported.push(path.relative(packSourceDir, dest));
        } else if (item.kind === 'structure') {
            const src = path.join(base, 'structures', item.id, 'blueprint.json');
            const dest = path.join(packSourceDir, 'structures', item.id, 'blueprint.json');
            fs.mkdirSync(path.dirname(dest), { recursive: true });
            fs.copyFileSync(src, dest);
            exported.push(path.relative(packSourceDir, dest));
        } else if (item.kind === 'item' || item.kind === 'block') {
            const dirName = item.kind === 'item' ? 'items' : 'blocks';
            const src = path.join(base, dirName, item.id + '.json');
            const dest = path.join(packSourceDir, dirName, item.id + '.json');
            fs.mkdirSync(path.dirname(dest), { recursive: true });
            fs.copyFileSync(src, dest);
            exported.push(path.relative(packSourceDir, dest));
        } else if (item.kind === 'quest') {
            const src = path.join(base, item.file);
            const dest = path.join(packSourceDir, item.file);
            fs.mkdirSync(path.dirname(dest), { recursive: true });
            fs.copyFileSync(src, dest);
            exported.push(path.relative(packSourceDir, dest));
        }
    }
    // 回收：删除该包暂存目录（但「作品」贴图不随导出消费，先挪出去再放回）
    const keepDir = path.join(base, 'textures');
    let kept = null;
    if (fs.existsSync(keepDir)) {
        kept = base + '.textures-keep';
        try { fs.rmSync(kept, { recursive: true, force: true }); } catch { /* 忽略 */ }
        fs.renameSync(keepDir, kept);
    }
    fs.rmSync(base, { recursive: true, force: true });
    if (kept) {
        fs.mkdirSync(base, { recursive: true });
        fs.renameSync(kept, keepDir);
    }
    return { exported: items.length, files: exported };
}

/**
 * 丢弃某包全部暂存
 * @param {string} packName
 */
function discardStaged(packName) {
    const base = packStagingDir(packName);
    if (fs.existsSync(base)) {
        fs.rmSync(base, { recursive: true, force: true });
        return { discarded: true };
    }
    return { discarded: false };
}

/**
 * 删除单个实体的暂存（实体删除时联动）
 * @param {string} packName
 * @param {string} entityId
 */
function removeStagedEntity(packName, entityId) {
    const base = packStagingDir(packName);
    const f1 = path.join(base, 'entities', sanitize(entityId) + '.json');
    if (fs.existsSync(f1)) fs.unlinkSync(f1);
    // 健康配置：需遍历 namespaces
    const assetsDir = path.join(base, 'assets');
    if (fs.existsSync(assetsDir)) {
        for (const ns of fs.readdirSync(assetsDir, { withFileTypes: true })) {
            if (!ns.isDirectory()) continue;
            const f2 = path.join(assetsDir, ns.name, 'health_config', sanitize(entityId) + '.json');
            if (fs.existsSync(f2)) fs.unlinkSync(f2);
        }
    }
    return true;
}

/**
 * 删除单个 (namespace, entityId) 的暂存部位配置（REVIEW-S1：health:delete 专用）。
 * 只删 health 草稿，【不碰】entities/<id>.json 实体草稿——
 * 此前 health:delete 借用 removeStagedEntity 的连带删除，导致"无部位配置的实体
 * 保存草稿"时被误删刚写入的实体草稿（最常见保存路径静默丢数据）。
 * @param {string} packName
 * @param {string} namespace
 * @param {string} entityId
 */
function removeStagedHealthConfig(packName, namespace, entityId) {
    if (!namespace || !entityId) return false;
    const f = path.join(packStagingDir(packName), 'assets', sanitize(namespace), 'health_config', sanitize(entityId) + '.json');
    if (fs.existsSync(f)) fs.unlinkSync(f);
    // 兜底：namespace 猜错（如删除路径与保存路径的 ns 转换不一致）时，按 id 全 ns 清理
    const assetsDir = path.join(packStagingDir(packName), 'assets');
    if (fs.existsSync(assetsDir)) {
        for (const ns of fs.readdirSync(assetsDir, { withFileTypes: true })) {
            if (!ns.isDirectory() || ns.name === namespace) continue;
            const f2 = path.join(assetsDir, ns.name, 'health_config', sanitize(entityId) + '.json');
            if (fs.existsSync(f2)) fs.unlinkSync(f2);
        }
    }
    return true;
}

/**
 * 删除单个结构的暂存（结构删除时联动）
 * @param {string} packName
 * @param {string} structureId
 */
function removeStagedStructure(packName, structureId) {
    const f = path.join(packStagingDir(packName), 'structures', sanitize(structureId), 'blueprint.json');
    if (fs.existsSync(f)) fs.unlinkSync(f);
    return true;
}

/**
 * 删除单个物品/方块的暂存（删除时联动）
 * @param {string} packName
 * @param {'item'|'block'} kind
 * @param {string} id
 */
function removeStagedItemBlock(packName, kind, id) {
    const dirName = kind === 'item' ? 'items' : 'blocks';
    const f = path.join(packStagingDir(packName), dirName, sanitize(id) + '.json');
    if (fs.existsSync(f)) fs.unlinkSync(f);
    return true;
}

module.exports = {
    initStaging,
    getStagingRoot,
    stageEntity,
    stageHealthConfig,
    readStagedEntity,
    readStagedHealthConfig,
    stageStructure,
    readStagedStructure,
    stageItemBlock,
    readStagedItemBlock,
    stageQuest,
    readStagedQuest,
    removeStagedQuest,
    listStaged,
    hasStaged,
    listAllStagedPacks,
    exportStaged,
    discardStaged,
    removeStagedEntity,
    removeStagedHealthConfig,
    removeStagedStructure,
    removeStagedItemBlock,
    stageTexture,
    listStagedTextures,
    readStagedTexture,
    removeStagedTexture,
};
