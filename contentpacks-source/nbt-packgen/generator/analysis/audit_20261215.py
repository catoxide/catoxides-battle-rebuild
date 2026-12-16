# -*- coding: utf-8 -*-
"""2026-12-15 机械审计（只读，不改产物）。

对应 STATUS.md 的 G1/G3/G4/G5 + 打包结构检查：

- G3 弹匣对账：产物里每把枪实写的 GunCurrentAmmoCount / HasBulletInBarrel
  vs 枪包 index→data 的 ammo_amount（历史 bug：所有枪写死 30）。
- G4 tier 覆盖：有实体/刷怪笼但 TierTable match 不到（→T0→被 min_tier=2 静默跳过）
  的 (ns, 结构目录)；以及 building_tier.csv 键与实际目录的错位。
- G5 空笼：所有命名空间里没有任何实体定义的 spawner/trial_spawner。
- G1 v8.2 全量箱子映射反推：逐结构文件对比「jar 原表 vs v8.2 改写后表」，
  反推出 原表→(theme,class) 的完整映射候选 chest_map-from-v82.json。
- 打包：zip 根层级检查（「多一层文件夹」坑）。

输出：analysis/audit_20261215_out/*.json + 控制台摘要。
"""
import json
import re
import sys
import zipfile
from collections import Counter, defaultdict
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from nbtgen import nbtio                                    # noqa: E402
from nbtgen.config import load as load_cfg                  # noqa: E402
from nbtgen.gunreg import GunRegistry                       # noqa: E402
from nbtgen.stages import chests as CH                      # noqa: E402
from nbtgen.stages import containers as CO                  # noqa: E402
from nbtgen.stages import repair as RP                      # noqa: E402
from nbtgen.tiers import TierTable, split_structure_rel, tier_num  # noqa: E402

CFG = load_cfg(ROOT / "configs" / "20260714.json")
OUT = Path(CFG["output"])
DATA = OUT / "data"
MODS = Path(CFG["mods_dir"])
CSV = Path(CFG["tier_csv"])
V82 = Path((CFG.get("chests") or {}).get("reference_pack") or
           "D:/喵喵/PCL/.minecraft/versions/20260714/temp/override_datapack_v8.2-preview2.zip")
DST = ROOT / "analysis" / "audit_20261215_out"
DST.mkdir(parents=True, exist_ok=True)

TARGET_RE = re.compile(r"^lootcombo:chests/([a-z0-9]+)_x_t(\d)_([a-z]+)$")


# ---------------------------------------------------------------- G3 弹匣
def audit_ammo():
    guns = GunRegistry()
    for root in CFG["gunpack_roots"]:
        guns.add_pack(root)
    guns.build_ammo()

    per_gun = defaultdict(Counter)   # gid -> Counter((count, barrel))
    unknown, overflow, nonfull = Counter(), Counter(), Counter()
    n_entities = 0
    for fp in sorted(DATA.rglob("*.nbt")):
        raw = fp.read_bytes()
        dec, _ = nbtio.decode(raw)
        if b"modern_kinetic_gun" not in dec:
            continue
        nf = nbtio.load_bytes(raw)
        for comp in nbtio.walk_compounds(nf):
            from nbtgen import entities as E
            if not E.has_gun(comp):
                continue
            n_entities += 1
            gid, count, barrel = E.gun_state(comp)
            per_gun[gid][(count, barrel)] += 1
            if gid not in guns.ammo:
                unknown[gid] += 1
                continue
            cap = guns.ammo[gid]
            if count + barrel > cap:
                overflow[gid] += 1
            elif count != cap:
                nonfull[gid] += 1

    ammo_table = {gid: {"ammo": guns.ammo.get(gid), "source": guns.ammo_source.get(gid)}
                  for gid in sorted(per_gun)}
    result = {
        "entities_with_gun": n_entities,
        "guns_used": len(per_gun),
        "unknown_gun_ids": dict(unknown),
        "overflow_count_plus_barrel_gt_cap": dict(overflow),
        "nonfull_magazine": dict(nonfull),
        "per_gun_written_values": {g: {"%d+%d" % k: v for k, v in c.items()}
                                   for g, c in sorted(per_gun.items())},
        "gunpack_ammo_table": ammo_table,
    }
    (DST / "g3_ammo.json").write_text(json.dumps(result, ensure_ascii=False, indent=1),
                                      encoding="utf-8")
    print("[G3] 持枪实体 %d / 用枪 %d 把" % (n_entities, len(per_gun)))
    print("[G3] 未注册 GunId: %s" % (dict(unknown) or "无"))
    print("[G3] 弹匣+上膛 超过容量: %s" % (dict(overflow) or "无"))
    print("[G3] 非满弹匣（info，arm 应写满）: %s" % (dict(nonfull) or "无"))
    lowcap = sorted(((g, guns.ammo.get(g)) for g in per_gun if guns.ammo.get(g, 99) <= 8),
                    key=lambda x: x[1])
    print("[G3] 低容量枪对账: %s" % lowcap)
    return result


# ---------------------------------------------------------------- G4 tier
def audit_tier():
    tiers = TierTable.from_csv(CSV)
    markers = (b"SpawnData", b"spawn_potentials", b"entities",
               b"minecraft:spawner", b"trial_spawner")
    by_dir = defaultdict(lambda: {"files": 0, "tiers": Counter(), "keys": Counter()})
    tier_files = Counter()
    for fp in sorted(DATA.rglob("*.nbt")):
        rel = fp.relative_to(DATA).as_posix()
        ns, path = split_structure_rel(rel)
        if ns is None:
            continue
        dec, _ = nbtio.decode(fp.read_bytes())
        if not any(m in dec for m in markers):
            continue
        tier, key, _ = tiers.match(ns, path)
        tier_files[tier] += 1
        parts = rel.split("/")
        top = parts[2] if len(parts) > 3 else (parts[2][:-4] if parts[2].endswith(".nbt") else "?")
        e = by_dir[(ns, top)]
        e["files"] += 1
        e["tiers"][tier] += 1
        e["keys"][key or "<无CSV键>"] += 1

    no_csv_key = {}
    matched_t0 = {}
    for (ns, top), v in sorted(by_dir.items()):
        if "<无CSV键>" in v["keys"]:
            no_csv_key[f"{ns}:{top}"] = {"files": v["files"], "keys": dict(v["keys"])}
        elif all(t == "T0" for t in v["tiers"]):
            matched_t0[f"{ns}:{top}"] = {"files": v["files"], "keys": dict(v["keys"])}

    result = {
        "files_with_entities_by_tier": dict(tier_files),
        "structure_dirs_with_entities": len(by_dir),
        "dirs_no_csv_key": no_csv_key,
        "dirs_matched_T0_by_design": matched_t0,
        "dirs_no_csv_key_count": len(no_csv_key),
        "dirs_matched_T0_count": len(matched_t0),
    }
    (DST / "g4_tier_coverage.json").write_text(
        json.dumps(result, ensure_ascii=False, indent=1), encoding="utf-8")
    print("[G4] 有实体文件按 tier: %s" % dict(tier_files))
    print("[G4] 有实体目录: %d | CSV 无键: %d | CSV 键但评级 T0: %d"
          % (len(by_dir), len(no_csv_key), len(matched_t0)))
    print("[G4] --- CSV 无键目录（按文件数，前 25）---")
    for k, v in sorted(no_csv_key.items(), key=lambda kv: -kv[1]["files"])[:25]:
        print("      %-55s %d files" % (k, v["files"]))
    return result


# ---------------------------------------------------------------- G5 空笼
def audit_empty_cages():
    per_ns = Counter()
    examples = defaultdict(list)
    for fp in sorted(DATA.rglob("*.nbt")):
        raw = fp.read_bytes()
        dec, _ = nbtio.decode(raw)
        if b"spawner" not in dec:
            continue
        rel = fp.relative_to(DATA).as_posix()
        ns = rel.split("/")[0]
        nf = nbtio.load_bytes(raw)
        for bnbt in nbtio.spawner_block_nbt(nf):
            if not RP._entity_ids(bnbt):
                per_ns[ns] += 1
                if len(examples[ns]) < 5:
                    examples[ns].append(rel)
    result = {"empty_cages_by_ns": dict(per_ns), "examples": dict(examples),
              "total": sum(per_ns.values())}
    (DST / "g5_empty_cages.json").write_text(json.dumps(result, ensure_ascii=False, indent=1),
                                             encoding="utf-8")
    print("[G5] 无实体定义的笼子: %d（按 ns: %s）" % (sum(per_ns.values()), dict(per_ns)))
    return result


# ---------------------------------------------------------------- G1 v8.2 映射反推
_G1 = {}


def _g1_init(mods_dir):
    _G1["index"] = CO.original_index(mods_dir)
    _G1["jar_cache"] = {}


def _g1_read_orig(ns, path):
    key = (ns, "structure/" + path + ".nbt")
    jar_cache = _G1["jar_cache"]
    if key not in _G1["index"]:
        return None
    jar, entry = _G1["index"][key]
    if jar not in jar_cache:
        jar_cache[jar] = zipfile.ZipFile(jar)
    try:
        nf = nbtio.load_bytes(jar_cache[jar].read(entry))
        return [nbtio.sval(c, "LootTable") for c in CH._container_compounds(nf)]
    except Exception:
        return None


def _g1_work(args):
    rel = args
    parts = rel.split("/")
    if len(parts) < 4 or parts[0] != "data" or parts[2] != "structure":
        return None
    ns, path = parts[1], "/".join(parts[3:])
    try:
        with zipfile.ZipFile(V82) as z:
            nf = nbtio.load_bytes(z.read(rel))
    except KeyError:
        return {"rel": rel, "missing_in_v82": True}
    except Exception:
        return {"rel": rel, "parse_error": True}
    comps = list(CH._container_compounds(nf))
    if not comps:
        return None
    orig = _g1_read_orig(ns, path[:-4] if path.endswith(".nbt") else path)
    if orig is None:
        return {"rel": rel, "no_orig": True}
    pairs = []
    for i, comp in enumerate(comps):
        cur = nbtio.sval(comp, "LootTable")
        o = orig[i] if i < len(orig) else None
        if o and cur:
            pairs.append((o, cur))
    return {"rel": rel, "pairs": pairs, "len_mismatch": len(comps) != len(orig)}


def audit_v82_mapping():
    rels = []
    with zipfile.ZipFile(V82) as z:
        rels = [n for n in z.namelist()
                if n.startswith("data/") and "/structure/" in n and n.endswith(".nbt")]
    print("[G1] v8.2 结构文件 %d 个，开始对比（6 worker）..." % len(rels))

    orig_votes = defaultdict(Counter)     # 原表 -> Counter(v8.2 目标)
    ns_theme = defaultdict(Counter)       # ns -> Counter(theme)
    conflicts, unparsed, stats = [], [], Counter()
    with ProcessPoolExecutor(max_workers=6, initializer=_g1_init,
                             initargs=(str(MODS),)) as ex:
        for i, res in enumerate(ex.map(_g1_work, rels, chunksize=16)):
            if not res:
                continue
            if res.get("missing_in_v82"):
                stats["missing_in_v82"] += 1
                continue
            if res.get("parse_error"):
                stats["parse_error"] += 1
                continue
            if res.get("no_orig"):
                stats["no_orig"] += 1
                continue
            if res.get("len_mismatch"):
                stats["len_mismatch_files"] += 1
            ns = res["rel"].split("/")[1]
            for o, cur in res["pairs"]:
                stats["pairs"] += 1
                orig_votes[o][cur] += 1
                m = TARGET_RE.match(cur)
                if m:
                    ns_theme[ns][m.group(1)] += 1
                elif cur.startswith("lootcombo:"):
                    unparsed.append({"file": res["rel"], "orig": o, "target": cur})
            if i % 1000 == 0:
                print("  G1 进度 %d/%d" % (i, len(rels)), flush=True)

    table_class, ambiguous = {}, {}
    for orig, votes in orig_votes.items():
        classes = Counter()
        for target, n in votes.items():
            m = TARGET_RE.match(target)
            if m:
                classes[m.group(3)] += n
        if not classes:
            continue
        if len(classes) == 1:
            table_class[orig] = next(iter(classes))
        else:
            top = classes.most_common()
            table_class[orig] = top[0][0]
            ambiguous[orig] = {"majority": top[0][0], "all": dict(votes)}

    themes = {ns: c.most_common(1)[0][0] for ns, c in ns_theme.items()}
    mapping = {
        "_note": "由 v8.2-preview2 产物反推（2026-12-15 audit_g1）。tier 不用 v8.2 的，"
                 "由当前 building_tier.csv 现算；class/theme 沿用 v8.2 的决定。",
        "table_class": table_class,
        "namespace_theme": themes,
        "default_theme": "normal",
        "target_pattern": "lootcombo:chests/{theme}_x_t{tier}_{class}",
    }
    (DST / "chest_map-from-v82.json").write_text(
        json.dumps(mapping, ensure_ascii=False, indent=1), encoding="utf-8")
    (DST / "g1_mapping_conflicts.json").write_text(
        json.dumps({"ambiguous_tables": ambiguous, "unparsed_targets": unparsed[:200],
                    "stats": dict(stats)}, ensure_ascii=False, indent=1), encoding="utf-8")

    manifest_keys = set()
    mpath = OUT / "_reports" / "chest_manifest.json"
    if mpath.exists():
        manifest_keys = set(json.loads(mpath.read_text(encoding="utf-8")).keys())
    covered = manifest_keys & set(table_class)
    result = {"stats": dict(stats), "distinct_orig_tables": len(orig_votes),
              "mapped_tables": len(table_class), "ambiguous_tables": len(ambiguous),
              "manifest_tables": len(manifest_keys), "manifest_covered": len(covered),
              "manifest_still_unmapped": len(manifest_keys - set(table_class)),
              "themes": themes}
    (DST / "g1_summary.json").write_text(json.dumps(result, ensure_ascii=False, indent=1),
                                         encoding="utf-8")
    print("[G1] 对比 pair %d / 原表 %d 张 / 可定档 %d / 多档冲突 %d" %
          (stats["pairs"], len(orig_votes), len(table_class), len(ambiguous)))
    print("[G1] chest_manifest 625 张中本次覆盖 %d，仍未覆盖 %d" %
          (len(covered), len(manifest_keys - set(table_class))))
    print("[G1] 映射候选已写 analysis/audit_20261215_out/chest_map-from-v82.json")
    return result


# ---------------------------------------------------------------- 打包检查
def audit_package():
    zp = Path(str(OUT) + ".zip")
    result = {"zip": str(zp), "exists": zp.exists()}
    if zp.exists():
        with zipfile.ZipFile(zp) as z:
            names = z.namelist()
            roots = Counter(n.split("/")[0] for n in names)
            result["root_entries"] = dict(roots)
            result["total"] = len(names)
            result["bad_backslash"] = sum(1 for n in names if "\\" in n)
            result["nested_data"] = sum(1 for n in names if n.count("data/") > 1)
    (DST / "pkg_check.json").write_text(json.dumps(result, ensure_ascii=False, indent=1),
                                        encoding="utf-8")
    print("[PKG] %s" % result)
    return result


if __name__ == "__main__":
    only = sys.argv[1] if len(sys.argv) > 1 else None
    if only in (None, "pkg"):
        audit_package()
    if only in (None, "g3"):
        audit_ammo()
    if only in (None, "g4"):
        audit_tier()
    if only in (None, "g5"):
        audit_empty_cages()
    if only in (None, "g1"):
        audit_v82_mapping()
    print("\n审计完成，详细结果在 %s" % DST)