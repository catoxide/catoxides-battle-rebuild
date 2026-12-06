// copy-t6.mjs - 2026-12-07：T6 档位保留，先按 T5 复制一份占位
//
// 复制：
//   material/t5_basic|t5_loot|t5_treasure → material/t6_*
//   chests/<theme>_x_t5_<variant>         → chests/<theme>_x_t6_<variant>（6 主题 × 3 变体）
// T6 宝箱里的 material 引用改成 t6；blueprint 仍用 t5（现有最高档）。
// 不创建 T6 unique/blueprint 表（T5 的 unique 是空表，已在归一化时归档）。
//
// 用法：node tools/loot-normalize/copy-t6.mjs [--force]

import fs from 'node:fs';
import path from 'node:path';

const ROOT = path.resolve('contentpacks-source/sagittarius-pack');
const LOOT = path.join(ROOT, 'data', 'sagittarius', 'loot_table');
const FORCE = process.argv.includes('--force');

function read(rel) { return JSON.parse(fs.readFileSync(path.join(LOOT, rel + '.json'), 'utf8')); }
function write(rel, json) {
    const abs = path.join(LOOT, rel + '.json');
    if (fs.existsSync(abs) && !FORCE) throw new Error('已存在（加 --force 覆盖）: ' + rel);
    fs.mkdirSync(path.dirname(abs), { recursive: true });
    fs.writeFileSync(abs, JSON.stringify(json, null, 1) + '\n', 'utf8');
}
function clone(o) { return JSON.parse(JSON.stringify(o)); }
function retarget(obj, from, to) {
    const s = JSON.stringify(obj).split(from).join(to);
    return JSON.parse(s);
}

const written = [];
for (const kind of ['basic', 'loot', 'treasure']) {
    const rel = `material/t5_${kind}`;
    if (!fs.existsSync(path.join(LOOT, rel + '.json'))) continue;
    const json = clone(read(rel));
    json.random_sequence = `sagittarius:material/t6_${kind}`;
    const out = `material/t6_${kind}`;
    write(out, json);
    written.push(out);
}

const themes = ['cold', 'end', 'nether', 'normal', 'sand', 'sea'];
const variants = ['basic', 'loot', 'treasure'];
for (const theme of themes) {
    for (const variant of variants) {
        const rel = `chests/${theme}_x_t5_${variant}`;
        if (!fs.existsSync(path.join(LOOT, rel + '.json'))) continue;
        let json = clone(read(rel));
        json = retarget(json, 'sagittarius:material/t5_', 'sagittarius:material/t6_');
        json.random_sequence = `sagittarius:chests/${theme}_x_t6_${variant}`;
        const out = `chests/${theme}_x_t6_${variant}`;
        write(out, json);
        written.push(out);
    }
}

console.log(`写入 ${written.length} 张 T6 表：`);
for (const rel of written) console.log('  ' + rel);
