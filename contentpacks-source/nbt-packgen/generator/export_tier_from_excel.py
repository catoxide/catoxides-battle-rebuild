# -*- coding: utf-8 -*-
"""把标定 Excel 的「建筑评级」导出为生成器输入 inputs/building_tier.csv。

- 只导出状态不是 Deprecated 的行（旧 588 已标定 + 尚未标定 + 已审阅-不改）。
- normalized_tier 原样写：T0..T6 / 无评级（生成器把 无评级 按 T0）、空白（生成器视为未标定，不替换）。
- matched_csv_key / match_type 对已有行沿用旧 CSV；新结构用 building 冒号后的路径 + "excel"。
- 用法：python export_tier_from_excel.py
"""
import csv
from pathlib import Path

from openpyxl import load_workbook

HERE = Path(__file__).resolve().parent
XLSX = HERE / "analysis" / "BUILDING_CALIBRATION_20261215_v3.xlsx"
OUT = HERE / "inputs" / "building_tier.csv"


def main():
    old_meta = {}
    if OUT.exists():
        with OUT.open(encoding="utf-8-sig", newline="") as f:
            for row in csv.DictReader(f):
                b = (row.get("building") or "").strip()
                if b:
                    old_meta[b] = (row.get("matched_csv_key") or "", row.get("match_type") or "")

    wb = load_workbook(XLSX, read_only=True, data_only=True)
    rows = []
    for r in wb["建筑评级"].iter_rows(min_row=2, values_only=True):
        if not r or not r[0]:
            continue
        building = str(r[0]).strip()
        orig = ("" if r[1] is None else str(r[1])).strip()
        norm = ("" if r[2] is None else str(r[2])).strip()
        status = ("" if r[3] is None else str(r[3])).strip()
        if status == "Deprecated":
            continue
        matched, mtype = old_meta.get(building, (building.split(":", 1)[1] if ":" in building else building, "excel"))
        rows.append({
            "building": building,
            "orig_tier": orig,
            "normalized_tier": norm,
            "matched_csv_key": matched,
            "match_type": mtype,
        })

    with OUT.open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=["building", "orig_tier", "normalized_tier", "matched_csv_key", "match_type"])
        w.writeheader()
        w.writerows(rows)
    graded = sum(1 for r in rows if r["normalized_tier"] in ("T0", "T1", "T2", "T3", "T4", "T5", "T6", "无评级"))
    print("building_tier.csv: %d rows (%d 可解析 tier, %d 空白/未标定)" %
          (len(rows), graded, len(rows) - graded))


if __name__ == "__main__":
    main()
