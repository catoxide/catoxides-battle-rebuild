# -*- coding: utf-8 -*-
"""给 BUILDING_CHEST_PAIRS 填齐 worth（稀有度档 basic/loot/treasure）。

来源优先级（worth_source 列注明）：
  v82      —— chest 表在 chest_map-from-v82.json 的 table_class 里（流水线实际用的权威档）
  name     —— 无映射但表名含 treasure → treasure
  rule     —— 无映射但 treasure_rule_result.csv 有记录：是宝藏室箱子=是 → treasure；
              替代规则命中=是 → loot；否则 → basic
  unknown  —— 无任何信号，留空（多为 minecraft:chests/tier_N 之类的无效引用 / 未定档表）

原 worth 列的 7 行手工值保留在 worth_orig 列（与 v8.2 冲突时以 v8.2 为准）。
输出覆盖原裁剪版文件（列：building,chest,worth,worth_source,worth_orig,error,chest_ns_status）。
"""
import csv
import json
from pathlib import Path

BASE = Path(__file__).resolve().parent.parent
TEMP = Path(r"D:\喵喵\PCL\.minecraft\versions\20260714\temp")
PAIRS = Path(__file__).resolve().parent / "BUILDING_CHEST_PAIRS_pruned_20261215.csv"
M82 = BASE / "analysis" / "audit_20261215_out" / "chest_map-from-v82.json"


def main():
    m82 = json.loads(M82.read_text(encoding="utf-8"))["table_class"]

    # treasure_rule_result: (建筑短名, loot_table) -> (是宝藏室箱子, 替代规则命中)
    rules = {}
    rule_path = TEMP / "treasure_rule_result.csv"
    if rule_path.exists():
        for r in csv.DictReader(rule_path.open(encoding="utf-8-sig", newline="")):
            b = r.get("建筑", "").strip()
            t = r.get("loot_table", "").strip()
            if b and t:
                rules[(b, t)] = (r.get("是宝藏室箱子", "").strip(), r.get("替代规则命中", "").strip())

    rows = list(csv.DictReader(PAIRS.open(encoding="utf-8-sig", newline="")))
    src_count = {}
    unknown_tables = set()
    for r in rows:
        chest = r["chest"].strip()
        orig = r.get("worth", "").strip()
        r["worth_orig"] = orig
        if chest in m82:
            r["worth"] = m82[chest]
            r["worth_source"] = "v82"
        elif "treasure" in chest.lower():
            r["worth"] = "treasure"
            r["worth_source"] = "name"
        else:
            short = r["building"].split(":", 1)[1] if ":" in r["building"] else r["building"]
            hit = rules.get((short, chest))
            if hit is not None:
                treasure_flag, alt_flag = hit
                if treasure_flag == "是":
                    r["worth"], r["worth_source"] = "treasure", "rule"
                elif alt_flag == "是":
                    r["worth"], r["worth_source"] = "loot", "rule"
                else:
                    r["worth"], r["worth_source"] = "basic", "rule"
            else:
                r["worth"], r["worth_source"] = "", "unknown"
                unknown_tables.add(chest)
        src_count[r["worth_source"]] = src_count.get(r["worth_source"], 0) + 1

    fields = ["building", "chest", "worth", "worth_source", "worth_orig", "error", "chest_ns_status"]
    with PAIRS.open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.DictWriter(f, fieldnames=fields, extrasaction="ignore")
        w.writeheader()
        w.writerows(rows)

    print(f"总 {len(rows)} 行；来源分布: {src_count}")
    print(f"unknown 表（{len(unknown_tables)} 张）:")
    for t in sorted(unknown_tables):
        print(f"  {t}")


if __name__ == "__main__":
    main()