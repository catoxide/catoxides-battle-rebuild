// structure-audit/measure.mjs - 游戏内批量 /locate structure 实测驱动（2026-12-15，20261214 组包审计）
//
// 用途：
//   对着跑着 mcdev 客户端探针的实例，批量执行 `/locate structure <id>`，记录每个结构的
//   最近实例坐标与从出生点出发的水平距离；产出异常优先的实测报告。静态条件（群系门/间距/
//   模板完整性）来自 scan.mjs 的 catalog，两边在报告里交叉。
//
// 机制依据（1.21.1 反编译，已逐条核对）：
//   - /locate structure 支持 ResourceOrTagKey；搜索半径 100 环（LocateCommand.java:53,116）。
//   - 磁盘上已有的 structure start 走快路径（不生成区块）；未生成区块先过离线群系门
//     （canCreateStructure → findValidGenerationPoint），通过后才生成到 STRUCTURE_STARTS
//     （ChunkGenerator.getStructureGeneratingAt + StructureCheck.checkStart）。
//   - 控制台源位置 = 世界出生点；客户端探针 /command 走玩家 connection（位置 = 玩家脚下）。
//   - 结果消息里的 [x, ~, z] 数字与语言无关；距离自己从出生点算（不依赖 zh/en 文案）。
//
// 用法：
//   node tools/structure-audit/measure.mjs --probe http://127.0.0.1:39002 \
//        --catalog .scratch/structure-audit-20261215/scan.json \
//        --out .scratch/structure-audit-20261215 \
//        [--gamedir "D:\pcl-mc\versions\20261214"] \
//        [--world-name audit-20261214] [--seed 20261214] \
//        [--token mcdev] [--only id1,id2 | --only-file ids.txt] [--skip id1,id2] \
//        [--per-timeout-ms 90000] [--max-structures N] [--resume] [--no-world] \
//        [--measure-dim-gated] [--skip-log-scan]
//
//   结果实时追加到 <out>/measure-results.jsonl（可 --resume 续跑）；
//   结束后写 <out>/measure-results.md（异常优先）与 <out>/runtime-log-anomalies.json。
//
// 边界：
//   - 下界/末地维度结构默认跳过（主世界 /locate 搜不到它们，属预期而非异常；--measure-dim-gated 可强跑）。
//   - 超时≠失败：/locate 在服务器线程上继续跑，后续命令排队；超时条目记 timeout，不阻塞批次。
//   - 聊天环形缓冲会挤掉旧行：每个结构发送前快照聊天行，只认「快照里没有的、含该 id 的新行」。
import fs from 'node:fs';
import path from 'node:path';

// ---------- 参数 ----------
const argv = process.argv.slice(2);
const arg = (name, def = null) => {
    const i = argv.indexOf('--' + name);
    return i >= 0 && argv[i + 1] ? argv[i + 1] : def;
};
const has = (name) => argv.includes('--' + name);
const PROBE = arg('probe');
const CATALOG = arg('catalog');
const OUT = arg('out');
const TOKEN = arg('token', 'mcdev');
const GAME_DIR = arg('gamedir', 'D:\\pcl-mc\\versions\\20261214');
const WORLD_NAME = arg('world-name', 'audit-20261214');
const SEED = arg('seed', '20261214');
const PER_TIMEOUT = Number(arg('per-timeout-ms', '90000'));
let MAX_STRUCTURES = arg('max-structures') ? Number(arg('max-structures')) : Infinity;
const RESUME = has('resume');
const NO_WORLD = has('no-world');
const MEASURE_DIM_GATED = has('measure-dim-gated');
const SKIP_LOG_SCAN = has('skip-log-scan');
if (!PROBE || !CATALOG || !OUT) {
    console.error('用法: node tools/structure-audit/measure.mjs --probe <url> --catalog <scan.json> --out <dir> [选项见文件头]');
    process.exit(2);
}
fs.mkdirSync(OUT, { recursive: true });
const RESULTS_JSONL = path.join(OUT, 'measure-results.jsonl');
const log = (...a) => console.log(...a);

// ---------- HTTP ----------
async function probe(method, p, body) {
    const headers = { 'X-Mcdev-Token': TOKEN };
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    const res = await fetch(PROBE.replace(/\/$/, '') + p, {
        method,
        headers,
        body: body !== undefined ? JSON.stringify(body) : undefined,
        signal: AbortSignal.timeout(30000),
    });
    let json = null;
    try { json = await res.json(); } catch { /* 非 JSON 响应 */ }
    return { status: res.status, json };
}
async function probeRetry(method, p, body, times = 5, intervalMs = 2000) {
    let lastErr;
    for (let i = 0; i < times; i++) {
        try { return await probe(method, p, body); }
        catch (e) { lastErr = e; await sleep(intervalMs); }
    }
    throw lastErr;
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

// ---------- id 的整词匹配（防止 A id 是 B id 前缀时串台） ----------
const ID_CHAR = /[a-z0-9_.\-/]/;
function lineHasId(line, id) {
    let idx = line.indexOf(id);
    while (idx >= 0) {
        const before = idx > 0 ? line[idx - 1] : '';
        const after = idx + id.length < line.length ? line[idx + id.length] : '';
        if (!ID_CHAR.test(before) && !ID_CHAR.test(after)) return true;
        idx = line.indexOf(id, idx + 1);
    }
    return false;
}

// ---------- catalog ----------
const catalog = JSON.parse(fs.readFileSync(CATALOG, 'utf8'));
const structures = catalog.structures || {};
// 静态异常索引：id → 相关异常
const anomaliesBySubject = new Map();
for (const a of catalog.anomalies || []) {
    if (!anomaliesBySubject.has(a.subject)) anomaliesBySubject.set(a.subject, []);
    anomaliesBySubject.get(a.subject).push(a);
}
const setCatalog = catalog.sets || {};

// 维度门控判断：维度画像只含 nether/end（且无 overworld/unknown）→ 主世界 locate 必然找不到
function dimGated(profile) {
    if (!profile) return false;
    if (profile.includes('overworld') || profile.includes('unknown') || profile.includes('mixed')) return false;
    return /^(nether|end)(\+\d+mod\?)?$/.test(profile);
}

let ids = Object.keys(structures).sort();
if (arg('only')) ids = arg('only').split(',').map((s) => s.trim()).filter(Boolean);
else if (arg('only-file')) ids = fs.readFileSync(arg('only-file'), 'utf8').split(/\r?\n/).map((s) => s.trim()).filter((s) => s && !s.startsWith('#'));
if (arg('skip')) {
    const skip = new Set(arg('skip').split(',').map((s) => s.trim()));
    ids = ids.filter((id) => !skip.has(id));
}

// 排序：可定位可能性高的先跑（距离数据先拿到；可疑的后跑=对静态发现的确认）
function score(id) {
    const s = structures[id];
    if (!s) return -1000;
    let sc = 0;
    const profile = s.dimensionProfile || 'unresolved';
    if (profile === 'overworld') sc += 100;
    else if (profile.startsWith('mixed')) sc += 40;
    else if (profile.includes('unknown')) sc += 30;
    else if (profile === 'nether' || profile === 'end') sc -= 200;
    if (s.sets && s.sets.length > 0) sc += 50;
    const anom = anomaliesBySubject.get(id) || [];
    for (const a of anom) {
        if (a.code === 'STRUCT_BIOME_TAG_MISSING') sc -= 100;
        if (a.code === 'STRUCT_START_POOL_DANGLING' || a.code === 'TEMPLATE_NBT_CORRUPT') sc -= 60;
        if (a.code === 'STRUCT_ORPHAN') sc -= 40;
        if (a.code === 'TEMPLATE_MISPLACED') sc -= 30;
    }
    return sc;
}
ids.sort((a, b) => score(b) - score(a) || a.localeCompare(b));

// 维度门控默认跳过
const skippedDimGated = [];
if (!MEASURE_DIM_GATED) {
    const kept = [];
    for (const id of ids) {
        if (dimGated(structures[id]?.dimensionProfile)) skippedDimGated.push(id);
        else kept.push(id);
    }
    ids = kept;
}
if (!isFinite(MAX_STRUCTURES)) MAX_STRUCTURES = ids.length;
ids = ids.slice(0, MAX_STRUCTURES);

// ---------- resume ----------
const done = new Map();
if (RESUME && fs.existsSync(RESULTS_JSONL)) {
    for (const line of fs.readFileSync(RESULTS_JSONL, 'utf8').split('\n')) {
        if (!line.trim()) continue;
        try { const r = JSON.parse(line); done.set(r.id, r); } catch { /* 跳过坏行 */ }
    }
    log(`resume：已完成 ${done.size} 个，跳过`);
}

// ---------- 连接探针 & 世界准备 ----------
const status0 = await probeRetry('GET', '/status');
if (!status0.json?.ok || status0.json.data?.side !== 'client') {
    console.error(`探针不是客户端或不可达：${JSON.stringify(status0.json || status0.status)}`);
    process.exit(3);
}
log(`探针在线（loader=${status0.json.data.loader}），inWorld=${status0.json.data.inWorld}`);

let refPos = null;
if (NO_WORLD) {
    if (!status0.json.data.inWorld) { console.error('--no-world 但客户端不在世界里'); process.exit(3); }
} else if (!status0.json.data.inWorld) {
    log(`创建单人世界：name=${WORLD_NAME} seed=${SEED}（gamemode=creative allowCommands=true backup=skip）`);
    const q = new URLSearchParams({ name: WORLD_NAME, mode: 'normal', gamemode: 'creative', allowCommands: 'true', seed: String(SEED), backup: 'skip' });
    const wr = await probeRetry('POST', '/world/singleplayer?' + q.toString(), undefined, 3, 5000);
    if (!wr.json?.ok) { console.error(`世界创建请求失败：${JSON.stringify(wr.json || wr.status)}`); process.exit(3); }
    log('  已提交，等待 inWorld（重型整合包可能要几分钟）...');
    const t0 = Date.now();
    while (Date.now() - t0 < 15 * 60 * 1000) {
        await sleep(3000);
        const st = await probe('GET', '/status').catch(() => null);
        if (st?.json?.ok && st.json.data.inWorld) { log(`  inWorld（${Math.round((Date.now() - t0) / 1000)}s）`); break; }
    }
    const st = await probe('GET', '/status');
    if (!st.json?.data?.inWorld) { console.error('15 分钟内未进入世界'); process.exit(3); }
    // 等玩家出生
    const t1 = Date.now();
    while (Date.now() - t1 < 120 * 1000) {
        if (st.json.data.playerPosX != null) break;
        await sleep(2000);
        const s2 = await probe('GET', '/status').catch(() => null);
        if (s2?.json?.data?.playerPosX != null) { st.json = s2.json; break; }
    }
    await sleep(8000); // 让出生点区块生成稳定一点
} else {
    log('警告：客户端已在世界中——直接使用当前世界与当前位置（非新建固定种子世界）');
}
const stFinal = await probe('GET', '/status');
const d = stFinal.json.data;
if (d.playerPosX == null) { console.error('玩家位置不可用（未出生？）'); process.exit(3); }
refPos = { x: Math.floor(d.playerPosX), y: Math.floor(d.playerPosY), z: Math.floor(d.playerPosZ), dim: d.dimension };
log(`参考点（出生点）：${refPos.x}, ${refPos.y}, ${refPos.z}（${refPos.dim}）`);

// ---------- 批量 /locate ----------
const results = [];
function record(r) {
    results.push(r);
    fs.appendFileSync(RESULTS_JSONL, JSON.stringify(r) + '\n');
}

const COORD_RE = /\[\s*(-?\d+)\s*,\s*~\s*,\s*(-?\d+)\s*\]/;
const GAME_DIST_RE = /(\d+)\s*(?:个方块|blocks away|meters away)/;

for (let i = 0; i < ids.length; i++) {
    const id = ids[i];
    if (done.has(id)) continue;
    const s = structures[id] || {};
    // 发送前聊天快照
    const before = await probe('GET', '/chat/tail?n=100').catch(() => null);
    const beforeLines = new Set(before?.json?.data?.lines || []);
    const t0 = Date.now();
    const sent = await probe('POST', '/command', { cmd: `locate structure ${id}` }).catch((e) => ({ status: 0, json: { error: String(e.message || e) } }));
    if (!sent.json?.ok || !sent.json.data?.sent) {
        record({ id, status: 'send_failed', elapsedMs: Date.now() - t0, raw: JSON.stringify(sent.json || sent.status), static: staticContext(id, s) });
        log(`[${i + 1}/${ids.length}] ${id} -> send_failed`);
        continue;
    }
    // 轮询聊天尾
    let result = null;
    const deadline = Date.now() + PER_TIMEOUT;
    while (Date.now() < deadline) {
        await sleep(800);
        const tail = await probe('GET', '/chat/tail?n=100').catch(() => null);
        const lines = tail?.json?.data?.lines || [];
        for (const line of lines) {
            if (beforeLines.has(line)) continue; // 旧行
            if (!lineHasId(line, id)) continue;
            const m = line.match(COORD_RE);
            if (m) {
                const x = Number(m[1]), z = Number(m[2]);
                const dist = Math.hypot(x - refPos.x, z - refPos.z);
                const gm = line.match(GAME_DIST_RE);
                result = {
                    id, status: 'found', pos: { x, y: null, z },
                    distBlocks: Math.round(dist), distChunks: Math.round(dist / 16),
                    gameDist: gm ? Number(gm[1]) : null,
                    elapsedMs: Date.now() - t0, rawLine: line, static: staticContext(id, s),
                };
            } else {
                // 含 id 但没有坐标 = 失败消息（未注册 / 找不到实例）
                const notRegistered = /未知|无效|不存在|unknown|invalid|no structure/i.test(line);
                result = {
                    id, status: notRegistered ? 'not_registered' : 'not_found',
                    elapsedMs: Date.now() - t0, rawLine: line, static: staticContext(id, s),
                };
            }
            break;
        }
        if (result) break;
    }
    if (!result) {
        result = { id, status: 'timeout', elapsedMs: Date.now() - t0, static: staticContext(id, s), note: 'per-timeout 内聊天未出现该结构的结果行（/locate 可能仍在服务器线程上跑）' };
    }
    record(result);
    const distTxt = result.distBlocks != null ? ` dist=${result.distBlocks}b(${result.distChunks}ch)` : '';
    log(`[${i + 1}/${ids.length}] ${id} -> ${result.status}${distTxt} (${Math.round(result.elapsedMs / 100) / 10}s)`);
}

function staticContext(id, s) {
    return {
        source: s.source || null,
        dimensionProfile: s.dimensionProfile || null,
        biomes: s.biomes ? { refs: s.biomes.refs, resolvedCount: s.biomes.resolved.length, unresolvedTags: s.biomes.unresolvedTags } : null,
        sets: (s.sets || []).map((sid) => {
            const sc = setCatalog[sid];
            return sc ? { id: sid, placement: sc.placementType, spacing: sc.spacing, separation: sc.separation, frequency: sc.frequency, salt: sc.salt } : { id: sid };
        }),
        jigsaw: s.jigsaw ? { startPool: s.jigsaw.startPool, size: s.jigsaw.size } : null,
        anomalies: (anomaliesBySubject.get(id) || []).map((a) => a.code + ':' + a.severity),
    };
}

// ---------- 交叉分析 ----------
const found = results.filter((r) => r.status === 'found');
const overlaps = [];
const byPos = new Map();
for (const r of found) {
    const k = `${r.pos.x},${r.pos.z}`;
    if (!byPos.has(k)) byPos.set(k, []);
    byPos.get(k).push(r.id);
}
for (const [k, list] of byPos) if (list.length > 1) overlaps.push({ pos: k, ids: list });
const far = found.filter((r) => r.distBlocks > 6000).map((r) => ({ id: r.id, distBlocks: r.distBlocks, sets: r.static?.sets }));
const timeouts = results.filter((r) => r.status === 'timeout').map((r) => r.id);
const notRegistered = results.filter((r) => r.status === 'not_registered').map((r) => r.id);
const notFound = results.filter((r) => r.status === 'not_found').map((r) => r.id);

// ---------- 客户端日志扫描（运行时异常的另一半证据） ----------
let logAnomalies = null;
if (!SKIP_LOG_SCAN) {
    const latestLog = path.join(GAME_DIR, 'logs', 'latest.log');
    if (fs.existsSync(latestLog)) {
        const text = fs.readFileSync(latestLog, 'utf8');
        const lines = text.split('\n');
        const patterns = [
            ['Unbound value', /Unbound value/i],
            ['Structure load error', /Couldn't load structure|Failed to load structure|structure.*failed to load/i],
            ['NBT UTF8 corruption', /UTFDataFormatException/i],
            ['Missing template/pool', /Empty or non-existent (pool|fallback|template)|Missing template/i],
            ['Biome tag missing', /(Missing|unknown).*biome tag|biome tag.*(missing|unknown)/i],
            ['Generic worldgen error', /\bERROR\b.*(worldgen|structure|biome|template|jigsaw|pool)/i],
        ];
        logAnomalies = { logFile: latestLog, totalLines: lines.length, matches: {} };
        for (const [name, re] of patterns) {
            const hits = [];
            for (let li = 0; li < lines.length; li++) {
                if (re.test(lines[li])) hits.push({ line: li + 1, text: lines[li].trim().slice(0, 300) });
                if (hits.length >= 60) break;
            }
            logAnomalies.matches[name] = { count: hits.length, sample: hits.slice(0, 12) };
        }
        fs.writeFileSync(path.join(OUT, 'runtime-log-anomalies.json'), JSON.stringify(logAnomalies, null, 1));
        log('运行时日志异常 ->', path.join(OUT, 'runtime-log-anomalies.json'));
    } else {
        log(`警告：找不到客户端日志 ${latestLog}`);
    }
}

// ---------- 汇总输出 ----------
const summary = {
    meta: {
        tool: 'tools/structure-audit/measure.mjs',
        time: new Date().toISOString(),
        probe: PROBE,
        world: NO_WORLD ? 'existing' : WORLD_NAME,
        seed: SEED,
        refPos,
        catalog: CATALOG,
        totalStructures: Object.keys(structures).length,
        measured: results.length,
        skippedDimGated: skippedDimGated.length,
        perTimeoutMs: PER_TIMEOUT,
    },
    counts: {
        found: found.length, notFound: notFound.length, notRegistered: notRegistered.length,
        timeout: timeouts.length, sendFailed: results.filter((r) => r.status === 'send_failed').length,
    },
    overlaps, far,
};
fs.writeFileSync(path.join(OUT, 'measure-summary.json'), JSON.stringify(summary, null, 1));

const L = [];
L.push('# 结构生成实测（/locate）结果');
L.push('');
L.push(`- 时间：${summary.meta.time} · 世界：${summary.meta.world}（seed ${summary.meta.seed}）· 参考点：${refPos.x}, ${refPos.z}`);
L.push(`- 测量 ${results.length} / ${Object.keys(structures).length}（维度门控跳过 ${skippedDimGated.length}）`);
L.push(`- found ${found.length} · not_found ${notFound.length} · not_registered ${notRegistered.length} · timeout ${timeouts.length}`);
L.push('');
L.push('## 找到的结构（按距离）');
L.push('');
L.push('| 结构 | 距离(方块) | 距离(区块) | 坐标 | 耗时 | 静态上下文 |');
L.push('|---|---|---|---|---|---|');
for (const r of found.sort((a, b) => a.distBlocks - b.distBlocks)) {
    const ctx = r.static ? `${r.static.dimensionProfile || '?'}${r.static.sets?.length ? ' set=' + r.static.sets[0].id + '(' + r.static.sets[0].spacing + '/' + r.static.sets[0].separation + '/' + r.static.sets[0].frequency + ')' : ''}` : '';
    L.push(`| ${r.id} | ${r.distBlocks} | ${r.distChunks} | ${r.pos.x}, ${r.pos.z} | ${Math.round(r.elapsedMs / 100) / 10}s | ${ctx} |`);
}
L.push('');
L.push('## 同坐标重叠（不同结构 locate 到同一点）');
L.push('');
if (overlaps.length === 0) L.push('（无）');
for (const o of overlaps) L.push(`- ${o.pos}: ${o.ids.join(' / ')}`);
L.push('');
L.push('## 超远（>6000 方块）');
L.push('');
if (far.length === 0) L.push('（无）');
for (const f of far) L.push(`- ${f.id}: ${f.distBlocks} 方块`);
L.push('');
L.push('## not_registered（注册表里没有 = 结构 JSON 加载失败，多半是静态异常里的群系 tag 悬空/JSON 坏）');
L.push('');
if (notRegistered.length === 0) L.push('（无）');
for (const id of notRegistered) L.push(`- ${id}`);
L.push('');
L.push('## not_found（注册了但世界里没有实例）');
L.push('');
if (notFound.length === 0) L.push('（无）');
for (const id of notFound) L.push(`- ${id}`);
L.push('');
L.push('## timeout（per-timeout 内没等到结果；/locate 可能仍在跑）');
L.push('');
if (timeouts.length === 0) L.push('（无）');
for (const id of timeouts) L.push(`- ${id}`);
L.push('');
if (skippedDimGated.length > 0) {
    L.push('## 维度门控跳过（下界/末地结构，主世界 locate 必然找不到）');
    L.push('');
    for (const id of skippedDimGated) L.push(`- ${id}`);
    L.push('');
}
fs.writeFileSync(path.join(OUT, 'measure-results.md'), L.join('\n'));
log('报告 ->', path.join(OUT, 'measure-results.md'));
log('完成。');
