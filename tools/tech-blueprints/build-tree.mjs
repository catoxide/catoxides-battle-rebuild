#!/usr/bin/env node
/**
 * 由 _schematic/gun-tree-source.xlsx 生成 tech-tree-pack 的 techs/tree.json 与部件物品。
 *
 * 工作簿是唯一源数据（说明 B2）：
 *   - 枪械主表：81 个枪节点（坐标 / 前置 / 枪机 / 枪管 / 枪身物品）
 *   - 节点物品表：137 个节点的 id / 显示名 / 物品 / 图标数据（节点清单来源，说明 B33）
 *   - 部件解锁规则：枪机图的跨族边（父枪机 → 子枪机，多个父级为「或」）
 *
 * 口径（说明 B34–B39）：节点 costs 留空（TBD）；枪节点奖励 = 枪身物品 ×1；
 * 枪机 / 枪管 / 弹药节点不设物品奖励；部件物品（枪身 65 / 枪管 10 / 枪机 33）在此注册。
 *
 * 节点可见性（2026-11-23）：除根节点外，每个节点的 visibleWhen 都写成「前置任一」
 * （多个前置为「或」），即任一前置被研发前整个节点在界面上隐藏；根节点 visibleWhen 为空。
 *
 * 节点 tier（TechTiers 0..5）：与源表「科技树tier」同号，不偏移；
 * 枪机按 id 后缀 _tN（T0–T5）同号；枪管 / 弹药取覆盖枪械的最低档。
 * researchCost 显式写出，公式与 TechTiers.defaultResearchCost 一致（8 << tier）。
 * 研究券按节点 tier 发放：tree.researchItems 写 0..5 → sagittarius:blueprint_coupon_0..5
 * （物品与 3:1 升 / 2:1 降配方也在本生成器产出；掉落只出 0–4，T5 券只能由低档合成）。
 *
 * 用法：node tools/tech-blueprints/build-tree.mjs
 */
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { readWorkbook } from "./xlsx.mjs";

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, "../..");
const PACK = path.join(ROOT, "contentpacks-source/sagittarius-pack");
const WORKBOOK = path.join(PACK, "_schematic/gun-tree-source.xlsx");
const NS = "sagittarius";

// 源表里的物品 id 可能带旧命名空间（tech_tree_pack:）；输出命名空间统一由 NS 决定。
const localOf = (id) => (id ?? "").replace(/^[a-z0-9_.\-]+:/, "");
const nsId = (id) => `${NS}:${localOf(id)}`;

const ID_PATTERN = /^[a-z0-9_.\-]+$/;
const TIER_RARITY = ["common", "uncommon", "rare", "epic", "epic"];
const KIND_LABEL = { pistol: "手枪", smg: "冲锋枪", rifle: "步枪", sniper: "狙击枪", mg: "机枪" };
const BOLT_FAMILY_EN = {
    手枪: "Pistol", "HK G3": "HK G3", 冲锋枪: "SMG", AK: "AK", AR: "AR",
    HK: "HK", 狙击枪: "Sniper", NR: "NR", 机枪: "MG",
};
const BOLT_FAMILY_ROW = { pistol: 0, hk_g3: 0, smg: 1, ak: 2, ar: 3, hk: 4, sniper: 5, nr: 6, mg: 7 };
const BOLT_FAMILY_COL = { pistol: 0, hk_g3: 1 };

const text = (value) => (value == null ? "" : String(value));
const trim = (value) => text(value).trim();
const splitIds = (value) => {
    const raw = trim(value);
    return raw === "" ? [] : raw.split("|").map((part) => part.trim()).filter(Boolean);
};
const clampTier = (tier) => Math.min(5, Math.max(1, tier));

/** 源表 T0–T5 直接作为节点 tier（与 TechTiers.MIN_TIER / MAX_TIER 对齐）。 */
const nodeTier = (sourceTier) => Math.min(5, Math.max(0, sourceTier));
/** 与 TechTiers.defaultResearchCost 一致：8 / 16 / 32 / 64 / 128 / 256。 */
const researchCostFor = (tier) => 8 << tier;
/** 节点 tier → 可提交的研究券；T0–T5 各一种，物品由本包（items/）注册。 */
const researchItemFor = (tier) => `${NS}:blueprint_coupon_${tier}`;
/** 研究券贴图沿用旧蓝图券 blueprint_t1..t5；只有 5 张，tier 4/5 暂共用 t5。 */
const couponTexture = (tier) => `blueprint_t${Math.min(5, tier + 1)}`;
const couponLocal = (tier) => `blueprint_coupon_${tier}`;

const sheets = readWorkbook(WORKBOOK);
const sheet = (name) => {
    const found = sheets.find((entry) => entry.name === name);
    if (!found) {
        throw new Error(`工作簿缺少工作表「${name}」`);
    }
    return found;
};
const columns = (headerRow, required) => {
    const header = headerRow.map(trim);
    const out = {};
    for (const name of required) {
        const index = header.indexOf(name);
        if (index < 0) {
            throw new Error(`表头缺少列「${name}」（现有：${header.join(" / ")}）`);
        }
        out[name] = index;
    }
    return out;
};

// ==================== 枪械主表 ====================

const mainSheet = sheet("枪械主表");
const mainCol = columns(mainSheet.rows[0], [
    "id", "中文名", "口径", "枪种", "科技树tier", "示意图坐标", "前置",
    "新枪机", "枪管口径", "新枪身", "覆写枪名", "节点id", "枪身物品id", "枪管物品id",
]);
const guns = [];
for (const row of mainSheet.rows.slice(1)) {
    const id = trim(row[mainCol.id]);
    if (!id) {
        continue;
    }
    const tier = Number(row[mainCol["科技树tier"]]);
    if (!Number.isInteger(tier) || tier < 0 || tier > 5) {
        throw new Error(`枪 ${id} 的 tier 非法: ${row[mainCol["科技树tier"]]}`);
    }
    const pos = trim(row[mainCol["示意图坐标"]]);
    const [x, z] = pos.split(",").map((part) => Number(part.trim()));
    if (!Number.isInteger(x) || !Number.isInteger(z)) {
        throw new Error(`枪 ${id} 的示意图坐标非法: "${pos}"`);
    }
    const nodeId = trim(row[mainCol["节点id"]]);
    const derived = `gun_${id.replace(":", "_")}`;
    if (nodeId !== derived) {
        throw new Error(`枪 ${id} 的节点 id 应为 ${derived}，表里是 ${nodeId}`);
    }
    guns.push({
        id,
        name: trim(row[mainCol["中文名"]]),
        display: trim(row[mainCol["覆写枪名"]]) || trim(row[mainCol["中文名"]]),
        ammo: trim(row[mainCol["口径"]]),
        kind: trim(row[mainCol["枪种"]]),
        tier,
        x,
        z,
        parents: splitIds(row[mainCol["前置"]]),
        nodeId,
        boltName: trim(row[mainCol["新枪机"]]),
        barrelMm: trim(row[mainCol["枪管口径"]]),
        frameName: trim(row[mainCol["新枪身"]]),
        frameItem: trim(row[mainCol["枪身物品id"]]),
        barrelItem: trim(row[mainCol["枪管物品id"]]),
    });
}
const gunById = new Map(guns.map((gun) => [gun.id, gun]));
const gunByNode = new Map(guns.map((gun) => [gun.nodeId, gun]));
if (gunById.size !== guns.length) {
    throw new Error("枪械主表 id 重复");
}

// ==================== 节点物品表 ====================

const nodeSheet = sheet("节点物品表");
const nodeCol = columns(nodeSheet.rows[0], [
    "节点id", "类型", "显示名", "物品id", "iconCustomData", "奖励物品", "成本",
]);
const declarations = new Map();
for (const row of nodeSheet.rows.slice(1)) {
    const id = trim(row[nodeCol["节点id"]]);
    if (!id) {
        continue;
    }
    const iconDataRaw = trim(row[nodeCol.iconCustomData]);
    declarations.set(id, {
        id,
        type: trim(row[nodeCol["类型"]]),
        title: trim(row[nodeCol["显示名"]]),
        item: trim(row[nodeCol["物品id"]]),
        iconCustomData: iconDataRaw === "" ? null : JSON.parse(iconDataRaw),
        reward: trim(row[nodeCol["奖励物品"]]),
        costs: trim(row[nodeCol["成本"]]),
    });
}
const declaredByType = (type) => [...declarations.values()].filter((node) => node.type === type);
const boltNodes = declaredByType("bolt");
const barrelNodes = declaredByType("barrel");
const ammoNodes = declaredByType("ammo");
const gunDeclarations = declaredByType("gun");
if (gunDeclarations.length !== guns.length) {
    throw new Error(`节点物品表 gun 行 ${gunDeclarations.length} ≠ 主表 ${guns.length}`);
}
for (const gun of guns) {
    if (!declarations.has(gun.nodeId)) {
        throw new Error(`节点物品表缺少枪节点 ${gun.nodeId}`);
    }
}

// ==================== 部件解锁规则（枪机图） ====================

const ruleSheet = sheet("部件解锁规则");
const boltTitleToId = new Map(boltNodes.map((node) => [node.title, node.id]));
const headerIndex = ruleSheet.rows.findIndex((row) => trim(row[0]) === "父枪机" && trim(row[1]) === "子枪机");
if (headerIndex < 0) {
    throw new Error("部件解锁规则找不到「父枪机 / 子枪机」表头");
}
const boltExtraParents = new Map(boltNodes.map((node) => [node.id, []]));
let crossEdges = 0;
for (const row of ruleSheet.rows.slice(headerIndex + 1)) {
    const parentName = trim(row[0]);
    if (!parentName) {
        break;
    }
    const childName = trim(row[1]);
    const relation = trim(row[3]);
    // 档位列属于这条边（同档连接），无后缀枪机（手枪 / HK G3）回落无档位名
    const tierCell = trim(row[2]);
    const tierSuffix = /^T\d$/.test(tierCell) ? tierCell : "";
    const resolveBolt = (name) => boltTitleToId.get(name + tierSuffix) ?? boltTitleToId.get(name);
    const parentId = resolveBolt(parentName);
    const childId = resolveBolt(childName);
    if (!parentId) {
        throw new Error(`枪机规则引用未知父枪机「${parentName}」`);
    }
    if (!childId) {
        throw new Error(`枪机规则引用未知子枪机「${childName}」`);
    }
    if (relation !== "或") {
        throw new Error(`枪机规则 ${parentName} → ${childName} 的关系应为「或」，表里是「${relation}」`);
    }
    boltExtraParents.get(childId).push(parentId);
    crossEdges++;
}

// ==================== 节点 ====================

const nodes = [];
const nodeById = new Map();
function addNode(node) {
    if (nodeById.has(node.id)) {
        throw new Error(`节点 id 重复: ${node.id}`);
    }
    nodeById.set(node.id, node);
    nodes.push(node);
}
const techRequirement = (ids) => ({ type: "tech", nodes: ids });
const anyRequirement = (ids) => ({
    type: "any",
    requirements: ids.map((id) => techRequirement([id])),
});
/** 节点可见性：任一前置被研发前整节点隐藏；无前置（根节点）恒可见。 */
const visibleWhenFor = (ids) => (ids.length > 0 ? [anyRequirement(ids)] : []);

// 1) 枪节点：示意图 x/z 定位，前置 = 主表 H 列（默认「和」）
const gunPositions = new Set();
for (const gun of guns) {
    const key = `${gun.x},${gun.z}`;
    if (gunPositions.has(key)) {
        throw new Error(`示意图坐标重复: ${gun.id} @ ${key}`);
    }
    gunPositions.add(key);
    const parents = gun.parents.map((parent) => {
        if (!gunById.has(parent)) {
            throw new Error(`枪 ${gun.id} 的前置 ${parent} 不在已入树的 81 把枪内`);
        }
        return gunById.get(parent).nodeId;
    });
    const declaration = declarations.get(gun.nodeId);
    const tier = nodeTier(gun.tier);
    addNode({
        id: gun.nodeId,
        title: gun.display,
        desc: `T${tier} · ${KIND_LABEL[gun.kind] ?? gun.kind} · ${gun.ammo.replace(/^tacz:/, "")}\n${gun.id}`,
        page: "guns",
        col: gun.x,
        row: gun.z,
        x: gun.x,
        z: gun.z,
        icon: declaration.item,
        iconCustomData: declaration.iconCustomData,
        tier,
        researchCost: researchCostFor(tier),
        requirements: parents.length > 0 ? [techRequirement(parents)] : [],
        visibleWhen: visibleWhenFor(parents),
        costs: [],
        rewards: [{ item: nsId(gun.frameItem), count: 1 }],
        quest: true,
    });
}

// 2) 枪机节点：同族逐级 + 跨族「或」边
for (const declaration of boltNodes) {
    const match = /^bolt_(.+?)(?:_t(\d))?$/.exec(declaration.id);
    if (!match) {
        throw new Error(`枪机节点 id 不合命名规则: ${declaration.id}`);
    }
    const family = match[1];
    const tier = match[2] == null ? null : Number(match[2]);
    const parents = [];
    if (tier != null) {
        const previousId = `bolt_${family}_t${tier - 1}`;
        if (boltNodes.some((node) => node.id === previousId)) {
            parents.push(previousId);
        }
    }
    parents.push(...boltExtraParents.get(declaration.id));
    if (boltExtraParents.get(declaration.id).length === 0 && parents.length === 0
            && declaration.id !== "bolt_pistol") {
        throw new Error(`枪机节点 ${declaration.id} 没有任何父级（手枪枪机之外都应有前驱）`);
    }
    const row = BOLT_FAMILY_ROW[family];
    if (row == null) {
        throw new Error(`枪机节点 ${declaration.id} 的族 ${family} 没有布局行`);
    }
    const col = tier == null ? BOLT_FAMILY_COL[family] : tier;
    // 无后缀（手枪 / HK G3）按 T0 处理
    const tierValue = nodeTier(tier == null ? 0 : tier);
    addNode({
        id: declaration.id,
        title: declaration.title,
        desc: `枪机研发节点：${declaration.title}`,
        page: "bolts",
        col: col ?? 0,
        row,
        icon: nsId(declaration.item),
        tier: tierValue,
        researchCost: researchCostFor(tierValue),
        requirements: parents.length > 1 ? [anyRequirement(parents)]
                : parents.length === 1 ? [techRequirement(parents)] : [],
        visibleWhen: visibleWhenFor(parents),
        costs: [],
        rewards: [],
        quest: true,
    });
}

// 3) 枪管节点：前置 = 该口径任一把枪（「或」）
const gunsByMm = new Map();
const gunsByAmmo = new Map();
for (const gun of guns) {
    if (!gunsByMm.has(gun.barrelMm)) {
        gunsByMm.set(gun.barrelMm, []);
    }
    gunsByMm.get(gun.barrelMm).push(gun.nodeId);
    if (!gunsByAmmo.has(gun.ammo)) {
        gunsByAmmo.set(gun.ammo, []);
    }
    gunsByAmmo.get(gun.ammo).push(gun.nodeId);
}
barrelNodes.forEach((declaration, index) => {
    const label = declaration.title.replace(/枪管$/, "");
    const covered = gunsByMm.get(label);
    if (!covered || covered.length === 0) {
        throw new Error(`枪管节点 ${declaration.id} 的口径 ${label} 没有对应枪械`);
    }
    const tierValue = nodeTier(Math.min(...covered.map((id) => gunByNode.get(id).tier)));
    addNode({
        id: declaration.id,
        title: declaration.title,
        desc: `${label} 口径 · 覆盖 ${covered.length} 把枪`,
        page: "barrels",
        col: index % 5,
        row: Math.floor(index / 5),
        icon: nsId(declaration.item),
        tier: tierValue,
        researchCost: researchCostFor(tierValue),
        requirements: [anyRequirement(covered)],
        visibleWhen: visibleWhenFor(covered),
        costs: [],
        rewards: [],
        quest: true,
    });
});

// 4) 弹药节点：前置 = 使用该弹药的任一把枪（「或」）
ammoNodes.forEach((declaration, index) => {
    const ammoId = declaration.id.replace(/^ammo_/, "");
    const covered = gunsByAmmo.get(`tacz:${ammoId}`);
    if (!covered || covered.length === 0) {
        throw new Error(`弹药节点 ${declaration.id} 没有对应枪械`);
    }
    const tierValue = nodeTier(Math.min(...covered.map((id) => gunByNode.get(id).tier)));
    addNode({
        id: declaration.id,
        title: declaration.title,
        desc: `${declaration.title} · 覆盖 ${covered.length} 把枪`,
        page: "ammo",
        col: index % 7,
        row: Math.floor(index / 7),
        // TaCZ 只注册了通用物品 tacz:ammo，具体弹种由 AmmoId 数据决定
        icon: "tacz:ammo",
        iconCustomData: { AmmoId: declaration.item },
        tier: tierValue,
        researchCost: researchCostFor(tierValue),
        requirements: [anyRequirement(covered)],
        visibleWhen: visibleWhenFor(covered),
        costs: [],
        rewards: [],
        quest: true,
    });
});

// 5) 页签 / 研究项 / 研究台
// TaCZ 的枪/弹图标是 BEWLR：栈上缺 GunId/AmmoId 时渲染为空，页签必须带图标数据。
const pages = [
    { id: "guns", title: "枪械", icon: "tacz:modern_kinetic_gun", iconCustomData: { GunId: "tacz:glock_17" } },
    { id: "bolts", title: "枪机", icon: `${NS}:bolt_pistol` },
    { id: "barrels", title: "枪管", icon: `${NS}:barrel_762mm` },
    { id: "ammo", title: "弹药", icon: "tacz:ammo", iconCustomData: { AmmoId: "tacz:9mm" } },
];
// 2026-11-22 临时测试开关：研究项免物品、每次固定 +10 科技点。
// 原始 costs/points 仍留在条目里，改回 false 重新生成即可恢复。
const FREE_RESEARCH = true;
// 2026-11-23 研究点任务整条关闭：交付槽铁锭兑点是当前唯一测试口径，
// 研究项（枪械测绘等四张卡）不再出现在研究台。改回 true 重新生成即恢复。
const RESEARCH_TASKS = false;

const researchCatalog = [
    {
        id: "study_guns", title: "枪械测绘", desc: "整理已开发枪械的装配数据。",
        page: "guns", icon: "minecraft:paper",
        requirements: [techRequirement(["gun_tacz_glock_17"])],
        visibleWhen: [techRequirement(["gun_tacz_glock_17"])],
        costs: [{ type: "item", item: "minecraft:paper", amount: 8 }],
        points: 4, cooldownTicks: 600,
    },
    {
        id: "study_bolts", title: "枪机复检", desc: "拆解并记录闭锁与击发结构。",
        page: "bolts", icon: "minecraft:iron_ingot",
        requirements: [techRequirement(["bolt_pistol"])],
        visibleWhen: [techRequirement(["bolt_pistol"])],
        costs: [{ type: "item", item: "create:copper_sheet", amount: 8 }],
        points: 6, cooldownTicks: 1200,
    },
    {
        id: "study_barrels", title: "膛线测量", desc: "测量膛线与壁厚，积累枪管设计余量。",
        page: "barrels", icon: "create:copper_sheet",
        requirements: [techRequirement(["barrel_9mm"])],
        visibleWhen: [techRequirement(["barrel_9mm"])],
        costs: [{ type: "item", item: "create:copper_sheet", amount: 8 }],
        points: 6, cooldownTicks: 1200,
    },
    {
        id: "study_ammo", title: "弹道记录", desc: "记录各弹种的初速与膛压。",
        page: "ammo", icon: "minecraft:paper",
        requirements: [techRequirement(["ammo_9mm"])],
        visibleWhen: [techRequirement(["ammo_9mm"])],
        costs: [{ type: "item", item: "minecraft:paper", amount: 8 }],
        points: 4, cooldownTicks: 600,
    },
].map((entry) => (FREE_RESEARCH ? { ...entry, costs: [], points: 10 } : entry));
const research = RESEARCH_TASKS ? researchCatalog : [];
// 2026-11-23 起研究台升级整条关闭（对应 TechTreeScreen 不再画升级按钮）；
// 改回 true 重新生成即恢复原 maxTier=3 的两级升级。
const TABLE_UPGRADES = false;
const TABLE_UPGRADE_SPEC = {
    maxTier: 3,
    upgrades: [
        {
            to: 2,
            costs: [
                { type: "tech_point", amount: 2 },
                { type: "item", item: "create:andesite_alloy", amount: 16 },
            ],
        },
        {
            to: 3,
            costs: [
                { type: "tech_point", amount: 4 },
                { type: "item", item: "create:precision_mechanism", amount: 2 },
            ],
        },
    ],
};
const table = TABLE_UPGRADES ? TABLE_UPGRADE_SPEC : { maxTier: 1, upgrades: [] };
const researchItems = Object.fromEntries(
    Array.from({ length: 6 }, (_, tier) => [String(tier), researchItemFor(tier)]));
const tree = {
    title: "枪械工程 · 蓝图研发",
    // 研究点任务线已在 TechTreePack.QUEST_RESEARCH_LINE 关闭，配置也归零。
    points: { questReward: 0 },
    researchItems,
    pages,
    table,
    research,
    nodes,
};

// ==================== 自检（镜像 TechTreeLoader 的校验项） ====================

function collectTechIds(requirement, out) {
    if (requirement.type === "tech") {
        out.push(...(requirement.nodes ?? []));
    } else if (requirement.type === "all" || requirement.type === "any") {
        for (const child of requirement.requirements ?? []) {
            collectTechIds(child, out);
        }
    }
}
function validate() {
    const problems = [];
    const pageIds = new Set(pages.map((page) => page.id));
    if (pageIds.size !== pages.length) {
        problems.push("重复页签 id");
    }
    for (const node of nodes) {
        if (!ID_PATTERN.test(node.id)) {
            problems.push(`节点 id 非法: ${node.id}`);
        }
        if (!pageIds.has(node.page)) {
            problems.push(`节点 ${node.id} 的页签不存在: ${node.page}`);
        }
        if (!Number.isInteger(node.tier) || node.tier < 0 || node.tier > 5) {
            problems.push(`节点 ${node.id} 的 tier 越界（应为 0..5）: ${node.tier}`);
        } else if (researchItems[node.tier] !== researchItemFor(node.tier)) {
            problems.push(`节点 ${node.id} 的 tier ${node.tier} 没有对应的研究券`);
        }
        if (!Number.isInteger(node.researchCost) || node.researchCost < 0) {
            problems.push(`节点 ${node.id} 的 researchCost 非法: ${node.researchCost}`);
        }
        for (const reward of node.rewards) {
            if (!(reward.count > 0)) {
                problems.push(`节点 ${node.id} 的奖励数量必须 > 0`);
            }
        }
        const refs = [];
        for (const requirement of [...node.requirements, ...node.visibleWhen]) {
            collectTechIds(requirement, refs);
        }
        for (const ref of refs) {
            if (!nodeById.has(ref)) {
                problems.push(`节点 ${node.id} 引用了不存在的节点 ${ref}`);
            }
        }
    }
    const researchIds = new Set();
    for (const entry of research) {
        if (!ID_PATTERN.test(entry.id)) {
            problems.push(`研究项 id 非法: ${entry.id}`);
        }
        if (!researchIds.add(entry.id)) {
            problems.push(`重复研究项 id: ${entry.id}`);
        }
        if (!pageIds.has(entry.page)) {
            problems.push(`研究项 ${entry.id} 的页签不存在: ${entry.page}`);
        }
        // FREE_RESEARCH 是临时测试口径，允许空 costs；恢复正式成本时这条校验重新生效。
        if (entry.costs.length === 0 && !FREE_RESEARCH) {
            problems.push(`研究项 ${entry.id} 缺少 costs`);
        }
        const refs = [];
        for (const requirement of [...entry.requirements, ...entry.visibleWhen]) {
            collectTechIds(requirement, refs);
        }
        for (const ref of refs) {
            if (!nodeById.has(ref)) {
                problems.push(`研究项 ${entry.id} 引用了不存在的节点 ${ref}`);
            }
        }
    }
    for (const upgrade of table.upgrades) {
        if (upgrade.to < 2 || upgrade.to > table.maxTier) {
            problems.push(`研究台升级目标层级越界: ${upgrade.to}`);
        }
        if (upgrade.costs.length === 0) {
            problems.push(`研究台升级到 ${upgrade.to} 缺少成本`);
        }
    }
    for (let tier = 1; tier < table.maxTier; tier++) {
        if (!table.upgrades.some((upgrade) => upgrade.to === tier + 1)) {
            problems.push(`研究台缺少 ${tier} → ${tier + 1} 的升级项`);
        }
    }
    const visiting = new Set();
    const done = new Set();
    const visit = (id, stack) => {
        if (done.has(id)) {
            return false;
        }
        if (visiting.has(id)) {
            problems.push(`条件依赖存在环: ${[...stack, id].join(" → ")}`);
            return true;
        }
        visiting.add(id);
        const node = nodeById.get(id);
        const refs = [];
        if (node) {
            for (const requirement of node.requirements) {
                collectTechIds(requirement, refs);
            }
        }
        for (const ref of refs) {
            if (nodeById.has(ref) && visit(ref, [...stack, id])) {
                visiting.delete(id);
                return true;
            }
        }
        visiting.delete(id);
        done.add(id);
        return false;
    };
    for (const node of nodes) {
        visit(node.id, []);
    }
    return problems;
}
const problems = validate();
if (problems.length > 0) {
    for (const problem of problems) {
        console.error(`ERROR ${problem}`);
    }
    process.exitCode = 1;
    throw new Error(`自检失败 ${problems.length} 项`);
}

// ==================== 部件物品（枪身 / 枪管 / 枪机） ====================

const frames = new Map();
for (const gun of guns) {
    const local = localOf(gun.frameItem);
    if (local === "") {
        throw new Error(`枪 ${gun.id} 缺少枪身物品: ${gun.frameItem}`);
    }
    const entry = frames.get(local) ?? { local, name: gun.frameName, tier: 0 };
    entry.tier = Math.max(entry.tier, gun.tier);
    frames.set(local, entry);
}
const barrelItems = new Map();
for (const declaration of barrelNodes) {
    const local = localOf(declaration.item);
    const label = declaration.title.replace(/枪管$/, "");
    const tiers = guns.filter((gun) => gun.barrelMm === label).map((gun) => gun.tier);
    if (tiers.length === 0) {
        throw new Error(`枪管 ${local} 没有覆盖枪械`);
    }
    barrelItems.set(local, { local, name: declaration.title, tier: clampTier(Math.min(...tiers)) });
}
const boltItems = new Map();
for (const declaration of boltNodes) {
    const local = localOf(declaration.item);
    const match = /_t(\d)$/.exec(local);
    boltItems.set(local, { local, name: declaration.title, tier: clampTier(match ? Number(match[1]) : 1) });
}

function titleCaseToken(token) {
    return token === "" ? token : token[0].toUpperCase() + token.slice(1);
}
function toEnglish(item, kind) {
    if (kind === "coupon") {
        return item.en;
    }
    if (kind === "barrel") {
        return `${item.name.replace(/枪管$/, "")} Barrel`;
    }
    if (kind === "bolt") {
        const base = item.name.replace("枪机", "");
        const familyMatch = /^(.*?)(T\d)?$/.exec(base);
        const family = BOLT_FAMILY_EN[familyMatch[1]] ?? familyMatch[1];
        return familyMatch[2] ? `${family} Bolt ${familyMatch[2]}` : `${family} Bolt`;
    }
    const base = item.name.replace(/枪身$/, "");
    if (/[A-Za-z]/.test(base)) {
        return `${base} Frame`;
    }
    return `${item.local.replace(/^frame_/, "").split("_").map(titleCaseToken).join(" ")} Frame`;
}

const itemsDir = path.join(PACK, "items");
const modelsDir = path.join(PACK, "assets", NS, "models/item");
const langFiles = {
    zh_cn: path.join(PACK, "assets", NS, "lang/zh_cn.json"),
    en_us: path.join(PACK, "assets", NS, "lang/en_us.json"),
};
const managed = new Map();
for (const [local, item] of frames) {
    managed.set(local, { ...item, kind: "frame", texture: `frame_t${clampTier(item.tier)}` });
}
for (const [local, item] of barrelItems) {
    managed.set(local, { ...item, kind: "barrel", texture: `barrel_t${clampTier(item.tier)}` });
}
for (const [local, item] of boltItems) {
    managed.set(local, { ...item, kind: "bolt", texture: `bolt_t${clampTier(item.tier)}` });
}
// 研究券：可堆叠，交付槽按 tier 收；掉落只出 0–4，T5 由三张 T4 合成。
for (let tier = 0; tier <= 5; tier++) {
    const local = couponLocal(tier);
    managed.set(local, {
        local,
        kind: "coupon",
        tier,
        texture: couponTexture(tier),
        name: `科技点兑换券 T${tier}`,
        en: `Tech Voucher T${tier}`,
        stackSize: 64,
    });
}

const isManagedLocal = (local) =>
    /^blueprint_coupon_\d$/.test(local)
    || (/^(frame|barrel|bolt)_/.test(local) && !/_(blueprint|drill)$/.test(local));

for (const dir of [itemsDir, modelsDir]) {
    if (!fs.existsSync(dir)) {
        continue;
    }
    for (const entry of fs.readdirSync(dir)) {
        const match = /^(.*)\.json$/.exec(entry);
        if (match && isManagedLocal(match[1]) && !managed.has(match[1])) {
            fs.unlinkSync(path.join(dir, entry));
        }
    }
}

const writeJson = (file, value) => {
    fs.mkdirSync(path.dirname(file), { recursive: true });
    fs.writeFileSync(file, JSON.stringify(value, null, 2) + "\n", "utf8");
};

for (const item of managed.values()) {
    const local = item.local;
    const tier = clampTier(item.tier);
    writeJson(path.join(itemsDir, `${local}.json`), {
        id: local,
        namespace: NS,
        lang: { en_us: toEnglish(item, item.kind), zh_cn: item.name },
        stackSize: item.stackSize ?? 1,
        rarity: TIER_RARITY[tier - 1],
        creative: true,
        fireResistant: false,
    });
    writeJson(path.join(modelsDir, `${local}.json`), {
        parent: "minecraft:item/generated",
        textures: { layer0: `${NS}:item/${item.texture}` },
    });
}

// 研究券兑换：3 张同级 → 1 张上一级；1 张高级 → 2 张下一级（3:1 换上来、2:1 换下去）。
const recipeDir = path.join(PACK, "data", NS, "recipe");
if (fs.existsSync(recipeDir)) {
    for (const entry of fs.readdirSync(recipeDir)) {
        if (/^coupon_(up|down)_\d+\.json$/.test(entry)) {
            fs.unlinkSync(path.join(recipeDir, entry));
        }
    }
}
for (let tier = 0; tier < 5; tier++) {
    writeJson(path.join(recipeDir, `coupon_up_${tier}.json`), {
        type: "minecraft:crafting_shapeless",
        category: "misc",
        ingredients: [0, 1, 2].map(() => ({ item: researchItemFor(tier) })),
        result: { count: 1, id: researchItemFor(tier + 1) },
    });
    writeJson(path.join(recipeDir, `coupon_down_${tier}.json`), {
        type: "minecraft:crafting_shapeless",
        category: "misc",
        ingredients: [{ item: researchItemFor(tier + 1) }],
        result: { count: 2, id: researchItemFor(tier) },
    });
}

for (const [locale, file] of Object.entries(langFiles)) {
    const existing = fs.existsSync(file) ? JSON.parse(fs.readFileSync(file, "utf8")) : {};
    const prefix = `item.${NS}.`;
    for (const key of Object.keys(existing)) {
        if (!key.startsWith(prefix)) {
            continue;
        }
        const local = key.slice(prefix.length);
        if (isManagedLocal(local) && !managed.has(local)) {
            delete existing[key];
        }
    }
    for (const item of managed.values()) {
        existing[`${prefix}${item.local}`] = locale === "zh_cn"
                ? item.name : toEnglish(item, item.kind);
    }
    // 创造栏标题（core 按包 id 生成：sagittarius:pack_sagittarius），缺键会直接显示原始键
    existing[`itemGroup.${NS}:pack_${NS}`] = locale === "zh_cn" ? "枪械部件" : "Gun Parts";
    writeJson(file, existing);
}

// 迁移守卫（2026-11-27）：物品与树已迁到 Sagittarius，基础包不再保留 item.* 语言键。
const LEGACY_PACK = path.join(ROOT, "contentpacks-source/tech-tree-pack");
for (const locale of ["zh_cn", "en_us"]) {
    const legacyFile = path.join(LEGACY_PACK, "assets/tech_tree_pack/lang", `${locale}.json`);
    if (!fs.existsSync(legacyFile)) {
        continue;
    }
    const lang = JSON.parse(fs.readFileSync(legacyFile, "utf8"));
    let removed = 0;
    for (const key of Object.keys(lang)) {
        if (key.startsWith("item.tech_tree_pack.")) {
            delete lang[key];
            removed++;
        }
    }
    if (removed > 0) {
        writeJson(legacyFile, lang);
        console.log(`legacy lang ${locale}: removed ${removed} item key(s) from tech-tree-pack`);
    }
}

// 永久检查：基础包不得再持有物品/树数据（迁到 Sagittarius 后只剩机制与界面资源）。
for (const stale of ["items", "techs/tree.json"]) {
    if (fs.existsSync(path.join(LEGACY_PACK, stale))) {
        console.warn(`[warn] tech-tree-pack 仍持有数据: ${stale}（应在 sagittarius-pack）`);
    }
}

// ==================== 输出 ====================

writeJson(path.join(PACK, "techs/tree.json"), tree);

const countByPage = (page) => nodes.filter((node) => node.page === page).length;
const gunEdgeCount = guns.reduce((sum, gun) => sum + gun.parents.length, 0);
console.log(`nodes=${nodes.length} guns=${countByPage("guns")} bolts=${countByPage("bolts")} `
        + `barrels=${countByPage("barrels")} ammo=${countByPage("ammo")}`);
console.log(`gun edges=${gunEdgeCount} (说明 B28: 92)  bolt cross edges=${crossEdges}`);
const tierCounts = nodes.reduce((acc, node) => {
    acc[node.tier] = (acc[node.tier] ?? 0) + 1;
    return acc;
}, {});
console.log(`node tiers=${Object.entries(tierCounts).map(([tier, count]) => `T${tier}:${count}`).join(" ")}`);
console.log(`part items: frames=${frames.size} barrels=${barrelItems.size} bolts=${boltItems.size} `
        + `total=${managed.size}`);
console.log(`research=${research.length} pages=${pages.length} tree=${path.relative(ROOT, path.join(PACK, "techs/tree.json"))}`);
