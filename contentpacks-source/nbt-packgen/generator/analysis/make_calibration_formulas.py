# -*- coding: utf-8 -*-
"""把标定 Excel（BUILDING_CALIBRATION_20261215_v2.xlsx）改成公式联动：

- 箱子稀有度!B（tier）：公式查「建筑评级」normalized_tier；精确匹配失败时按建筑组
  （`ns:structure/<first>` -> `ns:<first>`，映射表在隐藏 sheet「建筑组映射」）回退。
- 总集：前 3501 行与「箱子稀有度」同序，A/C/H/J 引用箱子稀有度；B tier 查建筑评级；
  D class / E theme 查隐藏「参数」sheet（来自 inputs/chest_map.json）；F 新掉落表、
  G 解析状态、I 建筑评级用公式算出（含 class/worth 一致性、tier 无法解析等）。
  隐藏辅助列 J=worth、K=tier_n、L=建筑组。
- 建筑评级仍为唯一可编辑的 tier/状态来源；编辑后 Excel 自动重算。
- 局限：总集行集合（前 3501 行 + 173 个无箱子建筑）是快照，新增/删除建筑行不会
  自动增删；需要重跑本脚本（或后续维护脚本）刷新行集合。不要在箱子稀有度中间
  插行/排序，否则总集的同序引用会错位。

用法：D:\\AI\\miniconda\\python.exe analysis/make_calibration_formulas.py
"""
import json
from copy import copy
from pathlib import Path

from openpyxl import load_workbook
from openpyxl.styles import Alignment, Font, PatternFill

HERE = Path(__file__).resolve().parent
BASE = HERE.parent
V2 = HERE / "BUILDING_CALIBRATION_20261215_v2.xlsx"
CHEST_MAP = BASE / "inputs" / "chest_map.json"

HEADER_FILL = PatternFill("solid", fgColor="4472C4")
HEADER_FONT = Font(bold=True, color="FFFFFF")

TIER_LIST = '{"T0","T1","T2","T3","T4","T5","T6"}'


def group_key(b):
    b = str(b)
    if ":" not in b:
        return b
    ns, rest = b.split(":", 1)
    for p in ("structure/", "structures/"):
        if rest.startswith(p):
            rest = rest[len(p):]
            break
    first = rest.split("/", 1)[0]
    return ns + ":" + first


def tier_formula(row, group_cell):
    a = f"$A{row}"
    # 注意：VLOOKUP 命中空单元格时在 Excel 里显示 0、ISNUMBER 还是 FALSE；
    # 用 &"" 把空值变空串、非空文本原样保留。
    return (
        f'=IFERROR(VLOOKUP({a},\'建筑评级\'!$A:$C,3,FALSE)&"",'
        f'IFERROR(VLOOKUP({group_cell},\'建筑评级\'!$A:$C,3,FALSE)&"",""))'
    )


def main():
    cm = json.loads(CHEST_MAP.read_text(encoding="utf-8"))
    table_class = cm.get("table_class", {})
    ns_theme = cm.get("namespace_theme", {})
    default_theme = cm.get("default_theme", "normal")
    pattern = cm.get("target_pattern", "lootcombo:chests/{theme}_x_t{tier}_{class}")

    wb = load_workbook(V2)
    ws_master = wb["总集"]
    ws_tier = wb["建筑评级"]
    ws_chest = wb["箱子稀有度"]

    s2_last = ws_chest.max_row
    s1_last = ws_tier.max_row
    master_last = ws_master.max_row

    # ---------- 隐藏映射：建筑组 ----------
    buildings = set()
    for r in ws_chest.iter_rows(min_row=2, max_row=s2_last, values_only=True):
        if r and r[0]:
            buildings.add(str(r[0]))
    for r in ws_tier.iter_rows(min_row=2, max_row=s1_last, values_only=True):
        if r and r[0]:
            buildings.add(str(r[0]))
    for name in ("建筑组映射",):
        if name in wb.sheetnames:
            del wb[name]
    ws_map = wb.create_sheet("建筑组映射")
    ws_map.append(["building", "group"])
    for b in sorted(buildings):
        ws_map.append([b, group_key(b)])
    for c in range(1, 3):
        cell = ws_map.cell(row=1, column=c)
        cell.fill = HEADER_FILL
        cell.font = HEADER_FONT
    ws_map.sheet_state = "hidden"

    # ---------- 隐藏参数：chest_map ----------
    if "参数" in wb.sheetnames:
        del wb["参数"]
    ws_p = wb.create_sheet("参数")
    ws_p.append(["chest", "class"])
    for chest, cls in sorted(table_class.items()):
        ws_p.append([chest, cls])
    ws_p.cell(row=1, column=4, value="namespace")
    ws_p.cell(row=1, column=5, value="theme")
    r = 2
    for ns, theme in sorted(ns_theme.items()):
        ws_p.cell(row=r, column=4, value=ns)
        ws_p.cell(row=r, column=5, value=theme)
        r += 1
    ws_p.cell(row=1, column=7, value="default_theme")
    ws_p.cell(row=1, column=8, value=default_theme)
    ws_p.cell(row=2, column=7, value="target_pattern")
    ws_p.cell(row=2, column=8, value=pattern)
    for c in (1, 2, 4, 5, 7, 8):
        cell = ws_p.cell(row=1, column=c)
        cell.fill = HEADER_FILL
        cell.font = HEADER_FONT
    ws_p.sheet_state = "hidden"

    # ---------- 箱子稀有度：F 建筑组（隐藏）+ B tier 公式 ----------
    hdr = ws_chest.cell(row=1, column=6, value="建筑组(helper)")
    src_style = ws_chest.cell(row=1, column=5)
    hdr.fill = copy(src_style.fill)
    hdr.font = copy(src_style.font)
    hdr.alignment = copy(src_style.alignment)
    ws_chest.column_dimensions["F"].hidden = True
    for row in range(2, s2_last + 1):
        ws_chest.cell(row=row, column=6,
                      value=f"=IFERROR(VLOOKUP($A{row},'建筑组映射'!$A:$B,2,FALSE),$A{row})")
        ws_chest.cell(row=row, column=2, value=tier_formula(row, f"$F{row}"))

    # ---------- 总集：公式列 ----------
    hdr_src = ws_master.cell(row=1, column=9)
    for col, name in ((10, "chest_map_class(helper)"), (11, "tier_n(helper)"), (12, "建筑组(helper)")):
        cell = ws_master.cell(row=1, column=col, value=name)
        cell.fill = copy(hdr_src.fill)
        cell.font = copy(hdr_src.font)
        cell.alignment = copy(hdr_src.alignment)
        ws_master.column_dimensions[ws_master.cell(row=1, column=col).column_letter].hidden = True

    for row in range(2, master_last + 1):
        if row <= s2_last:
            # A/C/D/H 跟随箱子稀有度同序行；D 是三档标定（worth/class）
            ws_master.cell(row=row, column=1,
                           value=f"=IF('箱子稀有度'!A{row}=\"\",\"\",'箱子稀有度'!A{row})")
            ws_master.cell(row=row, column=3,
                           value=f"=IF('箱子稀有度'!C{row}=\"\",\"\",'箱子稀有度'!C{row})")
            ws_master.cell(row=row, column=4,
                           value=f"=IF('箱子稀有度'!D{row}=\"\",\"\",'箱子稀有度'!D{row})")
            ws_master.cell(row=row, column=8,
                           value=f"=IF('箱子稀有度'!E{row}=\"\",\"\",'箱子稀有度'!E{row})")
        ws_master.cell(row=row, column=12,
                       value=f"=IFERROR(VLOOKUP($A{row},'建筑组映射'!$A:$B,2,FALSE),$A{row})")
        # B tier
        ws_master.cell(row=row, column=2, value=tier_formula(row, f"$L{row}"))
        # J chest_map class (helper)
        ws_master.cell(row=row, column=10,
                       value=f'=IF($C{row}="","",IFERROR(VLOOKUP($C{row},\'参数\'!$A:$B,2,FALSE),""))')
        # E theme
        ws_master.cell(row=row, column=5,
                       value=(f'=IF($C{row}="","",IFERROR(VLOOKUP(LEFT($C{row},FIND(":",$C{row})-1),'
                              f'\'参数\'!$D:$E,2,FALSE),\'参数\'!$H$1))'))
        # K tier_n
        ws_master.cell(row=row, column=11,
                       value=(f'=IF($B{row}="","",IF($B{row}="无评级","0",'
                              f'IF(ISNUMBER(MATCH($B{row},{TIER_LIST},0)),MID($B{row},2,1),"")))'))
        # G 解析状态（D=worth 三档标定；J=chest_map class；B=tier；K=tier_n）
        g = (
            f'=IF($H{row}="Deprecated","Deprecated",'
            f'IF($H{row}="已审阅-不改","不更改",'
            f'IF($C{row}="","未鉴定",'
            f'IF($C{row}="(解析失败)","解析失败",'
            f'IF($B{row}="","未鉴定",'
            f'IF($K{row}="","tier无法解析("&$B{row}&")",'
            f'IF($D{row}="","未鉴定",'
            f'IF($J{row}="","未映射表(chest_map缺)",'
            f'IF($J{row}<>$D{row},"class不一致(chest_map="&$J{row}&")",'
            f'IF($K{row}="0","tier0","可解析"))))))))))'
        )
        ws_master.cell(row=row, column=7, value=g)
        # F 新掉落表（最终）：tier 来自建筑评级，class 来自箱子稀有度的三档标定(D=worth)，
        # theme 来自 namespace_theme；chest_map class(J) 只用于 解析状态 的一致性告警。
        f = (
            f'=IF(OR($H{row}="Deprecated",$H{row}="已审阅-不改",$C{row}="",'
            f'$C{row}="(解析失败)",$B{row}="",$K{row}="",$D{row}=""),"",'
            f'SUBSTITUTE(SUBSTITUTE(SUBSTITUTE(\'参数\'!$H$2,"{{theme}}",$E{row}),'
            f'"{{tier}}",$K{row}),"{{class}}",$D{row}))'
        )
        ws_master.cell(row=row, column=6, value=f)
        # I 建筑评级状态（精确 -> 建筑组）
        ws_master.cell(row=row, column=9,
                       value=(f'=IFERROR(VLOOKUP($A{row},\'建筑评级\'!$A:$D,4,FALSE),'
                              f'IFERROR(VLOOKUP($L{row},\'建筑评级\'!$A:$D,4,FALSE),"-"))'))

    ws_master.column_dimensions["J"].hidden = True
    ws_master.column_dimensions["K"].hidden = True
    ws_master.column_dimensions["L"].hidden = True

    try:
        wb.calculation.fullCalcOnLoad = True
    except Exception:
        pass
    wb.save(V2)
    print("formulas applied:", V2)


if __name__ == "__main__":
    main()
