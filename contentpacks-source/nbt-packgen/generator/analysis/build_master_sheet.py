# -*- coding: utf-8 -*-
"""build_master_sheet.py - 在标定 Excel（BUILDING_CALIBRATION_20261215_v2.xlsx）里生成/刷新「总集」sheet。

总集 = 建筑-等级 × 箱子原掉落表-新掉落表引用 的一张总表（用户 2026-12-16 拍板：要总集）。
每行 = 箱子稀有度 sheet 的一行（原样保留全部 3501 行），追加解析列；
建筑评级 sheet 里没有任何箱子行的建筑（当前 = 173 个尚未标定新组）补一行「无箱子表」。

解析口径：
- tier        ：优先取建筑评级 sheet 的 normalized_tier（建筑等级权威）；建筑不在评级表时退回箱子行自带 tier。
- theme       ：chest_map.json 的 namespace_theme[箱子ns]，缺省 default_theme。
- 新掉落表    ：仅当 tier、class 都齐且原表在 chest_map.table_class 里时解析为
                target_pattern = lootcombo:chests/{theme}_x_t{tier}_{class}。
                tier 与生成链同口径（tiers.tier_num）：T3 → 3、「无评级」→ 0（lootcombo 有 t0 表）。
- 解析状态    ：三态（2026-12-17 用户定义）= tier0（无评级→t0 表）/ 不更改（已审阅-不改，
                保持原表）/ 未鉴定（尚未标定，含缺 tier / 缺 class / 无箱子表）；
                另有 可解析（T1-T5→tN 表）与问题标记 Deprecated / class不一致 / 未映射表 / 解析失败。
                「未映射表」即生成链 chests 阶段 unmapped 的表源（A3 统计的上游）。
- 建筑评级    ：该行 building 在建筑评级 sheet 的状态（不在 = 「-」）。

注意：本 sheet 是派生快照——改了建筑评级/箱子稀有度/chest_map.json 后重跑本脚本刷新。
只动「总集」一个 sheet（存在则先删除重建），其余 sheet 原样保留。

用法：
  D:\\AI\\miniconda\\python.exe analysis/build_master_sheet.py
"""
import json
import re
import sys
from pathlib import Path

from openpyxl import load_workbook
from openpyxl.styles import Alignment, Font, PatternFill

try:
    sys.stdout.reconfigure(encoding="utf-8")
except Exception:
    pass

HERE = Path(__file__).resolve().parent
BASE = HERE.parent                                    # generator/
V2 = HERE / "BUILDING_CALIBRATION_20261215_v2.xlsx"
CHEST_MAP = BASE / "inputs" / "chest_map.json"
MASTER = "总集"

HEADER_FILL = PatternFill("solid", fgColor="4472C4")
HEADER_FONT = Font(bold=True, color="FFFFFF")
OK_FILL = PatternFill("solid", fgColor="C6EFCE")        # 可解析
GAP_FILL = PatternFill("solid", fgColor="FFF2CC")       # 待补（缺tier/缺class/未映射/不一致）
DEAD_FILL = PatternFill("solid", fgColor="D9D9D9")      # Deprecated / 已审阅-不改 / 无箱子表

HEADERS = ["building", "tier", "原掉落表", "class", "theme",
           "新掉落表", "解析状态", "箱子行状态", "建筑评级"]
WIDTHS = [58, 8, 46, 10, 8, 46, 24, 12, 10]


def main():
    cm = json.loads(CHEST_MAP.read_text(encoding="utf-8"))
    table_class = cm.get("table_class", {})
    ns_theme = cm.get("namespace_theme", {})
    default_theme = cm.get("default_theme", "normal")
    pattern = cm.get("target_pattern", "lootcombo:chests/{theme}_x_t{tier}_{class}")

    wb = load_workbook(V2)  # 保留公式/样式/数据验证
    ws1 = wb["建筑评级"]
    ws2 = wb["箱子稀有度"]

    # 建筑评级：building -> (normalized_tier, 状态)
    tier_of = {}
    for r in ws1.iter_rows(min_row=2, values_only=True):
        if r[0]:
            tier_of[str(r[0])] = (r[2], r[3])

    seen_buildings = set()
    rows = []  # (building, tier, chest, worth, status2, status1)
    n_chest_rows = 0
    for r in ws2.iter_rows(min_row=2, values_only=True):
        b, tier, chest, worth, status = (list(r) + [None] * 5)[:5]
        if not b:
            continue
        b = str(b)
        seen_buildings.add(b)
        n_chest_rows += 1
        t = tier_of.get(b, (None, None))
        eff_tier = t[0] if t[0] else tier
        rows.append([b, eff_tier, chest, worth, status, t[1] if t else None])
    # 建筑评级里没有任何箱子行的建筑 → 补一行
    n_added = 0
    for b, (t, s1) in tier_of.items():
        if b not in seen_buildings:
            n_added += 1
            rows.append([b, t, None, None, None, s1])

    # 解析
    out = []
    conflict = 0
    for b, tier, chest, worth, status, s1 in rows:
        ns = str(chest).split(":", 1)[0] if chest else ""
        theme = ns_theme.get(ns, default_theme) if chest else ""
        # 状态词汇（2026-12-17 用户定义三态）：tier0（无评级→t0 表）/ 不更改（已审阅-不改，
        # 保持原表）/ 未鉴定（尚未标定，含缺 tier / 缺 class）。可解析 = T1-T5 → tN 表。
        # Deprecated / class不一致 / 未映射表 / 解析失败 保留为问题标记。
        if status == "Deprecated":
            state, new_table = "Deprecated", ""
        elif status == "已审阅-不改":
            state, new_table = "不更改", ""
        elif not chest:
            state, new_table = "未鉴定", ""
        elif chest == "(解析失败)":
            state, new_table = "解析失败", ""
        elif not tier:
            state, new_table = "未鉴定", ""
        else:
            # 与生成链同口径解析 tier：chests.py:101 用 tiers.tier_num()（tiers.py:77）
            # 把 T3 → 3、「无评级」→ 0，再填 target_pattern；lootcombo 确有 t0 表。
            ts = str(tier)
            m = re.match(r"T([0-6])$", ts)
            tier_n = m.group(1) if m else ("0" if ts == "无评级" else None)
            if tier_n is None:
                state, new_table = "tier无法解析(%s)" % ts, ""
            elif not worth:
                state, new_table = "未鉴定", ""
            elif chest not in table_class:
                state, new_table = "未映射表(chest_map缺)", ""
            else:
                cls = table_class[chest]
                new_table = pattern.format(**{"theme": theme, "tier": tier_n, "class": cls})
                if cls != worth:
                    state = "class不一致(chest_map=%s)" % cls
                    conflict += 1
                else:
                    state = "tier0" if tier_n == "0" else "可解析"
        out.append([b, tier, chest or "", worth or "", theme, new_table, state,
                    status or "", s1 or "-"])

    # 重建「总集」sheet（幂等）
    if MASTER in wb.sheetnames:
        del wb[MASTER]
    ws = wb.create_sheet(MASTER, 0)
    ws.append(HEADERS)
    for c in range(1, len(HEADERS) + 1):
        cell = ws.cell(row=1, column=c)
        cell.fill = HEADER_FILL
        cell.font = HEADER_FONT
        cell.alignment = Alignment(horizontal="center", vertical="center")
        ws.column_dimensions[cell.column_letter].width = WIDTHS[c - 1]
    for row in out:
        ws.append(row)
        state_cell = ws.cell(row=ws.max_row, column=7)
        state = row[6]
        if state in ("可解析", "tier0"):
            state_cell.fill = OK_FILL
        elif state in ("Deprecated", "不更改"):
            state_cell.fill = DEAD_FILL
        else:
            state_cell.fill = GAP_FILL
    ws.freeze_panes = "A2"
    ws.auto_filter.ref = "A1:%s%d" % (chr(64 + len(HEADERS)), ws.max_row)

    wb.save(V2)

    # 摘要
    from collections import Counter
    cnt = Counter(r[6] for r in out)
    print("总集行数: %d（箱子行 %d + 补行 %d）" % (len(out), n_chest_rows, n_added))
    for k, v in cnt.most_common():
        print("  %-28s %d" % (k, v))
    print("class 与 chest_map 不一致: %d" % conflict)
    print("已写回: %s (sheet「%s」)" % (V2, MASTER))


if __name__ == "__main__":
    main()