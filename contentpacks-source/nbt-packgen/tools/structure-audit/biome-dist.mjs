// structure-audit/biome-dist.mjs - 读 map-pack-v2 BiomeRegionStore 的 .mpb 落盘缓存 → 群系分布
//
// 用途：
//   审计「建筑生成概率条件」时，需要一份"这个整合包里哪些群系真实存在、各占多大"的底。
//   map-pack-v2 的群系预测采样（/biomepreview job 或地图 UI）会把结果按世界落盘成 .mpb，
//   本脚本直接读这些落盘文件，聚合成群系分布，供与 scan.json 的结构群系 tag 交叉。
//   全程离线，不需要起客户端。
//
// .mpb 格式（逆自 BiomeRegionStore.write/read，大端）：
//   整体 zlib 压缩（Java DeflaterOutputStream，RFC1950）；解压后：
//     int    magic       = 0x4D504231 ("MPB1")
//     byte   version     = 1
//     int    centerX, centerZ, radius, step, size
//     int    paletteSize
//     int[paletteSize]   colors        (调色板颜色，本脚本不用)
//     utf [paletteSize]  biomeIds      (DataOutputStream.writeUTF：2字节长度 + UTF-8)
//     short[size*size]   cells         (调色板下标；负数 = 圆外/未知，跳过)
//   文件名 r.<centerX>.<centerZ>.<radius>.<step>.mpb；圆心按 spacing(=radius) 网格铺开，
//   相邻瓦片重叠约 50%，所以"样本占比"是近似覆盖度（重叠对各群系大致同比例放大）。
//
// 用法：
//   node tools/structure-audit/biome-dist.mjs \
//        [--mpb-dir <.../biomes/minecraft/overworld>] \
//        [--out <json>]
//
// 输出 json：{ source, worldUuid, tileCount, steps, radii, bounds, totalSamples,
//              biomeCount, biomes:[{id, samples, pct}]降序, note }
import fs from 'node:fs';
import zlib from 'node:zlib';
import path from 'node:path';

const argv = process.argv.slice(2);
const arg = (name, def = null) => {
    const i = argv.indexOf('--' + name);
    return i >= 0 && argv[i + 1] ? argv[i + 1] : def;
};
const MPB_DIR = arg('mpb-dir',
    'D:\\pcl-mc\\versions\\20261214\\data\\map-pack\\worlds'
    + '\\79c0c991-4fe4-409d-9cf5-2357452d3d7a\\biomes\\minecraft\\overworld');
const OUT = arg('out', '.scratch/structure-audit-20261215/biome-dist.json');

function parseMpb(file) {
    const raw = zlib.inflateSync(fs.readFileSync(file));
    const dv = new DataView(raw.buffer, raw.byteOffset, raw.byteLength);
    let off = 0;
    const i32 = () => { const v = dv.getInt32(off); off += 4; return v; };
    const u8 = () => { const v = dv.getUint8(off); off += 1; return v; };
    const i16 = () => { const v = dv.getInt16(off); off += 2; return v; };
    const utf = () => {
        const len = dv.getUint16(off); off += 2;
        const s = raw.toString('utf8', off, off + len); off += len; return s;
    };
    const magic = i32();
    if (magic !== 0x4d504231) throw new Error(`bad magic in ${file}: 0x${(magic >>> 0).toString(16)}`);
    const version = u8();
    if (version !== 1) throw new Error(`unsupported version ${version} in ${file}`);
    const centerX = i32(), centerZ = i32(), radius = i32(), step = i32(), size = i32();
    const paletteSize = i32();
    if (paletteSize < 0 || paletteSize > 4096) throw new Error(`bad palette size in ${file}`);
    const colors = [];
    for (let i = 0; i < paletteSize; i++) colors.push(i32());
    const biomeIds = [];
    for (let i = 0; i < paletteSize; i++) biomeIds.push(utf());
    const cells = new Int16Array(size * size);
    for (let i = 0; i < cells.length; i++) cells[i] = i16();
    return { version, centerX, centerZ, radius, step, size, biomeIds, cells };
}

const files = fs.readdirSync(MPB_DIR).filter((f) => f.endsWith('.mpb')).sort();
if (files.length === 0) { console.error(`no .mpb files in ${MPB_DIR}`); process.exit(2); }

const tally = new Map();
let total = 0;
let minBX = Infinity, maxBX = -Infinity, minBZ = Infinity, maxBZ = -Infinity;
const steps = new Set(), radii = new Set();
const perTile = [];
for (const f of files) {
    const r = parseMpb(path.join(MPB_DIR, f));
    steps.add(r.step); radii.add(r.radius);
    minBX = Math.min(minBX, r.centerX - r.radius); maxBX = Math.max(maxBX, r.centerX + r.radius);
    minBZ = Math.min(minBZ, r.centerZ - r.radius); maxBZ = Math.max(maxBZ, r.centerZ + r.radius);
    let tileSamples = 0;
    for (let i = 0; i < r.cells.length; i++) {
        const c = r.cells[i];
        if (c < 0) continue; // 圆外/未知
        const id = r.biomeIds[c];
        tally.set(id, (tally.get(id) || 0) + 1);
        total++; tileSamples++;
    }
    perTile.push({ file: f, center: [r.centerX, r.centerZ], radius: r.radius, step: r.step, size: r.size, samples: tileSamples });
}

const biomes = [...tally.entries()]
    .map(([id, n]) => ({ id, samples: n, pct: +(100 * n / total).toFixed(3) }))
    .sort((a, b) => b.samples - a.samples || a.id.localeCompare(b.id));

const worldUuid = path.basename(path.dirname(path.dirname(path.dirname(path.dirname(MPB_DIR)))));
const out = {
    source: MPB_DIR,
    worldUuid,
    tileCount: files.length,
    steps: [...steps],
    radii: [...radii],
    bounds: { minBX, maxBX, minBZ, maxBZ },
    totalSamples: total,
    biomeCount: biomes.length,
    biomes,
    note: '瓦片圆心按 radius 网格铺开、相邻重叠约 50%；pct 为样本占比（近似覆盖度，重叠对各群系大致同比例）。',
    perTile,
};
fs.mkdirSync(path.dirname(OUT), { recursive: true });
fs.writeFileSync(OUT, JSON.stringify(out, null, 1));
console.log(`tiles=${files.length}  biomes=${biomes.length}  samples=${total}`);
console.log(`bounds X[${minBX}..${maxBX}] Z[${minBZ}..${maxBZ}]  steps=${[...steps]} radii=${[...radii]}`);
console.log('top 20 群系:');
for (const b of biomes.slice(0, 20)) console.log(`  ${b.pct.toFixed(2).padStart(6)}%  ${b.id}`);
console.log('->', OUT);