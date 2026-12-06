// add-treasure-theme-eye.mjs - 2026-12-07
//
// 用户口径：`cold_x_t0_treasure` 这种 treasure 总表要补两类东西：
//   1. theme 表（如 theme/cold）——treasure 变体此前漏了，basic/loot 都有；
//   2. 额外的眼睛掉落（eye/<theme>）——T0-T3 treasure 此前没有；T4-T6 已有。
//
// 这里只改 `chests/<theme>_x_t<tier>_treasure.json`：
//   - 缺 theme 的，在最前面插一个 `sagittarius:theme/<theme>` 池；
//   - 缺 eye 且该 theme 存在 eye 表的，在 blueprint 池后插一个 0.1% 的 `sagittarius:eye/<theme>` 池
//     （沿用 T4 的 0.1%；T0-T3 是新档，先统一 0.1%，要调再改这里）。
//   - `end` 没有 eye/end 表，只补 theme，不凭空造眼睛。
//
// 用法：
//   node tools/loot-normalize/add-treasure-theme-eye.mjs           # dry-run
//   node tools/loot-normalize/add-treasure-theme-eye.mjs --apply

import fs from 'node:fs';
import path from 'node:path';

const ROOT = path.resolve(process.argv.slice(2).find((a) => !a.startsWith('--')) || 'contentpacks-source/sagittarius-pack');
const LOOT = path.join(ROOT, 'data', 'sagittarius', 'loot_table');
const CHESTS = path.join(LOOT, 'chests');
const APPLY = process.argv.includes('--apply');
const EYE_CHANCE = 0.001;

const THEMES = ['cold', 'end', 'nether', 'normal', 'sand', 'sea'];

function read(abs) { return JSON.parse(fs.readFileSync(abs, 'utf8')); }
function write(abs, json) { fs.writeFileSync(abs, JSON.stringify(json, null, 1) + '\n', 'utf8'); }
function hasRef(pool, value) {
    return (pool.entries || []).some((e) => e && e.type === 'minecraft:loot_table' && e.value === value);
}
function refStartsWith(pool, prefix) {
    return (pool.entries || []).some((e) => e && e.type === 'minecraft:loot_table' && typeof e.value === 'string' && e.value.startsWith(prefix));
}
function themePool(theme) {
    return {
        rolls: 1,
        entries: [{ type: 'minecraft:loot_table', value: 'sagittarius:theme/' + theme }],
    };
}
function eyePool(theme) {
    return {
        rolls: 1,
        conditions: [{ condition: 'minecraft:random_chance', chance: EYE_CHANCE }],
        entries: [{ type: 'minecraft:loot_table', value: 'sagittarius:eye/' + theme }],
    };
}

let changed = 0;
let themeAdded = 0;
let eyeAdded = 0;
const report = [];

for (const theme of THEMES) {
    const eyeExists = fs.existsSync(path.join(LOOT, 'eye', theme + '.json'));
    for (const tier of [0, 1, 2, 3, 4, 5, 6]) {
        const rel = theme + '_x_t' + tier + '_treasure';
        const abs = path.join(CHESTS, rel + '.json');
        if (!fs.existsSync(abs)) continue;
        const json = read(abs);
        if (!Array.isArray(json.pools)) json.pools = [];
        const before = JSON.stringify(json.pools);
        let addedTheme = false;
        let addedEye = false;

        // theme 永远放最前；已存在就移过去。
        const themeRef = 'sagittarius:theme/' + theme;
        const themeAt = json.pools.findIndex((p) => hasRef(p, themeRef));
        let themeEntry = themeAt >= 0 ? json.pools.splice(themeAt, 1)[0] : themePool(theme);
        if (themeAt < 0) addedTheme = true;
        json.pools.unshift(themeEntry);

        // eye 固定在 blueprint 之后、special 之前；已有 eye 也重排一次，
        // 避免旧脚本把它追加到 special 后面。
        const eyeRef = 'sagittarius:eye/' + theme;
        const eyeAt = json.pools.findIndex((p) => hasRef(p, eyeRef));
        let eyeEntry = eyeAt >= 0 ? json.pools.splice(eyeAt, 1)[0] : null;
        if (eyeExists) {
            if (!eyeEntry) {
                eyeEntry = eyePool(theme);
                addedEye = true;
            }
            let at = json.pools.findIndex((p) => refStartsWith(p, 'sagittarius:blueprint/'));
            if (at < 0) at = json.pools.findIndex((p) => refStartsWith(p, 'sagittarius:material/'));
            if (at < 0) at = json.pools.length - 1;
            json.pools.splice(at + 1, 0, eyeEntry);
        }

        if (JSON.stringify(json.pools) !== before) {
            changed++;
            if (addedTheme) themeAdded++;
            if (addedEye) eyeAdded++;
            report.push(`${rel}${addedTheme ? ' +theme' : ''}${addedEye ? ' +eye' : ''}`);
            if (APPLY) write(abs, json);
        }
    }
}

console.log(`mode=${APPLY ? 'apply' : 'dry'} treasure 表改动 ${changed} 张：theme +${themeAdded}，eye +${eyeAdded}（${EYE_CHANCE * 100}%）`);
for (const line of report) console.log('  ' + line);
