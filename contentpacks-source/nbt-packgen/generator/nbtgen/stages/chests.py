# -*- coding: utf-8 -*-
"""阶段 3b：箱子 LootTable 引用改写（多进程）。

边界：只改 NBT 里的引用；`lootcombo:chests/*` 内容由另一条线提供。
映射后补：没有映射文件时只产出清单 `_reports/chest_manifest.json`，不动 NBT。
原始表始终从 mod jar 读取，因此可重复运行；映射改了重跑即可。

类名归一：barrel→basic、precious→loot，treasure 保持。
"""
import json
import zipfile
from collections import Counter, defaultdict
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

from .. import jsonlen, nbtio
from ..report import Report
from ..tiers import TierTable, tier_num
from .containers import original_index

CLASS_ALIASES = {"barrel": "basic", "basic": "basic", "precious": "loot", "loot": "loot",
                 "treasure": "treasure"}

_G = {}


def load_mapping(path):
    data = jsonlen.loads(Path(path).read_text(encoding="utf-8"))
    table_class = {}
    for k, v in (data.get("table_class") or {}).items():
        cls = v if isinstance(v, str) else (v or {}).get("class")
        cls = CLASS_ALIASES.get(str(cls).lower())
        if cls:
            table_class[k] = cls
    return {
        "table_class": table_class,
        "namespace_theme": {k: str(v).lower() for k, v in (data.get("namespace_theme") or {}).items()},
        "default_theme": str(data.get("default_theme", "normal")).lower(),
        "target_pattern": data.get("target_pattern", "lootcombo:chests/{theme}_x_t{tier}_{class}"),
    }


def _container_compounds(nf):
    for comp in nbtio.walk_compounds(nf):
        if nbtio.sval(comp, "LootTable") is None:
            continue
        eid = nbtio.sval(comp, "id") or ""
        if any(k in eid for k in ("chest", "barrel", "shulker_box")):
            yield comp


def _original_tables(index, ns, path, cache):
    key = (ns, "structure/" + path + ".nbt")
    if key not in index:
        return None
    if key in cache:
        return cache[key]
    jar, entry = index[key]
    try:
        with zipfile.ZipFile(jar) as z:
            nf = nbtio.load_bytes(z.read(entry))
        cache[key] = [nbtio.sval(c, "LootTable") for c in _container_compounds(nf)]
    except Exception:
        cache[key] = None
    return cache[key]


def _split_rel(rel):
    parts = rel.split("/")
    if parts and parts[0] == "data":
        parts = parts[1:]
    if len(parts) < 3 or parts[1] != "structure":
        return None, None
    return parts[0], "/".join(parts[2:])[:-4]


def _init(data_dir, tier_entries, mapping, index, worth_map=None):
    _G["data_dir"] = Path(data_dir)
    _G["tiers"] = TierTable(tier_entries)
    _G["mapping"] = mapping
    _G["index"] = index
    _G["cache"] = {}
    _G["worth_map"] = worth_map or {}


def _work(rel):
    data_dir = _G["data_dir"]
    fp = data_dir / rel
    ns, path = _split_rel(rel)
    if ns is None:
        return None
    raw = fp.read_bytes()
    try:
        dec, _ = nbtio.decode(raw)
    except Exception:
        return {"read_error": rel}
    if b"LootTable" not in dec:
        return None

    mapping = _G["mapping"]
    tier, matched_key, _ = _G["tiers"].match(ns, path)
    unrated = tier is None
    t = tier_num(tier)
    nf = nbtio.load_bytes(raw)
    orig = _original_tables(_G["index"], ns, path, _G["cache"])
    entries = []
    details = []
    dirty = 0
    rewritten = 0
    unmapped = 0
    skipped = 0
    unrated_containers = 0
    for idx, comp in enumerate(_container_compounds(nf)):
        table = orig[idx] if orig and idx < len(orig) else nbtio.sval(comp, "LootTable")
        if not table:
            continue
        entries.append((table, ns))
        item = {"original": table, "target": table, "status": "unchanged"}
        if table.startswith("lootcombo:"):
            skipped += 1
            item["status"] = "skipped"
            details.append(item)
            continue
        if mapping is None:
            details.append(item)
            continue
        cls = _G["worth_map"].get("%s|%s" % (matched_key, table))
        if cls is None:
            cls = mapping["table_class"].get(table)
        if cls is None:
            unmapped += 1
            item["status"] = "unmapped"
            details.append(item)
            continue
        if unrated:
            # 未标定：不替换、保留原表；不按 T0 兜底
            unrated_containers += 1
            item["status"] = "unrated"
            details.append(item)
            continue
        theme = mapping["namespace_theme"].get(ns, mapping["default_theme"])
        target = mapping["target_pattern"].format(theme=theme, tier=t, **{"class": cls})
        if target != table:
            comp["LootTable"] = nbtio.nbt.TAG_String(target)
            dirty += 1
            rewritten += 1
            item["target"] = target
            item["status"] = "rewritten"
        details.append(item)
    if dirty:
        nbtio.save(fp, nf)
    return {"rel": rel, "tier": tier, "unrated": unrated, "entries": entries,
            "rewritten": rewritten, "unmapped": unmapped, "skipped": skipped,
            "unrated_containers": unrated_containers, "dirty": dirty, "details": details}


def run(cfg):
    out = Path(cfg["output"])
    data_dir = out / "data"
    cc = cfg.get("chests") or {}
    if not cc.get("enabled", True):
        return None
    report = Report("chests", out)
    tiers = TierTable.from_csv(cfg["tier_csv"])

    mapping = None
    if cc.get("mapping_file"):
        mapping = load_mapping(cc["mapping_file"])
        report.log("箱子映射: %d 个原表 → 档位" % len(mapping["table_class"]))
    else:
        report.log("未提供 chests.mapping_file：只产出清单，不改 NBT")

    worth_map = {}
    if cc.get("worth_map_file"):
        wm_path = Path(cc["worth_map_file"])
        if wm_path.exists():
            wm_data = jsonlen.loads(wm_path.read_text(encoding="utf-8"))
            for k, v in (wm_data.get("building_table_class") or {}).items():
                cls = CLASS_ALIASES.get(str(v).lower())
                if cls:
                    worth_map[k] = cls
            report.log("per-(建筑,表) worth 映射: %d 条（优先于 chest_map 按表档）" % len(worth_map))
        else:
            report.log("worth_map_file 不存在: %s（回落 chest_map 按表档）" % wm_path)

    rels = [p.relative_to(data_dir).as_posix() for p in sorted(data_dir.rglob("*.nbt"))]
    index = original_index(cfg["mods_dir"])
    workers = int(cc.get("workers", cfg.get("workers", 6)))

    manifest = defaultdict(lambda: {"count": 0, "namespaces": Counter(), "files": set()})
    stats = {"tables": 0, "rewritten": 0, "unmapped": 0, "files": 0, "skipped": 0,
             "read_error": 0, "unrated_files": 0, "unrated_containers": 0}
    unrated_files = set()
    unrated_details = []
    rewrite_files = []

    def consume(res):
        if not res:
            return
        if res.get("read_error"):
            stats["read_error"] += 1
            return
        stats["rewritten"] += res["rewritten"]
        stats["unmapped"] += res["unmapped"]
        stats["skipped"] += res["skipped"]
        stats["unrated_containers"] += res.get("unrated_containers", 0)
        if res.get("unrated"):
            stats["unrated_files"] += 1
            unrated_files.add(res["rel"])
        if res["dirty"]:
            stats["files"] += 1
        details = res.get("details") or []
        rew = [{"original": d["original"], "target": d["target"]}
               for d in details if d["status"] == "rewritten"]
        if rew:
            rewrite_files.append({"rel": res["rel"], "tier": res.get("tier"), "entries": rew})
        if res.get("unrated") and details:
            unrated_details.append({
                "rel": res["rel"], "tier": None,
                "entries": [{"original": d["original"], "status": d["status"]} for d in details]})
        for table, ns in res["entries"]:
            e = manifest[table]
            e["count"] += 1
            e["namespaces"][ns] += 1
            if len(e["files"]) < 3:
                e["files"].add(res["rel"])
            stats["tables"] += 1

    if workers > 1:
        with ProcessPoolExecutor(max_workers=workers, initializer=_init,
                                 initargs=(str(data_dir), tiers.entries, mapping, index, worth_map)) as ex:
            for i, res in enumerate(ex.map(_work, rels, chunksize=8)):
                consume(res)
                if i % 500 == 0:
                    print("  箱子进度 %d/%d" % (i, len(rels)), flush=True)
    else:
        _init(str(data_dir), tiers.entries, mapping, index, worth_map)
        for rel in rels:
            consume(_work(rel))

    dump = {k: {"count": v["count"], "namespaces": dict(v["namespaces"]),
                "example_files": sorted(v["files"])} for k, v in sorted(manifest.items())}
    reports_dir = report.reports_dir
    reports_dir.mkdir(parents=True, exist_ok=True)
    (reports_dir / "chest_manifest.json").write_text(
        json.dumps(dump, ensure_ascii=False, indent=2), encoding="utf-8")
    (reports_dir / "chest_rewrites.json").write_text(
        json.dumps({
            "unrated_files": sorted(unrated_files),
            "unrated_details": sorted(unrated_details, key=lambda x: x["rel"]),
            "rewrites": sorted(rewrite_files, key=lambda x: x["rel"]),
        }, ensure_ascii=False, indent=2), encoding="utf-8")

    if mapping is None:
        namespaces = sorted({ns for v in dump.values() for ns in v["namespaces"]})
        template = {
            "_note": "填 class 为 basic/loot/treasure；namespace_theme 可选 normal/cold/sea/sand/end/nether",
            "table_class": {k: None for k in dump},
            "namespace_theme": {ns: "normal" for ns in namespaces},
            "default_theme": "normal",
            "target_pattern": cc.get("target_pattern", "lootcombo:chests/{theme}_x_t{tier}_{class}"),
        }
        (reports_dir / "chest_map.template.json").write_text(
            json.dumps(template, ensure_ascii=False, indent=2), encoding="utf-8")
        report.log("已写待填模板: _reports/chest_map.template.json（%d 张表）" % len(dump))

    report.add("manifest_tables", len(dump))
    report.add("stats", stats)
    report.log("箱子引用: %d 处 / %d 张原表；改写 %d / 未映射 %d / 已是自制表 %d / 文件 %d" %
               (stats["tables"], len(dump), stats["rewritten"], stats["unmapped"],
                stats["skipped"], stats["files"]))
    report.log("未标定（跳过 tier 改写）: 文件 %d / 箱子 %d；明细见 chest_rewrites.json" %
               (stats["unrated_files"], stats["unrated_containers"]))
    return report