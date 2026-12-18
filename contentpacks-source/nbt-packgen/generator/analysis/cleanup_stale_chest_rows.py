# -*- coding: utf-8 -*-
"""清理标定数据里的旧 v2 占位引用（只留真实内容）：

- minecraft:chests/tier_N（旧 convert_trial_vault.py / v2_engine 的占位表，原版不存在）
- integrated_stronghold:dispensers/maze（旧表里的死引用）

工作簿：
- 建筑还有其他真实箱子行的：删掉这行占位行（箱子稀有度与总集同序同行一起删）。
- 建筑没有其他真实箱子行的（biomeswevegone:bog_trial / joshie:prismarine_trial_chamber /
  nova_structures:trident_trials_monument）：保留该建筑一行，清空 chest/worth；
  Deprecated 建筑仍标 Deprecated，其余标「已审阅-不改」（与无箱子行的旧约定一致）。
- 删完/改完后再跑 make_calibration_formulas.py 重贴公式，并用 Excel 重算保存缓存值。

CSV：去掉对应 chest 行（pruned 20261215 / 固化的 0714 原始副本）。

用法：python analysis/cleanup_stale_chest_rows.py [--csv-only]
"""
import csv
import sys
from collections import Counter
from copy import copy
from pathlib import Path

from openpyxl import load_workbook

HERE = Path(__file__).resolve().parent
BASE = HERE.parent
V2 = HERE / "BUILDING_CALIBRATION_20261215_v2.xlsx"
CSVS = [
    HERE / "BUILDING_CHEST_PAIRS_pruned_20261215.csv",
    HERE / "BUILDING_CHEST_PAIRS_20260714_original.csv",
]

STALE_EXACT = {"integrated_stronghold:dispensers/maze"}
STALE_PREFIX = "minecraft:chests/tier_"


def is_stale(chest):
    if chest is None:
        return False
    s = str(chest)
    return s in STALE_EXACT or s.startswith(STALE_PREFIX)


def clean_csvs():
    for p in CSVS:
        if not p.exists():
            continue
        with p.open(encoding="utf-8-sig", newline="") as f:
            rows = list(csv.DictReader(f))
            fields = list(rows[0].keys()) if rows else []
        kept = [r for r in rows if not is_stale(r.get("chest"))]
        removed = len(rows) - len(kept)
        if removed:
            with p.open("w", encoding="utf-8-sig", newline="") as f:
                w = csv.DictWriter(f, fieldnames=fields)
                w.writeheader()
                w.writerows(kept)
        print(f"{p.name}: {len(rows)} -> {len(kept)} (removed {removed})")


def clean_workbook():
    wb = load_workbook(V2)  # keep formulas/styles
    ws2 = wb["箱子稀有度"]
    wm = wb["总集"]
    n_rows = ws2.max_row

    buildings = {r: ws2.cell(row=r, column=1).value for r in range(2, n_rows + 1)}
    stale = [r for r in range(2, n_rows + 1) if is_stale(ws2.cell(row=r, column=3).value)]
    stale_set = set(stale)
    print("stale rows in 箱子稀有度:", len(stale))

    non_stale_count = Counter()
    for r in range(2, n_rows + 1):
        if r in stale_set:
            continue
        non_stale_count[buildings[r]] += 1

    delete_rows = []
    convert_rows = {}
    for r in stale:
        b = buildings[r]
        if non_stale_count[b] == 0 and b not in {v for v in convert_rows.values()}:
            convert_rows[r] = b
        else:
            delete_rows.append(r)

    for r, b in convert_rows.items():
        old_status = ws2.cell(row=r, column=5).value
        ws2.cell(row=r, column=3).value = None
        ws2.cell(row=r, column=4).value = None
        ws2.cell(row=r, column=5).value = "Deprecated" if old_status == "Deprecated" else "已审阅-不改"
        print("convert to no-chest row:", b, "->", ws2.cell(row=r, column=5).value)

    # 同序删行：总集前 n_rows 行与箱子稀有度一一对应
    for r in sorted(delete_rows, reverse=True):
        ws2.delete_rows(r)
        wm.delete_rows(r)
    print("deleted rows:", len(delete_rows))
    wb.save(V2)
    print("saved", V2)


def main():
    clean_csvs()
    if "--csv-only" in sys.argv:
        return
    clean_workbook()


if __name__ == "__main__":
    main()
