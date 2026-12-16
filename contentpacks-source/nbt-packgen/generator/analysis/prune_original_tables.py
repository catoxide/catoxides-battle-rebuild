# -*- coding: utf-8 -*-
"""把最初的两张标定表按「20261214 实例 mod 是否还在」裁剪：
  ① 建筑评级表  building_tier.csv        （building, orig_tier, normalized_tier, matched_csv_key, match_type）
  ② 箱子映射 loot 表 building_chest_pairs.csv（building, chest, worth, error）

裁剪口径：building 列的命名空间对应的 mod 不在 20261214\\mods → 整行剔除。
存活判定：20261214\\mods 至少一个 jar 含 `data/<ns>/` 条目（minecraft 恒存活）。
箱子映射表额外标注：chest 列命名空间已删的行（引用死表，保留但标出）。

附带产出覆盖度对照（回答「标定没覆盖的建筑」）：
  - 评级表里有、箱子映射表里没有的建筑 = 无 loot 映射（标定未覆盖）；
  - 箱子映射表里有、评级表里没有的建筑。

输出（本目录）：
  BUILDING_TIER_pruned_20261215.csv
  BUILDING_CHEST_PAIRS_pruned_20261215.csv
  TABLES_PRUNE_REPORT_20261215.md
"""
import csv
from pathlib import Path

TEMP = Path(r"D:\喵喵\PCL\.minecraft\versions\20260714\temp")
MODS_214 = Path(r"D:\喵喵\PCL\.minecraft\versions\20261214\mods")
OUT_DIR = Path(__file__).resolve().parent

import zipfile


def namespaces_of_jars(mods_dir: Path):
    ns_map = {}
    for jar in sorted(mods_dir.glob("*.jar")):
        try:
            with zipfile.ZipFile(jar) as zf:
                seen = set()
                for name in zf.namelist():
                    if name.startswith("data/"):
                        parts = name.split("/", 2)
                        if len(parts) >= 2 and parts[1]:
                            seen.add(parts[1])
        except zipfile.BadZipFile:
            continue
        for ns in seen:
            ns_map.setdefault(ns, []).append(jar.name)
    return ns_map


def ns_of(key: str) -> str:
    return key.split(":", 1)[0] if ":" in key else ""


def read_csv(path: Path):
    with path.open(encoding="utf-8-sig", newline="") as f:
        rows = list(csv.reader(f))
    return rows[0], rows[1:]


def main():
    ns_214 = namespaces_of_jars(MODS_214)

    def alive(ns: str) -> bool:
        return ns == "minecraft" or ns in ns_214

    # ---------- ① 建筑评级表 ----------
    hdr_t, rows_t = read_csv(TEMP / "export_final" / "building_tier.csv")
    kept_t, removed_t = [], []
    for row in rows_t:
        (kept_t if alive(ns_of(row[0])) else removed_t).append(row)

    # ---------- ② 箱子映射 loot 表 ----------
    hdr_c, rows_c = read_csv(TEMP / "export_final" / "building_chest_pairs.csv")
    kept_c, removed_c, dead_chest = [], [], []
    for row in rows_c:
        if not alive(ns_of(row[0])):
            removed_c.append(row)
            continue
        if not alive(ns_of(row[1])):
            row = row + ["chest_mod_removed"]
            dead_chest.append(row)
        kept_c.append(row)

    # ---------- 覆盖度对照 ----------
    tier_buildings = {r[0] for r in kept_t}
    pair_buildings = {r[0] for r in kept_c}
    no_mapping = sorted(tier_buildings - pair_buildings)
    no_tier = sorted(pair_buildings - tier_buildings)

    # ---------- 输出 ----------
    out_t = OUT_DIR / "BUILDING_TIER_pruned_20261215.csv"
    with out_t.open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(hdr_t)
        w.writerows(kept_t)

    out_c = OUT_DIR / "BUILDING_CHEST_PAIRS_pruned_20261215.csv"
    with out_c.open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(hdr_c + ["chest_ns_status"])
        w.writerows(kept_c)

    # 被剔命名空间汇总
    from collections import Counter
    rem_t_ns = Counter(ns_of(r[0]) for r in removed_t)
    rem_c_ns = Counter(ns_of(r[0]) for r in removed_c)
    dead_c_ns = Counter(ns_of(r[1]) for r in dead_chest)

    lines = []
    lines.append("# 标定表裁剪报告（2026-12-15，按 20261214 实例）")
    lines.append("")
    lines.append(f"> 存活判定：20261214\\mods（{len(ns_214)} 个 data 命名空间）有 jar 含 `data/<ns>/`。")
    lines.append("")
    lines.append("## ① 建筑评级表 building_tier.csv")
    lines.append(f"- 原 {len(rows_t)} 行 → 保留 {len(kept_t)} 行，剔除 {len(removed_t)} 行")
    for ns, n in rem_t_ns.most_common():
        lines.append(f"  - 剔除 {ns}: {n} 行（mod 已不在 20261214）")
    lines.append("")
    lines.append("## ② 箱子映射 loot 表 building_chest_pairs.csv")
    lines.append(f"- 原 {len(rows_c)} 行 → 保留 {len(kept_c)} 行，剔除 {len(removed_c)} 行（building 的 mod 已删）")
    for ns, n in rem_c_ns.most_common():
        lines.append(f"  - 剔除 {ns}: {n} 行")
    lines.append(f"- 保留行中 chest 引用指向已删 mod 的：{len(dead_chest)} 行（已加列标注 chest_mod_removed）：")
    for ns, n in dead_c_ns.most_common():
        lines.append(f"  - {ns}: {n} 行")
    lines.append("")
    lines.append("## ③ 覆盖度对照（裁剪后口径）")
    lines.append(f"- 评级表有、箱子映射表没有的建筑（= 标定未覆盖 loot 映射）：{len(no_mapping)} 个")
    for b in no_mapping:
        lines.append(f"  - {b}")
    lines.append(f"- 箱子映射表有、评级表没有的建筑：{len(no_tier)} 个")
    for b in no_tier:
        lines.append(f"  - {b}")
    lines.append("")

    report = OUT_DIR / "TABLES_PRUNE_REPORT_20261215.md"
    report.write_text("\n".join(lines), encoding="utf-8")

    print(f"评级表: {len(rows_t)} -> {len(kept_t)} (剔除 {len(removed_t)}): {dict(rem_t_ns)}")
    print(f"箱子映射: {len(rows_c)} -> {len(kept_c)} (剔除 {len(removed_c)}): {dict(rem_c_ns)}")
    print(f"chest 引用死表行: {len(dead_chest)}: {dict(dead_c_ns)}")
    print(f"无映射建筑: {len(no_mapping)}; 无评级建筑: {len(no_tier)}")
    print(f"输出: {out_t.name} / {out_c.name} / {report.name}")


if __name__ == "__main__":
    main()