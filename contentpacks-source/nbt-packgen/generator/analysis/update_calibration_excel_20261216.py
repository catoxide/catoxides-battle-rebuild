# -*- coding: utf-8 -*-
"""按 1214 新包（nbt-packgen 的 data/）更新标定 Excel：

- 建筑评级：保留原 588 已标定；新增 173 个新建筑组（状态=尚未标定，tier 留空）；
  20260714 原表里有、1214 新包里没有的 36 个建筑标 Deprecated（保留原 tier）。
- 箱子稀有度：保留原 v2 行（值/手动编辑不改）；不在新包里的旧行状态改 Deprecated
  （revampedvillages 的 structures/ 重复行 + 2 个 jvs 坏 NBT）；把 0714 原表里被删的
  36 个建筑的箱子行补回并标 Deprecated；不在新包里的旧箱子映射补回。
- 实例比对 sheet 追加 D 段统计。

新包结构集合以 `data/<ns>/structure/**/*.nbt` 为准：
  full id   = <ns>:<path without .nbt>        （v2 新命名空间行的粒度）
  group id  = <ns>:<first component>          （原 588 建筑行/建筑评级的粒度；
              直接位于 structure/ 下的扁平文件用去 .nbt 的文件名）
"""
import csv
from collections import Counter, defaultdict
from pathlib import Path

from openpyxl import load_workbook
from openpyxl.styles import Alignment, Font, PatternFill
from openpyxl.worksheet.datavalidation import DataValidation
from openpyxl.formatting.rule import CellIsRule
from openpyxl import Workbook

HERE = Path(__file__).resolve().parent
BASE = HERE.parent                       # generator/
PACK = BASE.parent                       # contentpacks-source/nbt-packgen
DATA = PACK / "data"
V2 = HERE / "BUILDING_CALIBRATION_20261215_v2.xlsx"
OLD_TIER = HERE / "BUILDING_TIER_20260714_original.csv"
OLD_PAIRS = HERE / "BUILDING_CHEST_PAIRS_20260714_original.csv"
REPORT = HERE / "CALIBRATION_ALIGN_20261216.md"

HEADER_FILL = PatternFill("solid", fgColor="4472C4")
HEADER_FONT = Font(bold=True, color="FFFFFF")
GAP_FILL = PatternFill("solid", fgColor="FFF2CC")       # 已审阅-不改
NEW_FILL = PatternFill("solid", fgColor="FCE4EC")       # 尚未标定
DEPRECATED_FILL = PatternFill("solid", fgColor="D9D9D9")  # Deprecated

STATUS_LIST = '"已标定,已审阅-不改,尚未标定,Deprecated"'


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


def load_pack():
    full, groups = set(), set()
    for p in DATA.rglob("*.nbt"):
        parts = p.relative_to(DATA).parts
        if len(parts) < 3 or parts[1] != "structure":
            continue
        ns, rest = parts[0], parts[2:]
        full.add(ns + ":" + "/".join(rest)[:-4])
        groups.add(ns + ":" + (rest[0][:-4] if len(rest) == 1 else rest[0]))
    return full, groups


def main():
    full, groups = load_pack()
    old_tiers = read_csv(OLD_TIER)
    old_pairs = read_csv(OLD_PAIRS)

    wb_in = load_workbook(V2, read_only=True, data_only=True)
    s1_all = [tuple(r) for r in wb_in["建筑评级"].iter_rows(min_row=2, values_only=True) if r and r[0]]
    s2_all = [tuple(r) for r in wb_in["箱子稀有度"].iter_rows(min_row=2, values_only=True) if r and r[0]]
    cmp_rows = [list(r) for r in wb_in["实例比对"].iter_rows(values_only=True)]
    # 去掉上次追加的 D 段，保证重复执行不重复追加
    for i, r in enumerate(cmp_rows):
        if r and isinstance(r[0], str) and r[0].startswith("D. 新包结构对齐"):
            cmp_rows = cmp_rows[:i]
            break
    wb_in.close()
    # 兼容旧版 v2（建筑评级只有 3 列）与重跑（已带状态列）：缺状态按已标定处理
    s1_all = [(r[0], r[1] if len(r) > 1 else None, r[2] if len(r) > 2 else None,
               r[3] if len(r) > 3 and r[3] else "已标定") for r in s1_all]
    s2_all = [tuple(r[:5]) + (None,) * max(0, 5 - len(r)) for r in s2_all]
    old_tier_map_early = {r["building"]: r["normalized_tier"] for r in old_tiers}
    deprecated_groups_early = set(old_tier_map_early) - groups
    # 去掉上次由本脚本补回的 Deprecated 行，保证重复执行结果一致
    s1_base = [r for r in s1_all
               if not (r[3] == "Deprecated" and r[0] in deprecated_groups_early)]
    s2_base = [r for r in s2_all
               if not (r[4] == "Deprecated" and r[0] in deprecated_groups_early)]

    # ---------------- membership ----------------
    def present(b):
        if b in full or b in groups:
            return True
        ns, _, rest = str(b).partition(":")
        if rest.startswith("structure/"):
            cand = ns + ":" + rest[len("structure/"):]
            if cand in full or cand in groups:
                return True
        return False

    # ---------------- sheet 1: 建筑评级 ----------------
    old_names = {r[0] for r in s1_base}
    new_groups = sorted(groups - old_names)
    old_tier_map = old_tier_map_early
    deprecated_groups = sorted(deprecated_groups_early)
    new_group_total = sorted(groups - set(old_tier_map))

    s1_out = []
    for b, orig, norm, st in s1_base:
        s1_out.append((b, orig, norm, st))
    for b in new_groups:
        s1_out.append((b, "", "", "尚未标定"))
    for b in deprecated_groups:
        s1_out.append((b, old_tier_map.get(b, ""), old_tier_map.get(b, ""), "Deprecated"))
    s1_out.sort(key=lambda r: (r[3] == "Deprecated", str(r[0])))

    # ---------------- sheet 2: 箱子稀有度 ----------------
    old_pairs_by_b = defaultdict(list)
    for r in old_pairs:
        old_pairs_by_b[r["building"]].append(r)

    s2_out = []
    deprecated_existing = Counter()
    for b, tier, chest, worth, status in s2_base:
        if present(str(b)):
            s2_out.append((b, tier, chest, worth, status))
        else:
            deprecated_existing[str(b).split(":")[0]] += 1
            s2_out.append((b, tier, chest, worth, "Deprecated"))

    added_deprecated = 0
    for b in deprecated_groups:
        tier = old_tier_map.get(b, "")
        prs = old_pairs_by_b.get(b) or []
        if prs:
            for r in sorted(prs, key=lambda x: x["chest"]):
                s2_out.append((b, tier, r["chest"], r["worth"], "Deprecated"))
                added_deprecated += 1
        else:
            s2_out.append((b, tier, "", "", "Deprecated"))
            added_deprecated += 1

    # ---------------- write workbook ----------------
    wb = Workbook()
    ws1 = wb.active
    ws1.title = "建筑评级"
    ws1.append(["building", "orig_tier", "normalized_tier", "状态"])
    for row in s1_out:
        ws1.append(list(row))
    style_header(ws1, 4)
    for col, w in zip("ABCD", (46, 12, 16, 14)):
        ws1.column_dimensions[col].width = w
    ws1.auto_filter.ref = f"A1:D{ws1.max_row}"
    for i, row in enumerate(s1_out, start=2):
        st = row[3]
        if st == "尚未标定":
            fill = NEW_FILL
        elif st == "Deprecated":
            fill = DEPRECATED_FILL
        else:
            fill = None
        if fill:
            for c in range(1, 5):
                ws1.cell(row=i, column=c).fill = fill
    dv1 = DataValidation(type="list", formula1=STATUS_LIST, allow_blank=True)
    ws1.add_data_validation(dv1)
    dv1.add(f"D2:D{ws1.max_row}")

    ws2 = wb.create_sheet("箱子稀有度")
    ws2.append(["building", "tier", "chest", "worth", "状态"])
    for row in s2_out:
        ws2.append(list(row))
    style_header(ws2, 5)
    for col, w in zip("ABCDE", (46, 10, 60, 12, 14)):
        ws2.column_dimensions[col].width = w
    ws2.auto_filter.ref = f"A1:E{ws2.max_row}"
    dv2 = DataValidation(type="list", formula1=STATUS_LIST, allow_blank=True)
    ws2.add_data_validation(dv2)
    dv2.add(f"E2:E{ws2.max_row}")
    dvw = DataValidation(type="list", formula1='"basic,loot,treasure"', allow_blank=True)
    ws2.add_data_validation(dvw)
    dvw.add(f"D2:D{ws2.max_row}")
    last = ws2.max_row
    for val, color in (("treasure", "FFD966"), ("loot", "BDD7EE"), ("basic", "E2EFDA")):
        ws2.conditional_formatting.add(f"D2:D{last}", CellIsRule(
            operator="equal", formula=[f'"{val}"'], fill=PatternFill("solid", fgColor=color)))
    for i, row in enumerate(s2_out, start=2):
        st = row[4]
        if st == "Deprecated":
            fill = DEPRECATED_FILL
        elif st == "尚未标定":
            fill = NEW_FILL
        elif st == "已审阅-不改":
            fill = GAP_FILL
        else:
            fill = None
        if fill:
            for c in range(1, 6):
                ws2.cell(row=i, column=c).fill = fill

    # ---------------- 实例比对（原样 + 追加 D 段） ----------------
    ws3 = wb.create_sheet("实例比对")
    for r in cmp_rows:
        ws3.append(r)
    # 原表头样式（空一行后 D 段）
    start = ws3.max_row + 2
    ws3.cell(row=start, column=1, value="D. 新包结构对齐（2026-12-16，nbt-packgen 1214 data/）")
    ws3.cell(row=start, column=1).font = Font(bold=True)
    lines = [
        ("新包结构 NBT 文件数", len(full)),
        ("新包建筑组数（顶层分组）", len(groups)),
        ("建筑评级：已标定 / 尚未标定 / Deprecated", f"{sum(1 for r in s1_out if r[3]=='已标定')} / {sum(1 for r in s1_out if r[3]=='尚未标定')} / {len(deprecated_groups)}"),
        ("新包新增建筑组（不在 20260714 原评级表）", len(new_group_total)),
        ("不在新包的旧建筑组（已标 Deprecated）", len(deprecated_groups)),
        ("箱子稀有度：原有行 / 状态改 Deprecated 的旧行 / 补回的 Deprecated 行", f"{len(s2_base)} / {sum(deprecated_existing.values())} / {added_deprecated}"),
        ("箱子稀有度：总行数 / Deprecated 行", f"{len(s2_out)} / {sum(1 for r in s2_out if r[4] == 'Deprecated')}"),
    ]
    for i, (k, v) in enumerate(lines, start=start + 1):
        ws3.cell(row=i, column=1, value=k)
        ws3.cell(row=i, column=2, value=v)

    wb.save(V2)

    # ---------------- report ----------------
    new_ns = Counter(b.split(":")[0] for b in new_group_total)
    dep_ns = Counter(b.split(":")[0] for b in deprecated_groups)
    rep = ["# 标定表与 1214 新包结构对齐（2026-12-16）", ""]
    rep.append(f"- 新包结构（`data/*/structure/**.nbt`）：**{len(full)}** 个 NBT，**{len(groups)}** 个建筑组。")
    rep.append(f"- 旧 20260714 包：5805 个 NBT，624 个建筑组（来自 20260714/temp/packgen-out-20261215）；新/旧 NBT 差：新增 680（全是 9 个新命名空间），移除 659。")
    rep.append(f"- 建筑评级：已标定 {sum(1 for r in s1_out if r[3]=='已标定')} 行；新增建筑组 {len(new_group_total)} 个「尚未标定」（tier 留空）；旧表不在新包的 {len(deprecated_groups)} 个建筑组标「Deprecated」（保留原 tier）。")
    rep.append(f"- 箱子稀有度：基础 {len(s2_base)} 行保留并保留原值与状态；其中不在新包的 {sum(deprecated_existing.values())} 行改「Deprecated」"
               f"（{dict(deprecated_existing)}）；补回旧表被删建筑的箱子/空行 {added_deprecated} 行（均「Deprecated」）。总行数 {len(s2_out)}，其中 Deprecated {sum(1 for r in s2_out if r[4]=='Deprecated')} 行。")
    rep.append("")
    rep.append("## 新增建筑组（尚未标定，按命名空间）")
    rep.append("")
    rep.append("| 命名空间 | 数量 |")
    rep.append("|---|---|")
    for ns, n in sorted(new_ns.items()):
        rep.append(f"| {ns} | {n} |")
    rep.append("")
    rep.append("## Deprecated 旧建筑组（不在 1214 新包）")
    rep.append("")
    rep.append("| 命名空间 | 数量 |")
    rep.append("|---|---|")
    for ns, n in sorted(dep_ns.items()):
        rep.append(f"| {ns} | {n} |")
    rep.append("")
    rep.append("## 说明")
    rep.append("- 建筑组粒度 = `data/<ns>/structure/<first>`（扁平文件取去扩展名文件名）；新命名空间在 v2 中按 NBT 结构 id 粒度（`ns:path`，去 `structure/` 前缀）列在箱子稀有度。")
    rep.append("- 20260714 与 1214 的 NBT 级差异：新增 680 = revampedvillages 217 / terralith 173 / grim_kingdoms 142 / legendary_monsters 72 / jvs 41 / shellbound_for_airship 19 / catoxidesbattlerebuild 9 / hostile_skies 6 / let_it_walk 1；移除 659（biomeswevegone 576 / eternalnether 30 / joshie 30 / dungeons_arise_seven_seas 11 / ohthetreesyoullgrow 6 / touhou_little_maid 5 / irisveil 1）。")
    rep.append("- 本脚本只改标定 Excel（`BUILDING_CALIBRATION_20261215_v2.xlsx`）；生成器的 `inputs/building_tier.csv` 未动（新建筑组 tier 待标定后再生效）。")
    REPORT.write_text("\n".join(rep) + "\n", encoding="utf-8")

    print("sheet1 rows", len(s1_out), "new", len(new_groups), "deprecated", len(deprecated_groups))
    print("sheet2 rows", len(s2_out), "old relabeled", sum(deprecated_existing.values()), "added deprecated", added_deprecated)
    print("sheet2 status", Counter(r[4] for r in s2_out))
    print("report", REPORT)


if __name__ == "__main__":
    main()
