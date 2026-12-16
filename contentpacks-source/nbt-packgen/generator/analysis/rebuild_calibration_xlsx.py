# -*- coding: utf-8 -*-
"""重建 BUILDING_CALIBRATION_20261215.xlsx：
  工作表1「建筑评级」不变；
  工作表2「箱子稀有度」加「状态」列，并遍历 20261214 新增 mod 的结构 NBT，
  把其中的 LootTable 引用加进来：
    状态口径：
      已标定        —— 原标定表里的行（worth 已按 v8.2 填）
      已审阅-不改   —— 原标定表里无箱子映射的建筑（之前的「不改」= 审阅过的决定）
      尚未标定      —— 新增 mod 的结构（从未被审阅过）
  遍历范围 = 20261214 相对 20260714 新增、且带结构 NBT 的 9 个命名空间
  （来自 INSTANCE_COMPARE_20261214.md 的 B 段，2026-12-15 比对）。
"""
import csv
import io
import sys
import zipfile
from collections import defaultdict
from pathlib import Path

from openpyxl import Workbook
from openpyxl.styles import Alignment, Font, PatternFill
from openpyxl.worksheet.datavalidation import DataValidation
from openpyxl.formatting.rule import CellIsRule

HERE = Path(__file__).resolve().parent
BASE = HERE.parent
sys.path.insert(0, str(BASE))
from nbtgen import nbtio  # noqa: E402

MODS_214 = Path(r"D:\喵喵\PCL\.minecraft\versions\20261214\mods")
TIER_CSV = HERE / "BUILDING_TIER_pruned_20261215.csv"
PAIRS_CSV = HERE / "BUILDING_CHEST_PAIRS_pruned_20261215.csv"
OUT = HERE / "BUILDING_CALIBRATION_20261215_v2.xlsx"
SUMMARY = HERE / "NEWMOD_TRAVERSAL_20261215.md"

# 新增且带结构 NBT 的命名空间（2026-12-15 实例比对 B 段）
NEW_NS = [
    "revampedvillages", "terralith", "grim_kingdoms", "legendary_monsters",
    "jvs", "shellbound_for_airship", "catoxidesbattlerebuild",
    "hostile_skies", "let_it_walk",
]

HEADER_FILL = PatternFill("solid", fgColor="4472C4")
HEADER_FONT = Font(bold=True, color="FFFFFF")
GAP_FILL = PatternFill("solid", fgColor="FFF2CC")      # 已审阅-不改
NEW_FILL = PatternFill("solid", fgColor="FCE4EC")      # 尚未标定


def read_csv(path):
    with path.open(encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f))


def style_header(ws, ncols):
    for c in range(1, ncols + 1):
        cell = ws.cell(row=1, column=c)
        cell.fill = HEADER_FILL
        cell.font = HEADER_FONT
        cell.alignment = Alignment(horizontal="center", vertical="center")
    ws.freeze_panes = "A2"


def collect_new_mod_nbt():
    """{ns: [(building_id, [loot_table,...] 或 None=解析失败)]}；每 jar 只开一次。"""
    result = defaultdict(list)
    failures = []
    for jar in sorted(MODS_214.glob("*.jar")):
        try:
            with zipfile.ZipFile(jar) as zf:
                targets = []
                for name in zf.namelist():
                    if not name.startswith("data/") or not name.endswith(".nbt"):
                        continue
                    parts = name.split("/", 2)
                    if len(parts) >= 2 and parts[1] in NEW_NS:
                        targets.append((parts[1], name))
                if not targets:
                    continue
                for ns, entry in targets:
                    rel = entry[len(f"data/{ns}/"):]
                    building = f"{ns}:{rel[:-4]}"  # 去 .nbt
                    try:
                        nf = nbtio.load_bytes(zf.read(entry))
                        tables = []
                        seen = set()
                        for comp in nbtio.walk_compounds(nf):
                            tag = comp.get("LootTable")
                            if tag is not None and hasattr(tag, "value") and str(tag.value):
                                v = str(tag.value)
                                if v not in seen:
                                    seen.add(v)
                                    tables.append(v)
                        result[ns].append((building, tables))
                    except Exception as e:  # 解析失败也占一行，Excel 里可见
                        failures.append((building, str(e)[:120], entry))
                        result[ns].append((building, None))
        except zipfile.BadZipFile:
            continue
    return result, failures


def main():
    tiers = read_csv(TIER_CSV)
    pairs = read_csv(PAIRS_CSV)
    normalized = {r["building"]: r["normalized_tier"] for r in tiers}

    new_data, failures = collect_new_mod_nbt()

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
    ws2.append(["building", "tier", "chest", "worth", "状态"])
    gap_rows, new_rows = [], []

    pairs_by_building = defaultdict(list)
    for r in pairs:
        pairs_by_building[r["building"]].append(r)

    # 原表行：已标定 / 已审阅-不改
    for b in sorted(set(r["building"] for r in pairs) | set(normalized)):
        tier = normalized.get(b, "")
        prs = pairs_by_building.get(b)
        if prs:
            for r in sorted(prs, key=lambda x: x["chest"]):
                ws2.append([b, tier, r["chest"], r["worth"], "已标定"])
        else:
            gap_rows.append(ws2.max_row + 1)
            ws2.append([b, tier, "", "", "已审阅-不改"])

    # 新增 mod 行：尚未标定
    for ns in NEW_NS:
        for building, tables in sorted(new_data.get(ns, []), key=lambda x: x[0]):
            if tables is None:
                new_rows.append(ws2.max_row + 1)
                ws2.append([building, "", "(解析失败)", "", "尚未标定"])
            elif tables:
                for t in sorted(tables):
                    new_rows.append(ws2.max_row + 1)
                    ws2.append([building, "", t, "", "尚未标定"])
            else:
                new_rows.append(ws2.max_row + 1)
                ws2.append([building, "", "", "", "尚未标定"])

    style_header(ws2, 5)
    for col, w in zip("ABCDE", (46, 10, 60, 12, 14)):
        ws2.column_dimensions[col].width = w
    ws2.auto_filter.ref = f"A1:E{ws2.max_row}"

    dv = DataValidation(type="list", formula1='"basic,loot,treasure"', allow_blank=True)
    ws2.add_data_validation(dv)
    dv.add(f"D2:D{ws2.max_row}")
    last = ws2.max_row
    for val, color in (("treasure", "FFD966"), ("loot", "BDD7EE"), ("basic", "E2EFDA")):
        ws2.conditional_formatting.add(f"D2:D{last}", CellIsRule(
            operator="equal", formula=[f'"{val}"'], fill=PatternFill("solid", fgColor=color)))
    for row in gap_rows:
        for c in range(1, 6):
            ws2.cell(row=row, column=c).fill = GAP_FILL
    for row in new_rows:
        for c in range(1, 6):
            ws2.cell(row=row, column=c).fill = NEW_FILL

    wb.save(OUT)

    # ---------- 遍历汇总 ----------
    lines = ["# 新增 mod 结构遍历（20261214，2026-12-15）", ""]
    lines.append("> 目的：把新增 mod 结构里的 LootTable 引用加进「箱子稀有度」表，状态=尚未标定。")
    lines.append("")
    lines.append("| 命名空间 | 结构文件数 | 含 LootTable 的文件 | LootTable 引用处数 | 唯一定位数 |")
    lines.append("|---|---|---|---|---|")
    tot_files = tot_with = tot_refs = 0
    all_tables = set()
    for ns in NEW_NS:
        items = new_data.get(ns, [])
        files = len(items)
        with_t = sum(1 for _, t in items if t)
        refs = sum(len(t) for _, t in items if t)
        tabs = {x for _, t in items if t for x in t}
        all_tables |= tabs
        tot_files += files
        tot_with += with_t
        tot_refs += refs
        lines.append(f"| {ns} | {files} | {with_t} | {refs} | {len(tabs)} |")
    lines.append(f"| **合计** | {tot_files} | {tot_with} | {tot_refs} | {len(all_tables)} |")
    if failures:
        lines.append("")
        lines.append(f"## 解析失败（{len(failures)} 个）")
        for b, err, entry in failures:
            lines.append(f"- {b}: {err}")
    SUMMARY.write_text("\n".join(lines), encoding="utf-8")

    print(f"工作表2 总行数: {last - 1}（原表 {last - 1 - len(new_rows)} + 新增 {len(new_rows)}）")
    print(f"遍历: {tot_files} 个结构文件, {tot_with} 个含 LootTable, {tot_refs} 处引用, {len(all_tables)} 个唯一定位")
    if failures:
        print(f"解析失败 {len(failures)} 个（见 {SUMMARY.name}）")
    print(f"输出: {OUT.name} / {SUMMARY.name}")


if __name__ == "__main__":
    main()