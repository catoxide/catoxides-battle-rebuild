# -*- coding: utf-8 -*-
"""从 sagittarius-pack 枪械科技树导出生成器枪表 inputs/guns.json。

- tiers：techs/tree.json 里每个带 iconCustomData.GunId 的节点，按 node.tier（0..5）分组。
- heavy：沿用旧表里还在科技树中的重武器（目前只剩 tacz:minigun；发射器已不在科技树）。
- sniper：旧表里还在科技树中的狙击/精确射手 + 新树 desc 类别为「狙击枪」的枪。
- lmg：旧表里还在科技树中的轻机枪 + 新树 desc 类别为「机枪」的枪，排除 heavy。
- 用法：python export_guns_from_tech_tree.py
"""
import json
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
TREE = HERE.parent.parent / "sagittarius-pack" / "techs" / "tree.json"
OUT = HERE / "inputs" / "guns.json"
VALID_TIERS = ("T0", "T1", "T2", "T3", "T4", "T5")


def gun_type(desc):
    first = (desc or "").split("\n", 1)[0]
    parts = first.split("·")
    return parts[1].strip() if len(parts) > 1 else ""


def main():
    data = json.loads(TREE.read_text(encoding="utf-8"))
    gun_tier = {}
    gun_type_by_id = {}
    for node in data.get("nodes", []):
        gid = ((node.get("iconCustomData") or {}).get("GunId") or "").strip()
        if not gid:
            continue
        tier = int(node.get("tier", 0))
        if gid in gun_tier:
            raise SystemExit("科技树里 GunId 重复: %s" % gid)
        gun_tier[gid] = tier
        gun_type_by_id[gid] = gun_type(node.get("desc"))
    if not gun_tier:
        raise SystemExit("科技树里没有枪节点: %s" % TREE)

    old = json.loads(OUT.read_text(encoding="utf-8")) if OUT.exists() else {}
    tree_ids = set(gun_tier)
    old_heavy = set(old.get("heavy") or [])
    old_sniper = set(old.get("sniper") or [])
    old_lmg = set(old.get("lmg") or [])

    heavy = sorted(old_heavy & tree_ids)
    sniper = sorted((old_sniper & tree_ids) | {g for g, t in gun_type_by_id.items() if t == "狙击枪"})
    lmg = sorted(((old_lmg & tree_ids) | {g for g, t in gun_type_by_id.items() if t == "机枪"}) - set(heavy))

    tiers = {name: [] for name in VALID_TIERS}
    for gid, tier in sorted(gun_tier.items()):
        name = "T%d" % tier
        if name not in tiers:
            raise SystemExit("枪 tier 越界: %s -> %s" % (gid, tier))
        tiers[name].append(gid)

    out = {
        "_note": "从 contentpacks-source/sagittarius-pack/techs/tree.json（枪械科技树）导出的 tier 表；T0..T5。tier 只决定候选池；过滤器见 heavy/sniper/lmg。",
        "tiers": tiers,
        "heavy": heavy,
        "sniper": sniper,
        "lmg": lmg,
    }
    OUT.write_text(json.dumps(out, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    old_ids = {g for ids in (old.get("tiers") or {}).values() for g in ids}
    new_ids = set(gun_tier)
    print("guns.json: %d 把 (旧 %d 把)" % (len(new_ids), len(old_ids)))
    print("tier 分布:", dict(Counter(gun_tier.values())))
    print("新增 %d / 移除 %d" % (len(new_ids - old_ids), len(old_ids - new_ids)))
    print("heavy %d / sniper %d / lmg %d" % (len(heavy), len(sniper), len(lmg)))


if __name__ == "__main__":
    main()
