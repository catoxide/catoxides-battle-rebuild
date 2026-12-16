# -*- coding: utf-8 -*-
"""把裁剪后的两张标定表整合成一个可编辑的 Excel：
  工作表1「建筑评级」：building / orig_tier / normalized_tier（定死 tier 的权威来源）
  工作表2「箱子稀有度」：building / tier / chest / worth
      - 每行一个 建筑-箱子 对；tier 是工作表1 normalized_tier 的定死值（非公式）；
      - worth 下拉可选 basic/loot/treasure，直接编辑；
      - 没有任何箱子映射的建筑也各给一行（chest/worth 留空），缺口一眼可见。
去掉 worth_source / worth_orig / error / chest_ns_status 等过程列。
"""
import csv
from pathlib import Path

from openpyxl import Workbook
from openpyxl.styles import Alignment, Font, PatternFill
from openpyxl.utils import get_column_letter
from openpyxl.worksheet.datavalidation import DataValidation
from openpyxl.formatting.rule import CellIsRule

HERE = Path(__file__).resolve().parent
TIER_CSV = HERE / "BUILDING_TIER_pruned_20261215.csv"
PAIRS_CSV = HERE / "BUILDING_CHEST_PAIRS_pruned_20261215.csv"
OUT = HERE / "BUILDING_CALIBRATION_20261215.xlsx"

HEADER_FILL = PatternFill("solid", fgColor="4472C4")
HEADER_FONT = Font(bold=True, color="FFFFFF")
GAP_FILL = PatternFill("solid", fgColor="FFF2CC")  # 无映射建筑的提示色


def read_csv(path):
    with path.open(encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f))


def style_header(ws, ncols, row=1):
    for c in range(1, ncols + 1):
        cell = ws.cell(row=row, column=c)
        cell.fill = HEADER_FILL
        cell.font = HEADER_FONT
        cell.alignment = Alignment(horizontal="center", vertical="center")
    ws.freeze_panes = ws.cell(row=row + 1, column=1)


def main():
    tiers = read_csv(TIER_CSV)
    pairs = read_csv(PAIRS_CSV)

    normalized = {r["building"]: r["normalized_tier"] for r in tiers}

    wb = Workbook()

    # ---------- 工作表1：建筑评级 ----------
    ws1 = wb.active
    ws1.title = "建筑评级"
    ws1.append(["building", "orig_tier", "normalized_tier"])
    for r in tiers:
        ws1.append([r["building"], r["orig_tier"], r["normalized_tier"]])
    style_header(ws1, 3)
    for col, w in zip("ABC", (46, 12, 16)):
        ws1.column_dimensions[col].width = w
    ws1.auto_filter.ref = f"A1:C{ws1.max_row}"

    # ---------- 工作表2：箱子稀有度 ----------
    ws2 = wb.create_sheet("箱子稀有度")
    ws2.append(["building", "tier", "chest", "worth"])

    pairs_by_building = {}
    for r in pairs:
        pairs_by_building.setdefault(r["building"], []).append(r["chest"])

    gap_rows = []
    for b in sorted({r["building"] for r in pairs} | set(normalized)):
        tier = normalized.get(b, "")
        chests = pairs_by_building.get(b)
        if chests:
            for chest in sorted(chests):
                worth = next(r["worth"] for r in pairs if r["building"] == b and r["chest"] == chest)
                ws2.append([b, tier, chest, worth])
        else:
            gap_rows.append(ws2.max_row + 1)
            ws2.append([b, tier, "", ""])
    style_header(ws2, 4)
    for col, w in zip("ABCD", (46, 10, 60, 12)):
        ws2.column_dimensions[col].width = w
    ws2.auto_filter.ref = f"A1:D{ws2.max_row}"

    # worth 下拉 + 颜色
    dv = DataValidation(type="list", formula1='"basic,loot,treasure"', allow_blank=True)
    ws2.add_data_validation(dv)
    dv.add(f"D2:D{ws2.max_row}")
    last = ws2.max_row
    ws2.conditional_formatting.add(f"D2:D{last}", CellIsRule(
        operator="equal", formula=['"treasure"'], fill=PatternFill("solid", fgColor="FFD966")))
    ws2.conditional_formatting.add(f"D2:D{last}", CellIsRule(
        operator="equal", formula=['"loot"'], fill=PatternFill("solid", fgColor="BDD7EE")))
    ws2.conditional_formatting.add(f"D2:D{last}", CellIsRule(
        operator="equal", formula=['"basic"'], fill=PatternFill("solid", fgColor="E2EFDA")))
    # 无映射建筑整行淡黄
    for row in gap_rows:
        for c in range(1, 5):
            ws2.cell(row=row, column=c).fill = GAP_FILL

    wb.save(OUT)
    print(f"工作表1 建筑评级: {len(tiers)} 行")
    print(f"工作表2 箱子稀有度: {last - 1} 行（其中无映射建筑 {len(gap_rows)} 行）")
    print(f"输出: {OUT}")


if __name__ == "__main__":
    main()