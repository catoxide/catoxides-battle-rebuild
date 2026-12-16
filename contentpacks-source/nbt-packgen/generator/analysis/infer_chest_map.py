# -*- coding: utf-8 -*-
"""一次性分析：从 v8.2 成品与 mod 原版对照，反推箱子 LootTable 重定向规则。

按方块顺序配对（结构 NBT 的 blocks 列表顺序在两版中一致）。
输出：原表 -> 新表后缀 的计数、命名空间 -> 主题 的分布。
"""
import io
import json
import re
import sys
import zipfile
from collections import Counter, defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from nbtgen import nbtio  # noqa: E402
from nbtgen.tiers import TierTable, split_structure_rel  # noqa: E402

INSTANCE = Path("D:/喵喵/PCL/.minecraft/versions/20260714")
REF = INSTANCE / "temp/override_datapack_v8.2-preview2.zip"


def orig_index():
    out = {}
    for jar in sorted((INSTANCE / "mods").glob("*.jar")):
        try:
            z = zipfile.ZipFile(jar)
        except Exception:
            continue
        for name in z.namelist():
            parts = name.split("/")
            if len(parts) >= 4 and parts[0] == "data" and parts[2] in ("structure", "structures") \
                    and name.endswith(".nbt") and parts[1] != "minecraft":
                out[(parts[1], "structure/" + "/".join(parts[3:]))] = (jar, name)
    return out


def chest_list(nf):
    out = []
    blocks = nf.get("blocks")
    if blocks is None or not hasattr(blocks, "tags"):
        return out
    for b in blocks.tags:
        nb = b.get("nbt") if hasattr(b, "get") else None
        if nb is None or not hasattr(nb, "get"):
            continue
        bid = nbtio.sval(nb, "id")
        if not bid or not any(k in bid for k in ("chest", "barrel", "shulker_box")):
            continue
        out.append((bid, nbtio.sval(nb, "LootTable"), nbtio.sval(nb, "x"), nbtio.sval(nb, "y"), nbtio.sval(nb, "z")))
    return out


LIMIT = 400
MAX_BYTES = 8 * 1024 * 1024


def main():
    tiers = TierTable.from_csv(INSTANCE / "temp/building_tier.csv")
    originals = orig_index()
    z = zipfile.ZipFile(REF)
    pairs = Counter()
    theme_by_ns = defaultdict(Counter)
    tier_by_ns = defaultdict(Counter)
    block_class = defaultdict(Counter)
    ns_block_class = defaultdict(Counter)
    mismatch = 0
    checked = 0
    candidates = []
    for name in z.namelist():
        if not name.endswith(".nbt"):
            continue
        if z.getinfo(name).file_size > MAX_BYTES:
            continue
        candidates.append(name)
    # 每个命名空间轮流取，避免全被 nova_structures 占满
    buckets = defaultdict(list)
    for name in candidates:
        parts = name.split("/")
        if len(parts) > 1:
            buckets[parts[1]].append(name)
    picked = []
    while len(picked) < LIMIT and any(buckets.values()):
        for ns in list(buckets):
            if buckets[ns]:
                picked.append(buckets[ns].pop(0))
                if len(picked) >= LIMIT:
                    break
    print("candidates:", len(candidates), "picked:", len(picked), flush=True)

    for idx, name in enumerate(picked):
        if idx % 25 == 0:
            print("progress", idx, "/", len(picked), flush=True)
        if idx == len(picked) - 1:
            print("progress", len(picked), "/", len(picked), flush=True)
        raw = z.read(name)
        dec, _ = nbtio.decode(raw)
        if b"lootcombo:chests" not in dec:
            continue
        ns, path = split_structure_rel(name)
        if ns is None:
            continue
        parts = name.split("/")
        src = originals.get((ns, "structure/" + "/".join(parts[3:])))
        if not src:
            continue
        jar, en = src
        o = chest_list(nbtio.load_bytes(zipfile.ZipFile(jar).read(en)))
        v = chest_list(nbtio.load_bytes(raw))
        if len(o) != len(v):
            mismatch += 1
            continue
        checked += 1
        tier, _, _ = tiers.match(ns, path)
        for (obid, ot, _, _, _), (_, vt, _, _, _) in zip(o, v):
            if ot and vt:
                suffix = vt.split("/", 1)[1] if "/" in vt else vt
                pairs[(ot, suffix)] += 1
                m = re.match(r"([a-z]+)_x_t\d+_(basic|loot|treasure)$", suffix)
                if m:
                    theme_by_ns[ns][m.group(1)] += 1
                    block_class[obid][m.group(2)] += 1
                    ns_block_class[(ot.split(":", 1)[0], obid)][m.group(2)] += 1
                tier_by_ns[ns][tier] += 1
    print("checked files:", checked, "len mismatch:", mismatch)
    print("\n== 原表 -> 新表后缀 (top 60) ==")
    for (ot, vt), c in pairs.most_common(60):
        print("%6d  %-55s -> %s" % (c, ot, vt))
    print("\n== 命名空间 -> 主题 ==")
    for ns, c in sorted(theme_by_ns.items()):
        print(ns, dict(c))
    print("\n== 方块 id -> 档位 ==")
    for bid, c in sorted(block_class.items(), key=lambda kv: -sum(kv[1].values())):
        print(" ", bid, dict(c))
    print("\n== (原表命名空间, 方块 id) -> 档位 ==")
    for k, c in sorted(ns_block_class.items(), key=lambda kv: -sum(kv[1].values()))[:20]:
        print(" ", k, dict(c))
    print("\n== 命名空间 -> 结构 tier ==")
    for ns, c in sorted(tier_by_ns.items()):
        print(ns, dict(c))

    # bootstrap 映射：每张原表取多数档位；主题取命名空间多数
    table_classes = defaultdict(Counter)
    for (ot, suffix), c in pairs.items():
        m = re.match(r"[a-z]+_x_t\d+_(basic|loot|treasure)$", suffix)
        if m:
            table_classes[ot][m.group(1)] += c
    table_map = {}
    conflicts = {}
    for ot, c in table_classes.items():
        cls, n = c.most_common(1)[0]
        table_map[ot] = cls
        if len(c) > 1:
            conflicts[ot] = dict(c)
    ns_theme = {ns: c.most_common(1)[0][0] for ns, c in theme_by_ns.items() if c}
    boot = {
        "_note": "从 v8.2 抽样反推，仅作 20260714 的 bootstrap / 对照用；新包请自行提供映射",
        "table_class": dict(sorted(table_map.items())),
        "namespace_theme": dict(sorted(ns_theme.items())),
        "default_theme": "normal",
        "target_pattern": "lootcombo:chests/{theme}_x_t{tier}_{class}",
    }
    out = Path(__file__).resolve().parent / "chest_map_bootstrap.json"
    out.write_text(json.dumps(boot, ensure_ascii=False, indent=2), encoding="utf-8")
    print("\nbootstrap written:", out)
    print("table_class:", len(table_map), "namespace_theme:", ns_theme)
    if conflicts:
        print("档位冲突的表:", len(conflicts))
        for ot, c in list(conflicts.items())[:15]:
            print("  ", ot, dict(c))


if __name__ == "__main__":
    main()