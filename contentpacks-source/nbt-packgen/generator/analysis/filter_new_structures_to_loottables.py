# -*- coding: utf-8 -*-
"""新命名空间结构只保留有 loottable 的；revampedvillages 有效结构全标「已审阅-不改」。

- 新命名空间 = building 含 `:structure/` 或 `:structures/` 的结构级行。
- 「有 loottable」= 箱子稀有度里该 building 至少有一行 chest 非空且不是 "(解析失败)"。
- 没有 loottable 的新结构：从 建筑评级 / 箱子稀有度 / 总集 同时删掉（总集与箱子稀有度
  同序 1:1，按相同行号删）。
- 旧 588 已标定 + 36 旧 Deprecated 建筑组保留（含旧的无箱子 gap 行；它们是旧标定）。
- revampedvillages 有效（singular，非 Deprecated）结构：建筑评级状态与箱子稀有度状态
  都改成「已审阅-不改」→ 总集解析状态=不更改、新掉落表留空。
  revampedvillages:structures/... 的重复历史行已经是 Deprecated，保持不动。

跑完后需重跑 make_calibration_formulas.py 并用 Excel 重算。
"""
import collections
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

    last = ws2.max_row
    building_rows = collections.defaultdict(list)
    has_loot = collections.defaultdict(bool)
    for r in range(2, last + 1):
        b = ws2.cell(row=r, column=1).value
        if b is None:
            continue
        building_rows[b].append(r)
        c = ws2.cell(row=r, column=3).value
        if c and str(c) != "(解析失败)":
            has_loot[b] = True

    new_keys = {b for b in building_rows if ":structure/" in str(b) or ":structures/" in str(b)}
    remove_keys = {b for b in new_keys if not has_loot[b]}
    delete_rows = sorted(r for b in remove_keys for r in building_rows[b])
    print("new structure keys:", len(new_keys), "keep:", len(new_keys - remove_keys),
          "drop no-loot:", len(remove_keys), "rows removed:", len(delete_rows))

    # revampedvillages active singular rows -> 已审阅-不改
    rv_rows = 0
    for r in range(2, last + 1):
        b = ws2.cell(row=r, column=1).value
        if b is None:
            continue
        if str(b).startswith("revampedvillages:structure/") and b not in remove_keys:
            ws2.cell(row=r, column=5).value = "已审阅-不改"
            rv_rows += 1
    print("revampedvillages active rows -> 已审阅-不改:", rv_rows)

    # delete same rows from 总集 and 箱子稀有度 (descending)
    for r in reversed(delete_rows):
        ws2.delete_rows(r)
        wm.delete_rows(r)
    # drop phantom trailing cells in 总集 if any
    for r in list(wm._cells.keys()):
        if r[0] > ws2.max_row:
            del wm._cells[r]

    # rebuild 建筑评级
    old_rows = []
    for r in range(2, ws1.max_row + 1):
        b = ws1.cell(row=r, column=1).value
        if b is None:
            continue
        row = (b, ws1.cell(row=r, column=2).value, ws1.cell(row=r, column=3).value,
               ws1.cell(row=r, column=4).value)
        if b in remove_keys:
            continue
        if str(b).startswith("revampedvillages:structure/") and row[3] != "Deprecated":
            row = (row[0], row[1], row[2], "已审阅-不改")
        old_rows.append(row)
    dropped_rating = sum(1 for r in range(2, ws1.max_row + 1)
                         if ws1.cell(row=r, column=1).value in remove_keys)
    old_rows.sort(key=lambda x: (x[3] == "Deprecated", str(x[0])))

    idx = wb.sheetnames.index("建筑评级")
    del wb["建筑评级"]
    ws = wb.create_sheet("建筑评级", idx)
    ws.append(["building", "orig_tier", "normalized_tier", "状态"])
    for row in old_rows:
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
    for i, row in enumerate(old_rows, start=2):
        st = row[3]
        fill = NEW_FILL if st == "尚未标定" else (DEPRECATED_FILL if st == "Deprecated" else None)
        if fill:
            for c in range(1, 5):
                ws.cell(row=i, column=c).fill = fill

    wb.save(V2)
    print("rating rows:", len(old_rows), "(dropped", dropped_rating, ")")
    print("sheet2 rows:", ws2.max_row, "master rows:", wm.max_row)


if __name__ == "__main__":
    main()
