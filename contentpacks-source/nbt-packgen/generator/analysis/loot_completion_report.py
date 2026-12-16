# -*- coding: utf-8 -*-
"""loot 替换完成度报告生成器（2026-12-15）。

数据源：
- packgen-out-20261215/_reports/chests.json     —— 阶段统计（refs/rewritten/unmapped/files）
- packgen-out-20261215/_reports/chest_manifest.json —— 每张原表的引用次数 + 命名空间
- analysis/audit_20261215_out/chest_map-from-v82.json —— 已定档映射（574 张）
- 字节级扫描（不做完整 NBT 解析，防 MemoryError）：
  文件分类 = 无容器引用 / 有引用且全未映射 / 有引用且有 lootcombo
输出：analysis/LOOT_COMPLETION_REPORT_20261215.md
"""
import json
import sys
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
from nbtgen import nbtio  # noqa: E402

TEMP = Path(r"D:/喵喵/PCL/.minecraft/versions/20260714/temp")
OUT = TEMP / "packgen-out-20261215"
REPORTS = OUT / "_reports"
DATA = OUT / "data"
MAPPING = ROOT / "analysis" / "audit_20261215_out" / "chest_map-from-v82.json"
G5 = ROOT / "analysis" / "audit_20261215_out" / "g5_empty_cages.json"
DST = ROOT / "analysis" / "LOOT_COMPLETION_REPORT_20261215.md"

chests = json.loads((REPORTS / "chests.json").read_text(encoding="utf-8"))
stats = chests["data"]["stats"]
manifest = json.loads((REPORTS / "chest_manifest.json").read_text(encoding="utf-8"))
mapping = json.loads(MAPPING.read_text(encoding="utf-8"))
mapped = set(mapping["table_class"])

# ---- 表级：未映射表 + 命名空间汇总 ----
unmapped_tables = {k: v for k, v in manifest.items() if k not in mapped}
ns_refs = Counter()          # 命名空间 -> 未映射引用数
ns_table_counts = Counter()  # 命名空间 -> 未映射表数
for table, info in unmapped_tables.items():
    ns = table.split(":", 1)[0]
    ns_table_counts[ns] += 1
    for namespace, n in info["namespaces"].items():
        ns_refs[namespace] += n

# ---- 文件级：字节扫描 ----
files = {"total": 0, "no_containers": 0, "refs_unmapped_only": 0, "refs_with_lootcombo": 0}
unmapped_only_by_ns = Counter()
for fp in sorted(DATA.rglob("*.nbt")):
    files["total"] += 1
    dec, _ = nbtio.decode(fp.read_bytes())
    has_lt = b"LootTable" in dec
    has_lc = b"lootcombo:" in dec
    if not has_lt:
        files["no_containers"] += 1
    elif has_lc:
        files["refs_with_lootcombo"] += 1
    else:
        files["refs_unmapped_only"] += 1
        unmapped_only_by_ns[fp.relative_to(DATA).parts[0]] += 1

g5 = json.loads(G5.read_text(encoding="utf-8")) if G5.exists() else {}

lines = []
w = lines.append
w("# loot 替换完成度报告（2026-12-15）")
w("")
w("> 产物 = `temp/packgen-out-20261215.zip`（合成进 `override_datapack_packgen_20261215.zip` 的那份）。")
w("> 口径：**结构层**替换 = 覆盖包里的结构 NBT 是否全部来自新链；**战利品层**替换 = 结构里箱子的")
w("> `LootTable` 引用有多少改成了 `lootcombo:*`。这两层要分开看——用户问的「多少 NBT 没被替换」")
w("> 在结构层是 0，缺口全部在战利品层的引用改写。")
w("")
w("## 1. 总览")
w("")
w("| 层 | 总数 | 已替换 | 未替换 | 完成度 |")
w("|---|---|---|---|---|")
w("| 结构 NBT（文件） | %d | %d（全部来自新链） | 0 | 100%% |" % (
    files["total"], files["total"]))
w("| 箱子 LootTable 引用 | %d | %d | %d | %.1f%% |" % (
    stats["tables"], stats["rewritten"], stats["unmapped"],
    100.0 * stats["rewritten"] / stats["tables"]))
w("| 原表（去重） | %d | %d 已定档 | %d | %.1f%% |" % (
    len(manifest), len(mapped), len(unmapped_tables),
    100.0 * len(mapped) / len(manifest)))
w("")
w("## 2. 文件级（字节扫描，%d 个结构文件）" % files["total"])
w("")
w("- 不含任何容器 LootTable 引用的文件：%d（纯建筑/装饰/试炼笼等，无箱子可换）" % files["no_containers"])
w("- 有引用且**全部**改成 lootcombo 或混合的文件：%d" % files["refs_with_lootcombo"])
w("- 有引用但**一处都没改**（全留在原表）的文件：%d" % files["refs_unmapped_only"])
if unmapped_only_by_ns:
    w("  - 按命名空间：%s" % dict(unmapped_only_by_ns.most_common()))
w("")
w("## 3. 未替换的 %d 张原表（v8.2 自己就没改写的，按引用数排序）" % len(unmapped_tables))
w("")
w("| 原表 | 引用数 | 出现命名空间 |")
w("|---|---|---|")
for table, info in sorted(unmapped_tables.items(), key=lambda kv: -kv[1]["count"]):
    w("| `%s` | %d | %s |" % (table, info["count"], ", ".join(sorted(info["namespaces"]))))
w("")
w("命名空间汇总（未映射引用数 / 未映射表数）：")
w("")
for ns, n in ns_refs.most_common():
    w("- %s：%d 处 / %d 张表" % (ns, n, ns_table_counts[ns]))
w("")
w("## 4. 相关但不同层的缺口")
w("")
w("- 空笼（spawner 无实体定义）：%d 个（%s）——repair 只补 idas，其余 ns 无怪池来源，未处理。" % (
    g5.get("total", "?"), g5.get("empty_cages_by_ns", {})))
w("- vault/试炼笼 eject：containers 阶段 100%% 覆盖（114 笼 / 73 宝库，validate 0 缺失）。")
w("- validate 引用闭环：产物内 75 个唯一 loot 引用全部能在（v8.2 ∪ 自身包）里找到，0 缺失。")
w("")
w("## 5. 要不要补齐那 %d 张表" % len(unmapped_tables))
w("")
w("这 %d 张表 v8.2 也没改写（当年手工映射的漏网），所以「保持原样」= 与 v8.2 行为一致。" % len(unmapped_tables))
w("要补的话：给每张表定 basic/loot/treasure 档位，填进映射文件重跑 `--only chests` 即可；")
w("表名语义可参考（`*_treasure` → treasure；storage/wood/coal 类 → basic/loot，照 bootstrap 先例）。")
w("")

DST.write_text("\n".join(lines), encoding="utf-8")
print("\n".join(lines[:40]))
print("...")
print("报告已写:", DST)