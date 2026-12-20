# -*- coding: utf-8 -*-
"""从标定 Excel v3「箱子稀有度」导出 per-(建筑, 表) worth 映射 -> inputs/chest_worth_by_building.json。

结构：{"_note": ..., "building_table_class": {"<building>|<table>": "basic|loot|treasure"}}
键用 "<building>|<table>"（building=Excel building 列原样，table=chest 列原样）。
chests 阶段按 (matched_building_key, table) 查此映射取 class，查不到回落 chest_map 的按表档。
"""
import json
import sys
from collections import Counter
from pathlib import Path

from openpyxl import load_workbook

HERE = Path(__file__).resolve().parent
XLSX = HERE / "analysis" / "BUILDING_CALIBRATION_20261215_v3.xlsx"
OUT = HERE / "inputs" / "chest_worth_by_building.json"
VALID = {"basic", "loot", "treasure"}


def normalize_building(b):
    """Excel building 键 -> TierTable.match 返回的 matched_key 格式。

    TierTable 内部把结构级键的 structure/ 前缀剥掉（tiers.py:29-33），match 返回
    matched_key = ns:path（无 structure/）。worth_map 的键必须同格式才能被 chests 阶段查到。
    旧 588 建筑组键（ns:name，无 structure/）原样保留。
    """
    if ":" not in b:
        return b
    ns, rest = b.split(":", 1)
    for prefix in ("structure/", "structures/"):
        if rest.startswith(prefix):
            rest = rest[len(prefix):]
            break
    return "%s:%s" % (ns, rest)


def main():
    wb = load_workbook(XLSX, read_only=True, data_only=True)
    ws = wb["箱子稀有度"]
    hdr = [str(c.value or "") for c in ws[1]]
    c_b, c_chest, c_w = hdr.index("building"), hdr.index("chest"), hdr.index("worth")

    mapping = {}
    skipped_empty = 0
    skipped_bad = 0
    by_ns = Counter()
    for row in ws.iter_rows(min_row=2, values_only=True):
        if not row or not row[c_b]:
            continue
        b = str(row[c_b]).strip()
        chest = str(row[c_chest]).strip() if row[c_chest] else ""
        worth = str(row[c_w]).strip().lower() if row[c_w] else ""
        if not chest or not worth:
            skipped_empty += 1
            continue
        if worth not in VALID:
            skipped_bad += 1
            continue
        key = "%s|%s" % (normalize_building(b), chest)
        if key in mapping and mapping[key] != worth:
            print("  !! 冲突 %s: %s vs %s（保留首个）" % (key, mapping[key], worth))
            continue
        mapping[key] = worth
        ns = b.split(":")[0] if ":" in b else "?"
        by_ns[ns] += 1
    wb.close()

    OUT.write_text(json.dumps({
        "_note": "per-(building,table) worth 档；chests 阶段按 (matched_building_key, table) 查，回落 chest_map 按表档。键=<building>|<table>",
        "building_table_class": mapping,
    }, ensure_ascii=False, indent=1), encoding="utf-8")

    print("chest_worth_by_building.json: %d 条 (building,table)->worth" % len(mapping))
    print("  跳过(空 chest/worth): %d | 跳过(非法 worth): %d" % (skipped_empty, skipped_bad))
    print("  按命名空间:", dict(by_ns.most_common(12)))

    # 验证：建筑评级 的 building 键 与 箱子稀有度 的 building 键 是否 1:1 对齐
    wb2 = load_workbook(XLSX, read_only=True, data_only=True)
    ws2 = wb2["建筑评级"]
    rating_keys = set()
    for row in ws2.iter_rows(min_row=2, values_only=True):
        if row and row[0]:
            rating_keys.add(str(row[0]).strip())
    wb2.close()
    worth_buildings = {k.split("|")[0] for k in mapping}
    only_worth = worth_buildings - rating_keys
    print()
    print("== 键对齐验证 ==")
    print("  建筑评级 building 键: %d | 箱子稀有度(有worth) building 键: %d" % (len(rating_keys), len(worth_buildings)))
    print("  worth 里有但建筑评级没有的 building: %d %s" % (len(only_worth), sorted(only_worth)[:5]))


if __name__ == "__main__":
    main()