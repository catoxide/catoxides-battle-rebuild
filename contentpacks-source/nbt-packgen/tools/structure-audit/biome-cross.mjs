// tools/structure-audit/biome-cross.mjs - mapv2 群系预测落盘数据 × scan.json 结构群系门交叉分析
//
// 用途：
//   读 map-pack-v2 落盘的群系预测瓦片（.mpb，SurfaceBiomeSampler 地表采样），建出「这个世界实际有哪些
//   地表群系」，再跟 scan.json 里每个结构的 biomes.resolved（结构群系 tag 解析出的群系 id）交叉，
//   回答「建筑生成概率条件」的核心问题：这个结构要的群系，世界里到底有没有。
//
// 机制依据（map-pack-v2 源码，已核对）：
//   - .mpb 格式：BiomeRegionStore.write —— zlib 压缩；MPB1 magic + version + 圆心/半径/步长/尺寸
//     + 调色板(colors+biomeIds) + cells(short 调色板下标，-1=圆外 UNKNOWN)。
//   - 格子坐标：PreviewScheduler.Job.sampleRow —— x = centerX - radius + col*step，z = centerZ - radius + row*step。
//   - 群系门：StructureService.selectVariant —— variant.structure().biomes().contains(sample.biome())，
//     采样高度 sampleHeights = {minY+8, seaLevel, seaLevel+32}（地表/水下/地下三档）。
//
// 边界（重要）：
//   - .mpb 是**地表**采样（depth=0），不含洞穴/地下群系（deep_dark、*caves 等）。结构 resolved 群系
//     若全是地下群系（如 ancient_city→deep_dark），地表数据判不了 → 标 underground_only，不算异常。
//   - 群系分布跟世界种子绑定；本分析用指定世界（world.json 里的 seed）的采样数据，结论只对该世界成立。
//   - 「群系门可满足」≠「结构一定生成」：还要过放置(spacing/separation/frequency)、模板完整性、
//     生成上下文等关。本分析只判群系门这一关，其余见 scan.json 的静态异常。
//
// 用法：
//   node tools/structure-audit/biome-cross.mjs \
//     --mpb-dir "D:\pcl-mc\versions\20261214\data\map-pack\worlds\<uuid>\biomes\minecraft\overworld" \
//     --scan .scratch/structure-audit-20261215/scan.json \
//     --out .scratch/structure-audit-20261215
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';

const argv = process.argv.slice(2);
const arg = (n, d = null) => { const i = argv.indexOf('--' + n); return i >= 0 && argv[i + 1] ? argv[i + 1] : d; };
const MPB_DIR = arg('mpb-dir');
const SCAN = arg('scan');
const OUT = arg('out', '.');
if (!MPB_DIR || !SCAN) {
    console.error('用法: node tools/structure-audit/biome-cross.mjs --mpb-dir <瓦片目录> --scan <scan.json> [--out <目录>]');
    process.exit(2);
}
fs.mkdirSync(OUT, { recursive: true });
const log = (...a) => console.log(...a);

// ---------- .mpb 解析（对齐 BiomeRegionStore.write，Java DataOutputStream 大端） ----------
const MPB_MAGIC = 0x4d504231; // "MPB1"
function readMpb(file) {
    const buf = zlib.inflateSync(fs.readFileSync(file));
    let off = 0;
    const i32 = () => { const v = buf.readInt32BE(off); off += 4; return v; };
    const u8 = () => buf.readUInt8(off++);
    const i16 = () => { const v = buf.readInt16BE(off); off += 2; return v; };
    const u16 = () => { const v = buf.readUInt16BE(off); off += 2; return v; };
    const utf = () => { const l = u16(); const s = buf.toString('utf8', off, off + l); off += l; return s; };
    if (i32() !== MPB_MAGIC) throw new Error('bad magic: ' + file);
    const version = u8();
    if (version !== 1) throw new Error('unsupported version ' + version + ': ' + file);
    const centerX = i32(), centerZ = i32(), radius = i32(), step = i32(), size = i32();
    const paletteSize = i32();
    const colors = []; for (let i = 0; i < paletteSize; i++) colors.push(i32());
    const biomeIds = []; for (let i = 0; i < paletteSize; i++) biomeIds.push(utf());
    const cells = new Int16Array(size * size);
    for (let i = 0; i < cells.length; i++) cells[i] = i16();
    return { file, centerX, centerZ, radius, step, size, biomeIds, cells };
}

// ---------- 读全部瓦片，建世界地表群系集合 + 每群系空间画像 ----------
const files = [];
(function walk(dir) {
    for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
        const p = path.join(dir, e.name);
        if (e.isDirectory()) walk(p);
        else if (e.name.endsWith('.mpb')) files.push(p);
    }
})(MPB_DIR);
files.sort();
if (files.length === 0) { console.error('没找到 .mpb 瓦片：' + MPB_DIR); process.exit(3); }

const worldBiomes = new Map(); // id -> {count, minX, maxX, minZ, maxZ, tiles:Set}
let totalCells = 0, knownCells = 0;
const tileMeta = [];
for (const f of files) {
    const t = readMpb(f);
    const { centerX, centerZ, radius, step, size, biomeIds, cells } = t;
    const seenInTile = new Set();
    for (let row = 0; row < size; row++) {
        const z = centerZ - radius + row * step;
        const base = row * size;
        for (let col = 0; col < size; col++) {
            totalCells++;
            const pi = cells[base + col];
            if (pi < 0) continue; // UNKNOWN（圆外）
            knownCells++;
            const x = centerX - radius + col * step;
            const id = biomeIds[pi];
            seenInTile.add(id);
            let rec = worldBiomes.get(id);
            if (!rec) { rec = { count: 0, minX: x, maxX: x, minZ: z, maxZ: z, tiles: new Set() }; worldBiomes.set(id, rec); }
            rec.count++;
            if (x < rec.minX) rec.minX = x;
            if (x > rec.maxX) rec.maxX = x;
            if (z < rec.minZ) rec.minZ = z;
            if (z > rec.maxZ) rec.maxZ = z;
        }
    }
    const baseName = path.basename(f);
    for (const id of seenInTile) worldBiomes.get(id).tiles.add(baseName);
    tileMeta.push({ file: baseName, centerX, centerZ, radius, step, size, biomes: seenInTile.size });
}
const worldSet = new Set(worldBiomes.keys());
log(`瓦片 ${files.length} 片，采样点 ${knownCells}/${totalCells}（圆外 ${totalCells - knownCells}），世界地表群系 ${worldSet.size} 种`);

// ---------- 世界元信息（world.json，追溯用） ----------
let worldMeta = null;
try {
    const worldsRoot = path.resolve(MPB_DIR, '..', '..', '..'); // .../worlds/<uuid>/biomes/<ns>/<dim> → worlds
    const uuid = path.basename(path.resolve(MPB_DIR, '..', '..', '..'));
    const wj = path.join(worldsRoot, uuid, 'world.json');
    if (fs.existsSync(wj)) worldMeta = JSON.parse(fs.readFileSync(wj, 'utf8'));
} catch { /* 追溯信息可选 */ }

// ---------- scan.json 交叉 ----------
const scan = JSON.parse(fs.readFileSync(SCAN, 'utf8'));
const structures = scan.structures || {};
const anomalies = scan.anomalies || [];
const anomBySubject = new Map();
for (const a of anomalies) {
    if (!anomBySubject.has(a.subject)) anomBySubject.set(a.subject, []);
    anomBySubject.get(a.subject).push(a);
}

// 地下群系启发式：地表采样看不到它们，只能单独标注（不是异常）
function isCaveLike(id) {
    const p = String(id).toLowerCase();
    return /cave/.test(p) || /deep_dark/.test(p) || /drippy/.test(p) || /lush/.test(p)
        || /verdan/.test(p) || /underground/.test(p) || /abyss/.test(p) || /moss_.?cave/.test(p);
}

const perStructure = {};
const counts = { ok: 0, underground_only: 0, no_match: 0, no_resolved: 0 };
for (const [id, s] of Object.entries(structures)) {
    const resolved = (s.biomes && s.biomes.resolved) || [];
    const unresolvedTags = (s.biomes && s.biomes.unresolvedTags) || [];
    const overlap = resolved.filter((b) => worldSet.has(b));
    const missing = resolved.filter((b) => !worldSet.has(b));
    const caveMissing = missing.filter(isCaveLike);
    const anom = (anomBySubject.get(id) || []).map((a) => a.code + ':' + a.severity);
    let status;
    if (resolved.length === 0) status = 'no_resolved';
    else if (overlap.length > 0) status = 'ok';
    else if (caveMissing.length === missing.length) status = 'underground_only';
    else status = 'no_match';
    counts[status]++;
    perStructure[id] = {
        status,
        dimensionProfile: s.dimensionProfile || null,
        resolved, overlap, missing, caveMissing, unresolvedTags,
        sets: s.sets || [],
        anomalies: anom,
        overlapExtent: overlap.map((b) => {
            const r = worldBiomes.get(b);
            return { biome: b, samples: r.count, tiles: r.tiles.size, extent: [r.minX, r.minZ, r.maxX, r.maxZ] };
        }),
    };
}

// ---------- 输出 JSON ----------
const worldBiomeSummary = {};
for (const [id, r] of [...worldBiomes.entries()].sort((a, b) => b[1].count - a[1].count)) {
    worldBiomeSummary[id] = { samples: r.count, tiles: r.tiles.size, extent: [r.minX, r.minZ, r.maxX, r.maxZ] };
}
const summary = {
    meta: {
        tool: 'tools/structure-audit/biome-cross.mjs',
        time: new Date().toISOString(),
        mpbDir: MPB_DIR,
        world: worldMeta ? { id: worldMeta.worldId, seed: String(worldMeta.seed), name: worldMeta.name } : null,
        scan: SCAN,
        tiles: files.length,
        sampledCells: knownCells,
        worldSurfaceBiomes: worldSet.size,
        structures: Object.keys(structures).length,
        caveat: '地表采样（depth=0），不含洞穴/地下群系；群系门可满足≠结构一定生成',
    },
    counts,
    worldBiomes: worldBiomeSummary,
    perStructure,
};
fs.writeFileSync(path.join(OUT, 'biome-cross.json'), JSON.stringify(summary, null, 1));
log('JSON ->', path.join(OUT, 'biome-cross.json'));

// ---------- 输出 Markdown（异常优先） ----------
const L = [];
L.push('# 建筑生成概率条件：群系门交叉分析');
L.push('');
const w = summary.meta.world;
L.push(`- 数据来源：mapv2 群系预测落盘（${files.length} 片 .mpb，${knownCells} 个地表采样点）`);
if (w) L.push(`- 世界：\`${w.name}\`（uuid ${w.id}，seed **${w.seed}**）—— 结论只对该世界成立`);
L.push(`- 交叉对象：scan.json ${Object.keys(structures).length} 个结构的 biomes.resolved`);
L.push(`- 世界地表群系：**${worldSet.size} 种**`);
L.push(`- ⚠️ 口径：**.mpb 是地表采样（depth=0），不含洞穴/地下群系**；「群系门可满足」≠「结构一定生成」（还要过放置/模板/上下文关）`);
L.push('');
L.push('## 总览');
L.push('');
L.push('| 状态 | 数量 | 含义 |');
L.push('|---|---|---|');
L.push(`| ok | ${counts.ok} | 结构要的群系里至少一个在世界地表出现 → 群系门可满足 |`);
L.push(`| underground_only | ${counts.underground_only} | resolved 群系全是地下群系（deep_dark/caves 等），地表采样判不了 → **不是异常**，需地下采样才能确认 |`);
L.push(`| no_match | ${counts.no_match} | resolved 群系一个都没在地表出现、且不像纯地下 → **重点排查**（群系悬空/群系 mod 没生效） |`);
L.push(`| no_resolved | ${counts.no_resolved} | scan 阶段就没解析出任何群系（tag 悬空或结构无群系限制） |`);
L.push('');

// no_match + no_resolved：重点异常
const problem = Object.entries(perStructure).filter(([, v]) => v.status === 'no_match' || v.status === 'no_resolved');
L.push(`## 重点排查：群系门可能不满足（${problem.length} 个）`);
L.push('');
if (problem.length === 0) L.push('（无）');
else {
    L.push('| 结构 | 状态 | resolved 群系（世界里没有的） | 未解析 tag | scan 异常 |');
    L.push('|---|---|---|---|---|');
    for (const [id, v] of problem.sort((a, b) => a[0].localeCompare(b[0]))) {
        L.push(`| ${id} | ${v.status} | ${v.missing.join(', ') || '（空）'} | ${v.unresolvedTags.join(', ') || '—'} | ${v.anomalies.join(', ') || '—'} |`);
    }
}
L.push('');

// underground_only：需地下采样确认
const under = Object.entries(perStructure).filter(([, v]) => v.status === 'underground_only');
L.push(`## 需地下采样确认：群系全是地下群系（${under.length} 个，地表采样判不了）`);
L.push('');
if (under.length === 0) L.push('（无）');
else {
    L.push('| 结构 | 地下群系 | scan 异常 |');
    L.push('|---|---|---|');
    for (const [id, v] of under.sort((a, b) => a[0].localeCompare(b[0]))) {
        L.push(`| ${id} | ${v.missing.join(', ')} | ${v.anomalies.join(', ') || '—'} |`);
    }
}
L.push('');

// 世界地表群系清单
L.push(`## 世界地表群系清单（${worldSet.size} 种，按采样点数）`);
L.push('');
L.push('| 群系 | 采样点 | 覆盖瓦片 | X 范围 | Z 范围 |');
L.push('|---|---|---|---|---|');
for (const [id, r] of Object.entries(worldBiomeSummary)) {
    L.push(`| ${id} | ${r.samples} | ${r.tiles} | ${r.extent[0]}~${r.extent[2]} | ${r.extent[1]}~${r.extent[3]} |`);
}
L.push('');
fs.writeFileSync(path.join(OUT, 'biome-cross.md'), L.join('\n'));
log('报告 ->', path.join(OUT, 'biome-cross.md'));
log('完成。');