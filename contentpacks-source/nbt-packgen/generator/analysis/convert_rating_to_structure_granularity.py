# -*- coding: utf-8 -*-
"""把「建筑评级」的新命名空间从目录组粒度改成结构（NBT 模板 id）粒度。

- 删除 173 个新命名空间目录组行（status=尚未标定 且不在箱子稀有度里的建筑）；
  旧 588 已标定 + 36 Deprecated 旧建筑组保留原值。
- 补入箱子稀有度中所有还没有评级行的建筑（899 个新命名空间结构 id，含
  revampedvillages 的 structures/ 重复行与 2 个 jvs 坏 NBT —— 全部标 Deprecated/尚未标定）。
- 建筑评级行现在与箱子稀有度的 building 完全 1:1（1523 个），公式可精确匹配。
- 总集里那 173 行「无箱子建筑」补行随之删除；总集变为 3486 行（与箱子稀有度同序 1:1）。
- 之后还需重跑 make_calibration_formulas.py 并用 Excel 重算。
"""
from collections import defaultdict
from copy import copy
from pathlib import Path

from openpyxl import load_workbook
from openpyxl.styles import Alignment, Font, PatternFill
from openpyxl.worksheet.datavalidation import DataValidation

HERE = Path(__file__).resolve().parent
V2 = HERE / "BUILDING_CALIBRATION_20261215_v2.xlsx"

HEADER_FILL = PatternFill("solid", fgColor="4472C4")
HEADER_FONT = Font(bold=True, color="FFFFFF")
NEW_FILL = PatternFill("solid", fgColor="FCE4EC")
DEPRECATED_FILL = PatternFill("solid", fgColor="D9D9D9")
STATUS_LIST = '"已标定,已审阅-不改,尚未标定,Deprecated"'


def main():
    wb = load_workbook(V2)
    ws1 = wb["建筑评级"]
    ws2 = wb["箱子稀有度"]
    wm = wb["总集"]

    old_rows = []
    for r in range(2, ws1.max_row + 1):
        b = ws1.cell(row=r, column=1).value
        if b is None:
            continue
        old_rows.append((b, ws1.cell(row=r, column=2).value, ws1.cell(row=r, column=3).value,
                         ws1.cell(row=r, column=4).value))

    s2_last = ws2.max_row
    s2_buildings = []
    statuses = defaultdict(set)
    for r in range(2, s2_last + 1):
        b = ws2.cell(row=r, column=1).value
        if b is None:
            continue
        s2_buildings.append(b)
        statuses[b].add(ws2.cell(row=r, column=5).value)
    s2_set = set(s2_buildings)

    keep = [r for r in old_rows if not (r[0] not in s2_set and r[3] == "尚未标定")]
    removed = len(old_rows) - len(keep)
    have = {r[0] for r in keep}
    new_rows = []
    for b in sorted(s2_set - have):
        st = "Deprecated" if "Deprecated" in statuses[b] else "尚未标定"
        new_rows.append((b, None, None, st))
    out = keep + new_rows
    out.sort(key=lambda r: (r[3] == "Deprecated", str(r[0])))

    # rebuild 建筑评级 sheet in place
    idx = wb.sheetnames.index("建筑评级")
    del wb["建筑评级"]
    ws = wb.create_sheet("建筑评级", idx)
    ws.append(["building", "orig_tier", "normalized_tier", "状态"])
    for row in out:
        ws.append(list(row))
    for c in range(1, 5):
        cell = ws.cell(row=1, column=c)
        cell.fill = HEADER_FILL
        cell.font = HEADER_FONT
        cell.alignment = Alignment(horizontal="center", vertical="center")
    ws.freeze_panes = "A2"
    for col, w in zip("ABCD", (64, 12, 16, 14)):
        ws.column_dimensions[col].width = w
    ws.auto_filter.ref = f"A1:D{ws.max_row}"
    dv = DataValidation(type="list", formula1=STATUS_LIST, allow_blank=True)
    ws.add_data_validation(dv)
    dv.add(f"D2:D{ws.max_row}")
    for i, row in enumerate(out, start=2):
        st = row[3]
        fill = NEW_FILL if st == "尚未标定" else (DEPRECATED_FILL if st == "Deprecated" else None)
        if fill:
            for c in range(1, 5):
                ws.cell(row=i, column=c).fill = fill

    # 总集 rows beyond s2_last are the 173 old "no chest building" rows; drop them
    expected_last = s2_last  # header row 1 + data rows 2..s2_last
    if wm.max_row > expected_last:
        wm.delete_rows(expected_last + 1, wm.max_row - expected_last)
    for r in list(wm._cells.keys()):
        if r[0] > expected_last:
            del wm._cells[r]

    wb.save(V2)
    print("rating rows:", len(old_rows), "->", len(out),
          "(removed group rows:", removed, ", added structure rows:", len(new_rows), ")")
    print("master rows:", wm.max_row, "sheet2 rows:", s2_last)


if __name__ == "__main__":
    main()
