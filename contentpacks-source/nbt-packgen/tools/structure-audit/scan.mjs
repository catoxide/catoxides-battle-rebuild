// structure-audit/scan.mjs - 建筑生成「条件」静态分析（2026-12-15，20261214 组包审计）
//
// 用途：
//   组包前批量体检所有数据源（整合包 jar / mod jar / 内容包 jar / 目录）里的
//   worldgen/structure、worldgen/structure_set、template_pool、群系 tag、结构模板 .nbt，
//   产出「异常点」清单 + 全量目录，供 measure.mjs（游戏内 /locate 实测）与报告使用。
//   只管静态条件；游戏内实际距离/能否定位由 measure.mjs 出，两边在报告里交叉。
//
// 用法：
//   node tools/structure-audit/scan.mjs --source <jar|dir> [--source <jar|dir> ...] \
//        --json out/scan.json --md out/scan.md [--no-nbt] [--quiet]
//
//   例（20261214 组包）：
//   node tools/structure-audit/scan.mjs ^
//     --source "D:\pcl-mc\versions\20261214\20261214.jar" ^
//     --source "D:\pcl-mc\versions\20261214\mods" ^
//     --source "D:\pcl-mc\versions\20261214\contentpacks" ^
//     --json out/scan-20261214.json --md out/scan-20261214.md
//
// 边界（明确不做）：
//   - 群系「面积占比」不推算（那要跑 multi_noise 参数积分）；距离期望交给实测。
//   - 模板池的完整 jigsaw 递归展开是 contentpack-editor 结构素材体检的职责；
//     这里只做「start_pool → 池存在 → 池内 location → 模板存在 + .nbt 可解析」的浅链检查。
//   - mod 代码注册的群系（Terralith 等）静态枚举不到：tag 里出现的非 minecraft 群系
//     标「mod 群系（静态不可证）」，运行时是否悬空由实测阶段的日志扫描兜底。
//   - kubejs / 脚本注入的世界生成不在扫描范围（本组包 kubejs 无世界gen脚本）。
//
// 只读：不修改任何源文件。
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';

// ---------- 参数 ----------
const argv = process.argv.slice(2);
const arg = (name, def = null) => {
    const i = argv.indexOf('--' + name);
    return i >= 0 && argv[i + 1] ? argv[i + 1] : def;
};
const has = (name) => argv.includes('--' + name);
const sourceList = [];
for (let i = 0; i < argv.length; i++) {
    if (argv[i] === '--source' && argv[i + 1]) sourceList.push(argv[i + 1]);
}
const OUT_JSON = arg('json');
const OUT_MD = arg('md');
const NO_NBT = has('no-nbt');
const QUIET = has('quiet');
if (sourceList.length === 0) {
    console.error('用法: node tools/structure-audit/scan.mjs --source <jar|dir> [--source ...] --json out.json --md out.md [--no-nbt]');
    process.exit(2);
}
if (!OUT_JSON && !OUT_MD) { console.error('至少要一个输出：--json 或 --md'); process.exit(2); }

const log = (...a) => { if (!QUIET) console.log(...a); };

// ---------- 原版群系表（1.21.1，出处：反编译 net/minecraft/world/level/biome/Biomes.java 的 64 个 register） ----------
// 维度分类用于「这个结构在主世界能不能被 locate 到」的预期（下界/末地结构从主世界 locate 必然找不到，属预期而非异常）。
const NETHER_BIOMES = new Set(['nether_wastes', 'warped_forest', 'crimson_forest', 'soul_sand_valley', 'basalt_deltas']);
const END_BIOMES = new Set(['the_end', 'end_highlands', 'end_midlands', 'small_end_islands', 'end_barrens']);
const VOID_BIOMES = new Set(['the_void']);
const OVERWORLD_BIOMES = new Set([
    'plains', 'sunflower_plains', 'snowy_plains', 'ice_spikes', 'desert', 'swamp', 'mangrove_swamp',
    'forest', 'flower_forest', 'birch_forest', 'dark_forest', 'old_growth_birch_forest',
    'old_growth_pine_taiga', 'old_growth_spruce_taiga', 'taiga', 'snowy_taiga',
    'savanna', 'savanna_plateau', 'windswept_hills', 'windswept_gravelly_hills', 'windswept_forest', 'windswept_savanna',
    'jungle', 'sparse_jungle', 'bamboo_jungle', 'badlands', 'eroded_badlands', 'wooded_badlands',
    'meadow', 'cherry_grove', 'grove', 'snowy_slopes', 'frozen_peaks', 'jagged_peaks', 'stony_peaks',
    'river', 'frozen_river', 'beach', 'snowy_beach', 'stony_shore',
    'warm_ocean', 'lukewarm_ocean', 'deep_lukewarm_ocean', 'ocean', 'deep_ocean',
    'cold_ocean', 'deep_cold_ocean', 'frozen_ocean', 'deep_frozen_ocean',
    'mushroom_fields', 'dripstone_caves', 'lush_caves', 'deep_dark',
]);
const VANILLA_BIOME_DIM = (id) => {
    if (NETHER_BIOMES.has(id)) return 'nether';
    if (END_BIOMES.has(id)) return 'end';
    if (VOID_BIOMES.has(id)) return 'void';
    if (OVERWORLD_BIOMES.has(id)) return 'overworld';
    return null; // 非原版
};

// 1.21.1 原版结构 step 合法值 = GenerationStep.Decoration 枚举
//（出处：反编译 net/minecraft/world/level/levelgen/GenerationStep.java:28-39 与
//  Structure.java:280 `GenerationStep.Decoration.CODEC.fieldOf("step")`；1.21.1 没有独立的 Structures 枚举）。
const KNOWN_STEPS = new Set([
    'raw_generation', 'lakes', 'local_modifications', 'underground_structures', 'surface_structures',
    'strongholds', 'underground_ores', 'underground_decoration', 'fluid_springs', 'vegetal_decoration',
    'top_layer_modification',
]);

// ---------- 极简 zip 读取（中央目录 + deflate；支持 zip64 哨兵；支持嵌套 jar/zip 递归） ----------
function parseZip(buf, label, depth, out) {
    // EOCD：从尾部找 0x06054b50
    let eocd = -1;
    const min = Math.max(0, buf.length - 22 - 65535);
    for (let i = buf.length - 22; i >= min; i--) {
        if (buf.readUInt32LE(i) === 0x06054b50) { eocd = i; break; }
    }
    if (eocd < 0) throw new Error('不是合法 zip（找不到 EOCD）');
    let cdCount = buf.readUInt16LE(eocd + 10);
    let cdSize = buf.readUInt32LE(eocd + 12);
    let cdOffset = buf.readUInt32LE(eocd + 16);
    // zip64：哨兵值时走 zip64 EOCD
    if (cdCount === 0xffff || cdOffset === 0xffffffff || cdSize === 0xffffffff) {
        let z64 = -1;
        for (let i = eocd - 20; i >= min; i--) {
            if (buf.readUInt32LE(i) === 0x07064b50) { z64 = i; break; }
        }
        if (z64 >= 0) {
            const z64EocdOffset = Number(buf.readBigUInt64LE(z64 + 8));
            if (buf.readUInt32LE(z64EocdOffset) === 0x06064b50) {
                cdCount = Number(buf.readBigUInt64LE(z64EocdOffset + 32));
                cdOffset = Number(buf.readBigUInt64LE(z64EocdOffset + 48));
            }
        }
    }
    let p = cdOffset;
    for (let n = 0; n < cdCount; n++) {
        if (buf.readUInt32LE(p) !== 0x02014b50) break;
        const method = buf.readUInt16LE(p + 10);
        let compSize = buf.readUInt32LE(p + 20);
        let uncompSize = buf.readUInt32LE(p + 24);
        const nameLen = buf.readUInt16LE(p + 28);
        const extraLen = buf.readUInt16LE(p + 30);
        const commentLen = buf.readUInt16LE(p + 32);
        let localOffset = buf.readUInt32LE(p + 42);
        const name = buf.toString('utf8', p + 46, p + 46 + nameLen);
        // zip64 extra field（0x0001）里可能带真实 size/offset
        if (compSize === 0xffffffff || uncompSize === 0xffffffff || localOffset === 0xffffffff) {
            const extraStart = p + 46 + nameLen;
            let q = extraStart;
            const extraEnd = extraStart + extraLen;
            while (q + 4 <= extraEnd) {
                const hid = buf.readUInt16LE(q);
                const size = buf.readUInt16LE(q + 2);
                if (hid === 0x0001) {
                    let r = q + 4;
                    if (uncompSize === 0xffffffff) { uncompSize = Number(buf.readBigUInt64LE(r)); r += 8; }
                    if (compSize === 0xffffffff) { compSize = Number(buf.readBigUInt64LE(r)); r += 8; }
                    if (localOffset === 0xffffffff) { localOffset = Number(buf.readBigUInt64LE(r)); }
                    break;
                }
                q += 4 + size;
            }
        }
        // 本地头
        if (buf.readUInt32LE(localOffset) !== 0x04034b50) { p += 46 + nameLen + extraLen + commentLen; continue; }
        const lNameLen = buf.readUInt16LE(localOffset + 26);
        const lExtraLen = buf.readUInt16LE(localOffset + 28);
        const dataStart = localOffset + 30 + lNameLen + lExtraLen;
        const data = buf.subarray(dataStart, dataStart + compSize);
        p += 46 + nameLen + extraLen + commentLen;

        if (name.endsWith('/') || name.length === 0) continue;
        if (name.startsWith('META-INF/')) continue;
        // 嵌套 jar/zip 递归（depth 限制防环）
        if (depth < 2 && (name.endsWith('.jar') || name.endsWith('.zip'))) {
            try {
                const inner = method === 8 ? zlib.inflateRawSync(data) : Buffer.from(data);
                parseZip(inner, `${label}!${name}`, depth + 1, out);
            } catch (e) {
                out.errors.push({ source: label, entry: name, error: `嵌套包读取失败: ${e.message}` });
            }
            continue;
        }
        if (!isWorldgenRelevant(name)) continue;
        try {
            const bytes = method === 8 ? zlib.inflateRawSync(data) : Buffer.from(data);
            out.entries.push({ source: label, path: name, bytes });
        } catch (e) {
            out.errors.push({ source: label, entry: name, error: `解压失败: ${e.message}` });
        }
    }
}

/** 只关心 worldgen 条件与结构模板相关的条目；其余一律不进内存（整合包 jar 很大）。 */
function isWorldgenRelevant(p) {
    return p.startsWith('data/') && (
        p.includes('/worldgen/structure') ||
        p.includes('/worldgen/structure_set') ||
        p.includes('/worldgen/template_pool') ||
        p.includes('/worldgen/biome/') ||
        p.includes('/tags/worldgen/biome/') ||
        p.includes('/tags/worldgen/structure/') ||
        // 模板 .nbt：1.21.1 的 StructureTemplateManager 用 FileToIdConverter("structure", ".nbt")
        // **同时索引 data 与 assets 两个根**（STRUCTURE_BRIDGE_FEASIBILITY.md F1）——
        // 所以 data/<ns>/structure/ 与 assets/<ns>/structure/（都是单数）都会被加载；
        // 复数 structures/ 两边都不收进来只用于 TEMPLATE_MISPLACED 检测。
        ((p.includes('/structure/') || p.includes('/structures/')) && p.endsWith('.nbt'))
    );
}

function readSource(p, out, depth = 0) {
    const st = fs.statSync(p);
    if (st.isDirectory()) {
        // 目录源：只进 jar/zip（逐个当 zip 读）与目录形态的 data/ 树
        const walk = (d, rel) => {
            for (const en of fs.readdirSync(d, { withFileTypes: true })) {
                const full = path.join(d, en.name);
                const rrel = rel ? rel + '/' + en.name : en.name;
                if (en.isDirectory()) {
                    // 跳过备份/禁用件
                    if (en.name.endsWith('.bak') || en.name.endsWith('.disabled')) continue;
                    walk(full, rrel);
                } else if (en.name.endsWith('.jar') || en.name.endsWith('.zip')) {
                    if (en.name.includes('.bak-') || en.name.endsWith('.disabled') || en.name.endsWith('.jar.disabled')) continue;
                    try { parseZip(fs.readFileSync(full), rrel, depth, out); }
                    catch (e) { out.errors.push({ source: rrel, entry: '', error: String(e.message || e) }); }
                } else if (en.name.endsWith('.json') || en.name.endsWith('.nbt')) {
                    // 散装 data 目录（如解包后的 datapack）
                    try { out.entries.push({ source: rrel, path: rrel, bytes: fs.readFileSync(full) }); }
                    catch (e) { out.errors.push({ source: rrel, entry: '', error: String(e.message || e) }); }
                }
            }
        };
        walk(p, '');
        return;
    }
    // 文件源：按 zip 读；不是 zip 就当单条目（防御）
    const buf = fs.readFileSync(p);
    const label = path.basename(p);
    if (buf.length > 2 && buf[0] === 0x50 && buf[1] === 0x4b) {
        parseZip(buf, label, depth, out);
    } else {
        out.errors.push({ source: label, entry: '', error: '文件源不是 zip' });
    }
}

// ---------- 宽松 JSON 解析（对齐 MC 的数据包 JSON 行为） ----------
// MC 读数据包 JSON 用宽松 Gson：容忍 // 与 /* */ 注释、未加引号的值、尾随逗号
//（实例：supplementaries 的 road_sign 池带 //location 注释；dungeons-and-taverns 的
//  illager_mansion_room_basement.json 有 "processors": 裸标识符——都是已发布的正常 mod）。
// 所以严格 JSON.parse 失败 ≠ 游戏里加载失败；先严格、失败再宽松，宽松成功记 JSON_LENIENT（info）。
function lenientJsonParse(text) {
    let out = '';
    let i = 0;
    let inStr = false;
    let strCh = '';
    while (i < text.length) {
        const c = text[i];
        if (inStr) {
            out += c;
            if (c === '\\') { out += text[i + 1] ?? ''; i += 2; continue; }
            if (c === strCh) inStr = false;
            i++;
            continue;
        }
        if (c === '"' || c === "'") { inStr = true; strCh = c; out += c; i++; continue; }
        if (c === '/' && text[i + 1] === '/') { while (i < text.length && text[i] !== '\n') i++; continue; }
        if (c === '/' && text[i + 1] === '*') { i += 2; while (i < text.length && !(text[i] === '*' && text[i + 1] === '/')) i++; i += 2; continue; }
        if (c === ',') {
            // 尾随逗号：, 后面（跳过空白）是 } 或 ] 就丢弃
            let k = i + 1;
            while (k < text.length && /\s/.test(text[k])) k++;
            if (text[k] === '}' || text[k] === ']') { i++; continue; }
            out += c; i++; continue;
        }
        if (/[A-Za-z_]/.test(c)) {
            let j = i;
            while (j < text.length && /[A-Za-z0-9_./-]/.test(text[j])) j++;
            const tok = text.slice(i, j);
            let k = j;
            while (k < text.length && /\s/.test(text[k])) k++;
            if (text[k] === ':' || tok === 'true' || tok === 'false' || tok === 'null') out += tok;
            else out += JSON.stringify(tok); // 裸值 → 加引号
            i = j;
            continue;
        }
        out += c;
        i++;
    }
    return JSON.parse(out);
}

// ---------- 严格 NBT 校验（大端；目标：抓出 MC readUTF 会拒的损坏，如 main_hall.nbt 的 UTFDataFormatException） ----------
// 字符串校验策略：标准严格 UTF-8（TextDecoder fatal）+ 特赦 0xC0 0x80（modified UTF-8 的 NUL）。
// 与 Java DataInputStream.readUTF 的差异只在 WTF-8 代理对这类边角：宁严勿漏，误报会在报告里注明。
const strictUtf8 = new TextDecoder('utf-8', { fatal: true });
function checkModifiedUtf8(buf, start, len) {
    // 先扫一遍找 0xC0 0x80（NUL）：把这段替换成占位再整体 fatal 解码
    let i = start;
    const end = start + len;
    let hasNulEsc = false;
    while (i < end - 1) {
        if (buf[i] === 0xc0 && buf[i + 1] === 0x80) { hasNulEsc = true; break; }
        i++;
    }
    if (!hasNulEsc) {
        try { strictUtf8.decode(buf.subarray(start, end)); return null; }
        catch (e) { return { byteOffset: start, error: 'UTF-8 非法字节（MC readUTF 会抛 UTFDataFormatException）' }; }
    }
    // 含 NUL 转义：逐段校验
    i = start;
    while (i < end) {
        if (buf[i] === 0xc0 && i + 1 < end && buf[i + 1] === 0x80) { i += 2; continue; }
        const segEnd = Math.min(end, (() => { let j = i; while (j < end && !(buf[j] === 0xc0 && j + 1 < end && buf[j + 1] === 0x80)) j++; return j; })());
        try { strictUtf8.decode(buf.subarray(i, segEnd)); }
        catch (e) { return { byteOffset: i, error: 'UTF-8 非法字节（MC readUTF 会抛 UTFDataFormatException）' }; }
        i = segEnd;
    }
    return null;
}

function validateNbt(buf) {
    const res = { ok: false, error: null, shape: null, bytes: buf.length };
    // gzip 魔数
    if (!(buf.length > 2 && buf[0] === 0x1f && buf[1] === 0x8b)) {
        res.error = { byteOffset: 0, error: '不是 gzip（.nbt 必须是 NbtIo.readCompressed 的 gzip 流）' };
        return res;
    }
    let raw;
    try { raw = zlib.gunzipSync(buf); }
    catch (e) { res.error = { byteOffset: 0, error: `gunzip 失败: ${e.message}` }; return res; }
    res.uncompressed = raw.length;

    let pos = 0;
    const depthGuard = (d) => { if (d > 64) throw Object.assign(new Error('嵌套过深（疑似损坏）'), { byteOffset: pos }); };
    function readString(d) {
        depthGuard(d);
        if (pos + 2 > raw.length) throw Object.assign(new Error('字符串长度越界（截断）'), { byteOffset: pos });
        const len = raw.readUInt16BE(pos); pos += 2;
        if (len < 0 || len > 65535 || pos + len > raw.length) throw Object.assign(new Error(`字符串长度 ${len} 越界`), { byteOffset: pos - 2 });
        const bad = checkModifiedUtf8(raw, pos, len);
        if (bad) throw Object.assign(new Error(bad.error), { byteOffset: bad.byteOffset });
        const s = raw.toString('utf8', pos, pos + len); pos += len;
        return s;
    }
    function readTag(type, d, pathStr) {
        if (pos > raw.length) throw Object.assign(new Error('读出界（截断）'), { byteOffset: pos });
        switch (type) {
            case 1: { if (pos + 1 > raw.length) throw Object.assign(new Error('截断'), { byteOffset: pos }); pos += 1; break; }
            case 2: { if (pos + 2 > raw.length) throw Object.assign(new Error('截断'), { byteOffset: pos }); pos += 2; break; }
            case 3: { if (pos + 4 > raw.length) throw Object.assign(new Error('截断'), { byteOffset: pos }); pos += 4; break; }
            case 4: { if (pos + 8 > raw.length) throw Object.assign(new Error('截断'), { byteOffset: pos }); pos += 8; break; }
            case 5: { if (pos + 4 > raw.length) throw Object.assign(new Error('截断'), { byteOffset: pos }); pos += 4; break; }
            case 6: { if (pos + 8 > raw.length) throw Object.assign(new Error('截断'), { byteOffset: pos }); pos += 8; break; }
            case 7: { // byte array
                if (pos + 4 > raw.length) throw Object.assign(new Error('截断'), { byteOffset: pos });
                const n = raw.readInt32BE(pos); pos += 4;
                if (n < 0 || pos + n > raw.length) throw Object.assign(new Error(`byte[] 长度 ${n} 越界`), { byteOffset: pos - 4 });
                pos += n; break;
            }
            case 8: { readString(d); break; }
            case 9: { // list
                if (pos + 5 > raw.length) throw Object.assign(new Error('截断'), { byteOffset: pos });
                const et = raw[pos]; pos += 1;
                const n = raw.readInt32BE(pos); pos += 4;
                // 空 list 的元素类型字节无意义——原版 NbtIo 写 0（如模板的 entities: []），必须放行；
                // 非空 list 才要求 1..12。（曾因此把 6941 个含空 entities 的合法模板误报为损坏。）
                if (et < 1 || et > 12) {
                    if (!(et === 0 && n === 0)) throw Object.assign(new Error(`list 元素类型 ${et} 非法（且非空表）`), { byteOffset: pos - 5 });
                }
                if (n < 0 || n > 50_000_000) throw Object.assign(new Error(`list 长度 ${n} 异常`), { byteOffset: pos - 4 });
                for (let i = 0; i < n; i++) readTag(et, d + 1, pathStr + '[]');
                break;
            }
            case 10: { // compound
                while (true) {
                    if (pos + 1 > raw.length) throw Object.assign(new Error('compound 截断'), { byteOffset: pos });
                    const t = raw[pos]; pos += 1;
                    if (t === 0) break;
                    if (t < 1 || t > 12) throw Object.assign(new Error(`tag 类型 ${t} 非法`), { byteOffset: pos - 1 });
                    readString(d + 1);
                    readTag(t, d + 1, pathStr);
                }
                break;
            }
            case 11: { // int array
                if (pos + 4 > raw.length) throw Object.assign(new Error('截断'), { byteOffset: pos });
                const n = raw.readInt32BE(pos); pos += 4;
                if (n < 0 || pos + n * 4 > raw.length) throw Object.assign(new Error(`int[] 长度 ${n} 越界`), { byteOffset: pos - 4 });
                pos += n * 4; break;
            }
            case 12: { // long array
                if (pos + 4 > raw.length) throw Object.assign(new Error('截断'), { byteOffset: pos });
                const n = raw.readInt32BE(pos); pos += 4;
                if (n < 0 || pos + n * 8 > raw.length) throw Object.assign(new Error(`long[] 长度 ${n} 越界`), { byteOffset: pos - 4 });
                pos += n * 8; break;
            }
            default: throw Object.assign(new Error(`未知 tag 类型 ${type}`), { byteOffset: pos - 1 });
        }
    }
    try {
        // 根：[type=10][rootName][compound...]
        if (raw[pos] !== 10) throw Object.assign(new Error(`根 tag 类型应为 10(compound)，实际 ${raw[pos]}`), { byteOffset: pos });
        pos += 1;
        readString(0);
        readTag(10, 0, '$');
        if (pos !== raw.length) {
            // 不强制精确消费完（有些生成器留尾），但记录
            res.trailing = raw.length - pos;
        }
        res.ok = true;
    } catch (e) {
        res.error = { byteOffset: e.byteOffset ?? pos, error: e.message || String(e) };
    }
    return res;
}

// ---------- 扫描 ----------
const scanOut = { entries: [], errors: [] };
const sourceMeta = [];
for (const s of sourceList) {
    const abs = path.resolve(s);
    if (!fs.existsSync(abs)) { console.error(`源不存在：${abs}`); process.exit(2); }
    const st = fs.statSync(abs);
    sourceMeta.push({ path: abs, kind: st.isDirectory() ? 'dir' : 'file', sizeBytes: st.isDirectory() ? null : st.size });
    const before = scanOut.entries.length;
    readSource(abs, scanOut);
    log(`  源 ${path.basename(abs)}: +${scanOut.entries.length - before} 个相关条目`);
}
log(`共 ${scanOut.entries.length} 个相关条目，${scanOut.errors.length} 个读取错误`);

// ---------- 分类 ----------
const structures = new Map(); // id -> [{source, file, json}]
const sets = new Map();
const pools = new Map();      // id -> [{source, file, json}]
const biomeTags = new Map();  // ns:path -> [{source, file, json}]
const structureTags = new Map();
const biomeDefs = new Map();  // id -> source
const templates = new Map();  // ns:path -> [{source, file, nbtResult}]
const anomalies = [];
const addAnomaly = (a) => anomalies.push(a);

const parseId = (ns, rest) => `${ns}:${rest.replace(/\.json$/, '')}`;

for (const e of scanOut.entries) {
    let json = null;
    // 注意 structure/structure_set 的路径允许嵌套（mod 常用 ns:group/name 形式的 id，
    // 如 idas:dig_site/dig_site → data/idas/worldgen/structure/dig_site/dig_site.json）
    const mStruct = e.path.match(/^data\/([^/]+)\/worldgen\/structure\/(.+)\.json$/);
    const mSet = e.path.match(/^data\/([^/]+)\/worldgen\/structure_set\/(.+)\.json$/);
    const mPool = e.path.match(/^data\/([^/]+)\/worldgen\/template_pool\/(.+)\.json$/);
    const mBiomeTag = e.path.match(/^data\/([^/]+)\/tags\/worldgen\/biome\/(.+)\.json$/);
    const mStructTag = e.path.match(/^data\/([^/]+)\/tags\/worldgen\/structure\/(.+)\.json$/);
    const mBiomeDef = e.path.match(/^data\/([^/]+)\/worldgen\/biome\/([^/]+)\.json$/);
    const mTemplate = e.path.match(/^(?:data|assets)\/([^/]+)\/structure\/(.+)\.nbt$/);
    const isJsonEntry = !!(mStruct || mSet || mPool || mBiomeTag || mStructTag || mBiomeDef);
    if (isJsonEntry) {
        const text = e.bytes.toString('utf8');
        try {
            json = JSON.parse(text);
        } catch (strictErr) {
            try {
                json = lenientJsonParse(text);
                addAnomaly({
                    code: 'JSON_LENIENT', severity: 'info', subject: `${e.source}::${e.path}`,
                    detail: `非标准 JSON（注释/裸值/尾随逗号之类）——MC 的宽松解析能读，本工具已按宽松模式解析；但标准 JSON 工具会拒绝它`,
                    evidence: [`${e.source}::${e.path}`, `严格解析: ${strictErr.message.slice(0, 80)}`],
                });
            } catch (lenientErr) {
                addAnomaly({ code: 'JSON_PARSE', severity: 'critical', subject: `${e.source}::${e.path}`, detail: `JSON 解析失败（严格与宽松都失败）: ${lenientErr.message}`, evidence: [`${e.source}::${e.path}`] });
                continue;
            }
        }
    }
    if (mStruct) {
        const id = parseId(mStruct[1], mStruct[2]);
        if (!structures.has(id)) structures.set(id, []);
        structures.get(id).push({ source: e.source, file: e.path, json });
    } else if (mSet) {
        const id = parseId(mSet[1], mSet[2]);
        if (!sets.has(id)) sets.set(id, []);
        sets.get(id).push({ source: e.source, file: e.path, json });
    } else if (mPool) {
        const id = `${mPool[1]}:template_pool/${mPool[2]}`;
        if (!pools.has(id)) pools.set(id, []);
        pools.get(id).push({ source: e.source, file: e.path, json });
    } else if (mBiomeTag) {
        const id = `${mBiomeTag[1]}:biome_tag/${mBiomeTag[2]}`;
        if (!biomeTags.has(id)) biomeTags.set(id, []);
        biomeTags.get(id).push({ source: e.source, file: e.path, json });
    } else if (mStructTag) {
        const id = `${mStructTag[1]}:structure_tag/${mStructTag[2]}`;
        if (!structureTags.has(id)) structureTags.set(id, []);
        structureTags.get(id).push({ source: e.source, file: e.path, json });
    } else if (mBiomeDef) {
        const id = `${mBiomeDef[1]}:${mBiomeDef[2]}`;
        if (!biomeDefs.has(id)) biomeDefs.set(id, []);
        biomeDefs.get(id).push(e.source);
    } else if (mTemplate) {
        const id = `${mTemplate[1]}:${mTemplate[2]}`;
        if (!templates.has(id)) templates.set(id, []);
        const nbt = NO_NBT ? null : validateNbt(e.bytes);
        templates.get(id).push({ source: e.source, file: e.path, nbt });
    }
}

// ---------- 群系 tag 解析（跨源合并；#嵌套引用展开；replace 记录但不实现覆盖语义） ----------
const tagValues = new Map(); // ns:tagPath -> {values: Set, replaceFiles: [], sources: []}
function tagKey(ns, p) { return `${ns}:${p}`; }
for (const [id, defs] of biomeTags) {
    for (const d of defs) {
        // id 形如 ns:biome_tag/has_structure/village_plains → tag 路径 = has_structure/village_plains
        const rel = id.slice(id.indexOf(':') + 1).replace(/^biome_tag\//, '');
        const ns = id.slice(0, id.indexOf(':'));
        const key = tagKey(ns, rel);
        if (!tagValues.has(key)) tagValues.set(key, { values: new Set(), replaceFiles: [], sources: [], empty: true });
        const agg = tagValues.get(key);
        agg.sources.push(`${d.source}::${d.file}`);
        const vals = Array.isArray(d.json?.values) ? d.json.values : [];
        for (const v of vals) {
            if (typeof v === 'string') { agg.values.add(v); }
            else if (v && typeof v === 'object' && typeof v.id === 'string') { agg.values.add(v.id); }
        }
        if (d.json?.replace === true) agg.replaceFiles.push(`${d.source}::${d.file}`);
        if (vals.length > 0) agg.empty = false;
    }
}
// 展开 #嵌套引用（带环保护）
function resolveTagValues(key, seen = new Set()) {
    if (seen.has(key)) return new Set();
    seen.add(key);
    const agg = tagValues.get(key);
    if (!agg) return new Set(['<悬空 tag>']);
    const out = new Set();
    for (const v of agg.values) {
        if (v.startsWith('#')) {
            const ref = v.slice(1);
            for (const rv of resolveTagValues(ref, seen)) out.add(rv);
        } else out.add(v);
    }
    return out;
}
function resolveBiomeSet(raw) {
    // 返回 {refs: [引用（#tag 或 群系id）], biomes: Set<群系id>, unresolvedTags: [tag 引用]}
    const refs = [];
    if (typeof raw === 'string') refs.push(raw);
    else if (Array.isArray(raw)) { for (const r of raw) if (typeof r === 'string') refs.push(r); }
    else if (raw && typeof raw === 'object' && Array.isArray(raw.values)) { for (const r of raw.values) if (typeof r === 'string') refs.push(r); }
    const biomes = new Set();
    const unresolvedTags = [];
    const seenTags = new Set();
    const walk = (ref, depth) => {
        if (depth > 8) return;
        if (ref.startsWith('#')) {
            const tk = ref.slice(1);
            if (seenTags.has(tk)) return;
            seenTags.add(tk);
            const norm = tk.includes('/') || tk.includes(':') ? tk : null;
            // tag 引用解析：先按原样找，找不到再试 minecraft: 前缀
            let key = tk.includes(':') ? tk : `minecraft:${tk}`;
            if (!tagValues.has(key) && !tk.includes(':')) key = `minecraft:${tk}`;
            if (!tagValues.has(key)) { unresolvedTags.push(ref); return; }
            const agg = tagValues.get(key);
            for (const v of agg.values) walk(v, depth + 1);
            for (const v of resolveTagValues(key)) if (!v.startsWith('#')) biomes.add(v);
        } else {
            biomes.add(ref.includes(':') ? ref : `minecraft:${ref}`);
        }
    };
    for (const r of refs) walk(r, 0);
    return { refs, biomes: [...biomes], unresolvedTags };
}

// ---------- 结构目录 + 异常 ----------
const structureCatalog = {};
for (const [id, defs] of structures) {
    if (defs.length > 1) {
        // minecraft: 命名空间重复 = mod 有意覆盖原版结构（常见做法）→ warn 提示核对；
        // 非原版命名空间重复 = mod 间意外撞车 → critical。
        const vanillaOverride = id.startsWith('minecraft:');
        addAnomaly({
            code: 'STRUCT_DUP_ID', severity: vanillaOverride ? 'warn' : 'critical', subject: id,
            detail: vanillaOverride
                ? `原版结构 id 在 ${defs.length} 个源里定义（mod 覆盖原版——加载时按包优先级取胜者；核对覆盖是否符合意图）`
                : `同一结构 id 在 ${defs.length} 个源里定义（mod 间撞车，加载时按包优先级覆盖，行为不直观）`,
            evidence: defs.map((d) => `${d.source}::${d.file}`),
        });
    }
    const d = defs[0];
    const j = d.json || {};
    const step = typeof j.step === 'string' ? j.step : null;
    const biomeInfo = j.biomes !== undefined ? resolveBiomeSet(j.biomes) : null;
    // 群系维度画像
    let dimProfile = 'unresolved';
    if (biomeInfo && biomeInfo.biomes.length > 0) {
        const dims = new Set();
        let modCount = 0;
        for (const b of biomeInfo.biomes) {
            // 只有 minecraft: 命名空间才查原版表；其它命名空间一律算 mod 群系（静态不可证维度）
            const dd = b.startsWith('minecraft:') ? VANILLA_BIOME_DIM(b.slice('minecraft:'.length)) : null;
            if (dd === null) modCount++;
            else if (dd !== 'void') dims.add(dd);
        }
        dimProfile = dims.size === 0 ? (modCount > 0 ? 'unknown(mod biomes)' : 'void')
            : dims.size === 1 ? [...dims][0]
            : 'mixed(' + [...dims].join('+') + ')';
        if (modCount > 0) dimProfile += `+${modCount}mod?`;
    }
    structureCatalog[id] = {
        source: d.source, file: d.file,
        type: typeof j.type === 'string' ? j.type : null,
        step, stepKnown: step === null ? null : KNOWN_STEPS.has(step),
        biomes: biomeInfo ? { refs: biomeInfo.refs, resolved: biomeInfo.biomes, unresolvedTags: biomeInfo.unresolvedTags } : null,
        dimensionProfile: dimProfile,
        spawnOverrides: j.spawn_overrides && typeof j.spawn_overrides === 'object' ? Object.keys(j.spawn_overrides) : null,
        jigsaw: j.start_pool !== undefined ? {
            startPool: j.start_pool, size: j.size ?? null,
            maxDistanceFromCenter: j.max_distance_from_center ?? null,
            terrainAdaptation: j.terrain_adaptation ?? null,
            projectStartToHeightmap: j.project_start_to_heightmap ?? null,
            useExpansionHack: j.use_expansion_hack ?? null,
            startHeight: j.start_height ?? null,
        } : null,
        sets: [],
    };
    // 结构级异常
    if (step !== null && !KNOWN_STEPS.has(step)) {
        addAnomaly({ code: 'STRUCT_STEP_UNKNOWN', severity: 'warn', subject: id, detail: `step="${step}" 不在 1.21.1 GenerationStep.Structures 枚举里（加载会报错）`, evidence: [`${d.source}::${d.file}`] });
    }
    if (biomeInfo) {
        for (const t of biomeInfo.unresolvedTags) {
            // c: 命名空间 = Fabric 通用 tag 约定；本组包经 Sinytra Connector 跑 Fabric mod，
            // c: tag 是否由 Connector/forgified-fabric-api 在运行时合成，静态无法判定 → 降级待实测。
            const isCFabric = t.startsWith('#c:');
            addAnomaly({
                code: isCFabric ? 'STRUCT_BIOME_TAG_MISSING_C' : 'STRUCT_BIOME_TAG_MISSING',
                severity: isCFabric ? 'warn' : 'critical', subject: id,
                detail: isCFabric
                    ? `群系引用 ${t}（Fabric c: 通用 tag）在所有源里都没有 tag 文件；若 Connector 不在运行时合成它，此结构群系门永远不通过——以实测阶段日志为准`
                    : `群系引用 ${t} 在所有源里都找不到 tag 文件 → 群系门永远不通过`,
                evidence: [`${d.source}::${d.file}`],
            });
        }
        if (biomeInfo.refs.length === 0) {
            addAnomaly({ code: 'STRUCT_NO_BIOMES', severity: 'warn', subject: id, detail: 'biomes 字段缺失或为空形状', evidence: [`${d.source}::${d.file}`] });
        }
    }
    if (j.start_pool !== undefined) {
        const poolKey = String(j.start_pool);
        const poolId = poolKey.includes(':') ? poolKey : null; // start_pool 是 template_pool 的 id（ns:path）
        // 池的注册键 = <ns>:template_pool/<path>；start_pool 写法 = <ns>:<path>
        let found = false;
        if (poolId) {
            const [pns, ppath] = poolId.split(':');
            found = pools.has(`${pns}:template_pool/${ppath}`);
        }
        if (!found) {
            addAnomaly({ code: 'STRUCT_START_POOL_DANGLING', severity: 'critical', subject: id, detail: `start_pool=${poolKey} 没有对应的 worldgen/template_pool 定义 → 生成时必炸`, evidence: [`${d.source}::${d.file}`] });
        }
    }
}

// ---------- 结构集目录 + 异常 ----------
const setCatalog = {};
const structureToSets = new Map(); // structureId -> [setId]
for (const [id, defs] of sets) {
    if (defs.length > 1) {
        const vanillaOverride = id.startsWith('minecraft:');
        addAnomaly({
            code: 'SET_DUP_ID', severity: vanillaOverride ? 'warn' : 'critical', subject: id,
            detail: vanillaOverride
                ? `原版 structure_set id 在 ${defs.length} 个源里定义（mod 覆盖原版集——常见做法；核对成员/放置是否符合意图）`
                : `同一 structure_set id 在 ${defs.length} 个源里定义（mod 间撞车）`,
            evidence: defs.map((d) => `${d.source}::${d.file}`),
        });
    }
    const d = defs[0];
    const j = d.json || {};
    const members = Array.isArray(j.structures) ? j.structures : [];
    const placement = j.placement && typeof j.placement === 'object' ? j.placement : {};
    const memberIds = [];
    for (const m of members) {
        if (!m || typeof m.structure !== 'string') continue;
        memberIds.push(m.structure);
        if (!structures.has(m.structure)) {
            addAnomaly({ code: 'SET_DANGLING_STRUCTURE', severity: 'critical', subject: id, detail: `成员 ${m.structure} 没有 structure 定义（悬空引用）`, evidence: [`${d.source}::${d.file}`] });
        } else {
            if (!structureToSets.has(m.structure)) structureToSets.set(m.structure, []);
            structureToSets.get(m.structure).push(id);
            structureCatalog[m.structure] && (structureCatalog[m.structure].sets.push(id));
        }
    }
    if (members.length === 0) {
        addAnomaly({ code: 'SET_EMPTY', severity: 'warn', subject: id, detail: 'structures 列表为空（空集不生成任何东西）', evidence: [`${d.source}::${d.file}`] });
    }
    const spacing = placement.spacing, separation = placement.separation, frequency = placement.frequency;
    if (typeof spacing === 'number' && typeof separation === 'number' && separation >= spacing) {
        addAnomaly({ code: 'SET_SEP_GEQ_SPACING', severity: 'warn', subject: id, detail: `separation(${separation}) >= spacing(${spacing})：相邻间距约束失效（编辑器 schema 也拒绝）`, evidence: [`${d.source}::${d.file}`] });
    }
    if (typeof frequency === 'number' && frequency <= 0) {
        addAnomaly({ code: 'SET_FREQ_ZERO', severity: 'warn', subject: id, detail: `frequency=${frequency}：每个候选格都跳过 → 永不生成`, evidence: [`${d.source}::${d.file}`] });
    }
    if (placement.type === 'minecraft:random_spread' && (spacing === undefined || spacing === null || spacing < 1)) {
        addAnomaly({ code: 'SET_BAD_SPACING', severity: 'warn', subject: id, detail: `random_spread 缺少合法 spacing（当前 ${JSON.stringify(spacing)}）`, evidence: [`${d.source}::${d.file}`] });
    }
    // 排除区悬空
    const ez = placement.exclusion_zone;
    if (ez && typeof ez.other_set === 'string' && !sets.has(ez.other_set)) {
        addAnomaly({ code: 'SET_EXCLUSION_DANGLING', severity: 'warn', subject: id, detail: `exclusion_zone.other_set=${ez.other_set} 不存在`, evidence: [`${d.source}::${d.file}`] });
    }
    // preferred_biomes 的 tag 检查
    let preferred = null;
    if (placement.preferred_biomes !== undefined) {
        const pi = resolveBiomeSet(placement.preferred_biomes);
        preferred = { refs: pi.refs, resolved: pi.biomes, unresolvedTags: pi.unresolvedTags };
        for (const t of pi.unresolvedTags) {
            addAnomaly({ code: 'SET_PREFERRED_TAG_MISSING', severity: 'warn', subject: id, detail: `preferred_biomes 引用 ${t} 无 tag 文件`, evidence: [`${d.source}::${d.file}`] });
        }
    }
    setCatalog[id] = {
        source: d.source, file: d.file,
        placementType: placement.type ?? null,
        spacing: spacing ?? null, separation: separation ?? null,
        salt: placement.salt ?? null, frequency: frequency ?? null,
        spreadType: placement.spread_type ?? null,
        frequencyReductionMethod: placement.frequency_reduction_method ?? null,
        locateOffset: placement.locate_offset ?? null,
        exclusionZone: ez ?? null,
        preferredBiomes: preferred,
        members: members.map((m) => ({ structure: m.structure, weight: m.weight ?? 1 })),
    };
}

// salt 碰撞（同 salt + 同 spacing 的 random_spread 集 → 同一张网格，群系/step 重叠时建筑会叠在一起）
const saltGrid = new Map();
for (const [id, c] of Object.entries(setCatalog)) {
    if (c.placementType === 'minecraft:random_spread' && c.salt !== null && c.spacing !== null) {
        const k = `${c.salt}@${c.spacing}`;
        if (!saltGrid.has(k)) saltGrid.set(k, []);
        saltGrid.get(k).push(id);
    }
}
for (const [k, ids] of saltGrid) {
    if (ids.length > 1) {
        addAnomaly({ code: 'SET_SALT_COLLISION', severity: 'info', subject: ids.join(' / '), detail: `salt+spacing 相同（${k}）→ 候选格完全重合；若群系/step 也重叠，建筑可能互相生成在同一格`, evidence: ids.map((i) => `${setCatalog[i].source}::${setCatalog[i].file}`) });
    }
}

// ---------- 孤儿结构（不在任何集里 → 自然生成永远不会出现；/locate 也找不到） ----------
for (const [id, c] of Object.entries(structureCatalog)) {
    if (c.sets.length === 0) {
        const testish = /example|test/i.test(id) || /example|test/i.test(c.source);
        addAnomaly({ code: 'STRUCT_ORPHAN', severity: testish ? 'info' : 'warn', subject: id, detail: `没有被任何 structure_set 引用 → 不会自然生成（/locate 必失败）。${testish ? '看名字像示例/测试结构，可能是故意的' : ''}`, evidence: [`${c.source}::${c.file}`] });
    }
}

// ---------- 模板 NBT 校验异常 ----------
const templateCatalog = {};
for (const [id, defs] of templates) {
    const d = defs[0];
    templateCatalog[id] = { source: d.source, file: d.file, validated: d.nbt ? d.nbt.ok : null };
    if (d.nbt && !d.nbt.ok) {
        addAnomaly({ code: 'TEMPLATE_NBT_CORRUPT', severity: 'critical', subject: id, detail: `结构模板 NBT 损坏：${d.nbt.error.error}（byte ${d.nbt.error.byteOffset}，文件 ${d.nbt.bytes}B）→ 生成到含此模板的区块时加载失败`, evidence: [`${d.source}::${d.file}`] });
    } else if (d.nbt && d.nbt.ok) {
        // 形状检查（弱校验：模板应有 size/palette/blocks/entities）
        // validateNbt 目前只做字节级校验，形状在 measure 阶段由游戏日志兜底；此处不重复解析。
    }
}

// ---------- 池内引用 → 模板/池存在性（浅链） ----------
// location = 模板引用（data/<ns>/structure/<path>.nbt，单数！）；
// fallback = 模板池引用（<ns>:<path> → <ns>:template_pool/<path>；`minecraft:empty` 是内置空池，
// 出处：反编译 net/minecraft/data/worldgen/Pools.java:12,29 —— Pools.EMPTY = minecraft:empty，bootstrap 注册）。
function collectPoolRefs(json, out, depth = 0) {
    if (depth > 4 || !json || typeof json !== 'object') return;
    if (Array.isArray(json)) { for (const x of json) collectPoolRefs(x, out, depth + 1); return; }
    if (typeof json.location === 'string') out.push({ kind: 'template', ref: json.location });
    if (typeof json.fallback === 'string') out.push({ kind: 'pool', ref: json.fallback });
    for (const v of Object.values(json)) if (v && typeof v === 'object') collectPoolRefs(v, out, depth + 1);
}
const BUILTIN_POOLS = new Set(['minecraft:empty']);
for (const [id, defs] of pools) {
    const d = defs[0];
    const refs = [];
    collectPoolRefs(d.json, refs);
    const seenRefs = new Set();
    for (const { kind: k, ref: r } of refs) {
        const dedupKey = k + '|' + r;
        if (seenRefs.has(dedupKey)) continue;
        seenRefs.add(dedupKey);
        if (!r.includes(':')) continue;
        const [ns, p] = r.split(':', 2);
        if (k === 'template') {
            if (!templates.has(`${ns}:${p}`)) {
                addAnomaly({ code: 'POOL_DANGLING_TEMPLATE', severity: 'critical', subject: id, detail: `池元素引用模板 ${r}，但所有源里都没有 data/${ns}/structure/${p}.nbt（若模板在 data/${ns}/structures/（复数）下，见 TEMPLATE_MISPLACED——1.21.1 不加载复数目录）`, evidence: [`${d.source}::${d.file}`] });
            }
        } else {
            if (!BUILTIN_POOLS.has(r) && !pools.has(`${ns}:template_pool/${p}`)) {
                addAnomaly({ code: 'POOL_DANGLING_FALLBACK', severity: 'critical', subject: id, detail: `池 fallback=${r} 指向不存在的模板池（minecraft:empty 为内置空池，除外）`, evidence: [`${d.source}::${d.file}`] });
            }
        }
    }
}

// ---------- 复数 structures/ 目录检测：1.21.1 只读 data/<ns>/structure/（单数），复数目录里的模板不会被加载 ----------
//（出处：design/STRUCTURE_BRIDGE_FEASIBILITY.md F1；1.20.x 的复数路径在 1.21.1 静默失效）
for (const e of scanOut.entries) {
    const mMis = e.path.match(/^(data|assets)\/([^/]+)\/structures\/(.+)\.nbt$/);
    if (mMis) {
        const [, root, ns, p] = mMis;
        const singular = `${root}/${ns}/structure/${p}.nbt`;
        addAnomaly({
            code: 'TEMPLATE_MISPLACED', severity: 'critical', subject: `${ns}:${p}`,
            detail: `模板放在 ${root}/${ns}/structures/（复数）——1.21.1 的 StructureTemplateManager 只读 <ns>/structure/（单数，data 或 assets 根），此模板永远不会被加载；引用它的池会报悬空`,
            evidence: [`${e.source}::${e.path}`, `（应位于 ${singular}）`],
        });
    }
}

// ---------- 统计 ----------
const stats = {
    sources: sourceMeta.length,
    entries: scanOut.entries.length,
    errors: scanOut.errors.length,
    structures: structures.size,
    sets: sets.size,
    pools: pools.size,
    biomeTags: biomeTags.size,
    structureTags: structureTags.size,
    biomeDefs: biomeDefs.size,
    templates: templates.size,
    nbtValidated: NO_NBT ? 0 : templates.size,
    anomalies: {
        critical: anomalies.filter((a) => a.severity === 'critical').length,
        warn: anomalies.filter((a) => a.severity === 'warn').length,
        info: anomalies.filter((a) => a.severity === 'info').length,
    },
};

// ---------- 输出 ----------
const catalog = {
    meta: {
        tool: 'tools/structure-audit/scan.mjs',
        scanTime: new Date().toISOString(),
        sources: sourceList.map((s) => path.resolve(s)),
        vanillaBiomeBaseline: '1.21.1 Biomes.java（反编译，64 群系）',
    },
    stats,
    anomalies,
    structures: structureCatalog,
    sets: setCatalog,
    templates: templateCatalog,
    biomeTags: Object.fromEntries([...tagValues].map(([k, v]) => [k, { values: [...v.values], replaceFiles: v.replaceFiles, sources: v.sources, empty: v.empty }])),
    errors: scanOut.errors.slice(0, 200),
};

if (OUT_JSON) {
    fs.mkdirSync(path.dirname(path.resolve(OUT_JSON)), { recursive: true });
    fs.writeFileSync(OUT_JSON, JSON.stringify(catalog, null, 1));
    log(`JSON → ${OUT_JSON}`);
}

if (OUT_MD) {
    const L = [];
    L.push('# 结构生成条件静态扫描');
    L.push('');
    L.push(`- 时间：${catalog.meta.scanTime}`);
    L.push(`- 源：${sourceList.map((s) => '`' + s + '`').join('、')}`);
    L.push(`- 结构 ${stats.structures} · 结构集 ${stats.sets} · 模板池 ${stats.pools} · 群系 tag ${stats.biomeTags} · 模板 .nbt ${stats.templates}${NO_NBT ? '（未校验）' : ''}`);
    L.push(`- 异常：critical ${stats.anomalies.critical} · warn ${stats.anomalies.warn} · info ${stats.anomalies.info}`);
    L.push('');
    const sevOrder = { critical: 0, warn: 1, info: 2 };
    const sorted = [...anomalies].sort((a, b) => sevOrder[a.severity] - sevOrder[b.severity] || a.code.localeCompare(b.code));
    let curSev = null;
    for (const a of sorted) {
        if (a.severity !== curSev) {
            curSev = a.severity;
            L.push('');
            L.push(`## ${curSev === 'critical' ? '🔴 critical' : curSev === 'warn' ? '🟠 warn' : '⚪ info'}`);
            L.push('');
        }
        L.push(`- **[${a.code}]** ${a.subject}`);
        L.push(`  - ${a.detail}`);
        for (const ev of a.evidence) L.push(`  - 证据：\`${ev}\``);
    }
    L.push('');
    L.push('## 结构目录');
    L.push('');
    L.push('| 结构 id | 源 | type | step | 群系引用 | 维度画像 | 所属集 | spacing/sep/freq |');
    L.push('|---|---|---|---|---|---|---|---|');
    for (const [id, c] of Object.entries(structureCatalog).sort((a, b) => a[0].localeCompare(b[0]))) {
        const setInfo = c.sets.map((s) => {
            const sc = setCatalog[s];
            return sc ? `${s} (${sc.spacing ?? '?'}/${sc.separation ?? '?'}/${sc.frequency ?? '?'})` : s;
        }).join('、') || '—';
        const biomes = c.biomes ? (c.biomes.resolved.length ? `${c.biomes.resolved.length} 个` : (c.biomes.unresolvedTags.length ? `tag 悬空×${c.biomes.unresolvedTags.length}` : '空')) : '无字段';
        L.push(`| ${id} | ${c.source} | ${c.type ?? '—'} | ${c.step ?? '—'}${c.stepKnown === false ? ' ⚠️' : ''} | ${biomes} | ${c.dimensionProfile} | ${setInfo} | |`);
    }
    L.push('');
    fs.mkdirSync(path.dirname(path.resolve(OUT_MD)), { recursive: true });
    fs.writeFileSync(OUT_MD, L.join('\n'));
    log(`MD → ${OUT_MD}`);
}

log(`完成：结构 ${stats.structures} · 集 ${stats.sets} · 模板 ${stats.templates} · 异常 critical=${stats.anomalies.critical} warn=${stats.anomalies.warn} info=${stats.anomalies.info}`);
