# -*- coding: utf-8 -*-
"""coverage_audit.py - 整合包整合统计：谁该被改而没被改 / 谁不该被改而被改了。

纯开发端脚本：不进 run.py 阶段链、不进 jar（generator/** 已被 build.gradle 排除）。
三方交叉：实例 mods（「应该改什么」的权威）× 内容包 data/（「实际改了什么」）
× 运行时 client.out（「抛出了什么 error」）。

统计口径（2026-12-16 用户定义）：
  A. 应该被修改而没有
     A1 实例 mods 里存在、但内容包 data/ 没有的结构模板
        （拆「extract 已记录的 unparseable_skipped 已知不可解析」与「意外缺失」两栏）；
     A2 掉落表物品 error —— 从运行时 client.out 解析：
        - ContentPackLoot ERROR：宿主 LootTableItemSanitizer（在 MC 解析 loot table 之前）
          把内容包表里引用未注册物品的条目清掉时抛出，每表一条；
        - Couldn't parse element ... loot_table：mod 自带表（不在 ContentPack 包装范围，
          sanitizer 不管），整张表解析失败被丢弃；
     A3 箱子引用未改写（chests.json 的 stats.unmapped）。
  B. 不应该被修改而被修改了
     B1 内容包里有、但实例 mods 里不存在对应 jar 的结构命名空间（残留的其他包/mod 的结构）；
     B2 内容包里的单个结构文件在实例 mods 里找不到对应模板。

边界：
  - 「物品是否存在」的权威 = 运行时 BuiltInRegistries.ITEM（只有游戏跑起来才有）。
    离线没有 registry oracle，所以 A2 以 client.out（sanitizer 自己的输出）为证据；
    不给 --client-out 时 A2 标「无运行时证据」。
  - sanitizer 的 ERROR 日志预览截断在 6 项（...(+N)），「缺失物品去重清单」来自预览，
    天然不全，只做统计参考；完整清单要看表 JSON 本身。
  - 结构模板口径与 extract 阶段完全一致：data/<ns>/structure(s)/**/*.nbt、
    排除 exclude_namespaces、structures/ 统一为 structure/。
  - 只读：不修改实例、包、日志的任何文件。

用法：
  cd contentpacks-source/nbt-packgen/generator
  D:\\AI\\miniconda\\python.exe analysis/coverage_audit.py -c configs/20261214.json \
      [--client-out <client.out 路径>] [--out <输出目录>]
"""
import argparse
import json
import re
import zipfile
from collections import Counter
from datetime import datetime
from pathlib import Path

# ---------------------------------------------------------------- 参数

ap = argparse.ArgumentParser(description="nbt-packgen 整合包整合统计")
ap.add_argument("-c", "--config", required=True, help="生成器配置（configs/20261214.json）")
ap.add_argument("--client-out", default=None,
                help="运行时 client.out（证据目录），用于解析 ContentPackLoot / Couldn't parse 行")
ap.add_argument("--out", default=None, help="输出目录（默认 analysis/coverage_audit_out/）")
args = ap.parse_args()

cfg_path = Path(args.config).resolve()
cfg_dir = cfg_path.parent
cfg = json.loads(cfg_path.read_text(encoding="utf-8"))


def _resolve(p):
    p = Path(p)
    return p if p.is_absolute() else (cfg_dir / p).resolve()


mods_dir = _resolve(cfg["mods_dir"])
pack_root = _resolve(cfg["output"])
reports_dir = _resolve(cfg.get("reports_dir", "../reports"))
exclude_ns = set(cfg.get("exclude_namespaces", ["minecraft"]))
out_dir = Path(args.out).resolve() if args.out else (Path(__file__).parent / "coverage_audit_out").resolve()
out_dir.mkdir(parents=True, exist_ok=True)

if not mods_dir.is_dir():
    raise SystemExit("mods 目录不存在: %s" % mods_dir)
data_dir = pack_root / "data"
if not data_dir.is_dir():
    raise SystemExit("内容包 data/ 不存在: %s" % data_dir)

# ---------------------------------------------------------------- A1/B：结构模板两侧盘点


def jar_template_keys(jar_path):
    """与 extract._iter_jar_entries 同口径：返回 [(key, rank, jar_name)]。"""
    out = []
    with zipfile.ZipFile(jar_path) as z:
        for info in z.infolist():
            name = info.filename.replace("\\", "/")
            if not name.endswith(".nbt"):
                continue
            parts = name.split("/")
            if len(parts) < 4 or parts[0] != "data" or parts[2] not in ("structure", "structures"):
                continue
            if parts[1] in exclude_ns:
                continue
            rank = 2 if parts[2] == "structure" else 1
            out.append(((parts[1], "structure/" + "/".join(parts[3:])), rank, jar_path.name))
    return out


instance = {}  # key -> (rank, jar_name)；rank 高者优先，同 rank 先到先得（与 extract 一致）
bad_jars = []
for jar in sorted(mods_dir.glob("*.jar")):
    try:
        for key, rank, jar_name in jar_template_keys(jar):
            prev = instance.get(key)
            if prev is None or rank > prev[0]:
                instance[key] = (rank, jar_name)
    except zipfile.BadZipFile:
        bad_jars.append(jar.name)

pack = {}  # key -> data/ 下相对路径
for p in sorted(data_dir.rglob("*.nbt")):
    rel = p.relative_to(data_dir).as_posix().split("/")
    if len(rel) >= 3 and rel[1] == "structure":
        pack[(rel[0], "structure/" + "/".join(rel[2:]))] = "/".join(rel)

instance_keys = set(instance)
pack_keys = set(pack)
missing_keys = instance_keys - pack_keys   # 该改没改
extra_keys = pack_keys - instance_keys     # 不该改却改了（文件级）

# extract 已知不可解析（unparseable_skipped 形如 "jvs:structure/stonehenge.nbt (invalid NBT: ...)"）
known_unparseable = set()
extract_report = {}
extract_json = reports_dir / "extract.json"
if extract_json.is_file():
    extract_report = json.loads(extract_json.read_text(encoding="utf-8"))
    for item in (extract_report.get("data", {}).get("unparseable_skipped") or []):
        m = re.match(r"^([^:]+):(structure/.+?\.nbt)\s*\(", item)
        if m:
            known_unparseable.add((m.group(1), m.group(2)))

missing_known = sorted(k for k in missing_keys if k in known_unparseable)
missing_unexpected = sorted(k for k in missing_keys if k not in known_unparseable)

# B：命名空间级残留
instance_ns = Counter(k[0] for k in instance_keys)
pack_ns = Counter(k[0] for k in pack_keys)
extra_ns = sorted(ns for ns in pack_ns if ns not in instance_ns)
extra_files = sorted(k for k in extra_keys if k[0] not in extra_ns)

# ---------------------------------------------------------------- A3：箱子映射（chests.json）

chests_stats = None
chests_json = reports_dir / "chests.json"
if chests_json.is_file():
    chests_stats = json.loads(chests_json.read_text(encoding="utf-8")).get("data", {}).get("stats")

# ---------------------------------------------------------------- A2：运行时 client.out 解析

CLEAN_RE = re.compile(
    r"ContentPack '([^']+)' loot table '([^']+)': (\d+) unregistered item\(s\).*?\((.+?)\)\s*$")
HIDDEN_RE = re.compile(r"\.\.\.\(\+(\d+)\)")
FAIL_RE = re.compile(
    r"Couldn't parse element ResourceKey\[minecraft:root / minecraft:loot_table\]:([^\s]+)\s*-\s*(.*)")
ITEM_RE = re.compile(
    r"Unknown registry key in ResourceKey\[minecraft:root / minecraft:item\]: ([A-Za-z0-9_./:-]+)")
COND_RE = re.compile(
    r"Unknown registry key in ResourceKey\[minecraft:root / minecraft:loot_condition_type\]: ([A-Za-z0-9_./:-]+)")

sanitized = []      # {pack, table, missing_count, visible_items, hidden_count}
mod_failures = []   # {table, missing_items, condition_failures, reason}
if args.client_out:
    co = Path(args.client_out)
    if not co.is_file():
        raise SystemExit("client.out 不存在: %s" % co)
    # 日志含非 UTF-8 字节（em dash 等按本地码页写出），latin-1 单字节兜底，只取 ASCII 部分
    text = co.read_text(encoding="latin-1")
    for line in text.splitlines():
        m = CLEAN_RE.search(line)
        if m:
            pack_id, table_id, count, preview = m.group(1), m.group(2), int(m.group(3)), m.group(4)
            hidden = 0
            hm = HIDDEN_RE.search(preview)
            if hm:
                hidden = int(hm.group(1))
            items = [t.strip() for t in preview.split(",")
                     if t.strip() and not t.strip().startswith("...")]
            sanitized.append({"pack": pack_id, "table": table_id, "missing_count": count,
                              "visible_items": items, "hidden_count": hidden})
            continue
        m = FAIL_RE.search(line)
        if m:
            table_id, reason = m.group(1), m.group(2)
            mod_failures.append({
                "table": table_id,
                "missing_items": sorted(set(ITEM_RE.findall(reason))),
                "condition_failures": sorted(set(COND_RE.findall(reason))),
                "reason": reason[:300],
            })

sanitized_by_pack = Counter(s["pack"] for s in sanitized)
missing_items_preview = sorted(
    {i for s in sanitized for i in s["visible_items"]}
    | {i for f in mod_failures for i in f["missing_items"]})

# ---------------------------------------------------------------- 汇总

report = {
    "generated": datetime.now().isoformat(timespec="seconds"),
    "inputs": {
        "config": str(cfg_path),
        "mods_dir": str(mods_dir),
        "pack_root": str(pack_root),
        "reports_dir": str(reports_dir),
        "client_out": args.client_out,
        "bad_jars": bad_jars,
    },
    "A_should_change_but_didnt": {
        "A1_structure_coverage": {
            "instance_templates": len(instance_keys),
            "pack_templates": len(pack_keys),
            "missing_total": len(missing_keys),
            "missing_known_unparseable": [
                {"ns": k[0], "path": k[1], "jar": instance[k][1]} for k in missing_known],
            "missing_unexpected": [
                {"ns": k[0], "path": k[1], "jar": instance[k][1]} for k in missing_unexpected],
            "missing_by_namespace": dict(Counter(k[0] for k in missing_keys).most_common()),
        },
        "A2_loot_item_errors": {
            "evidence": "client.out (LootTableItemSanitizer ERROR + MC LootDataType parse fail)"
                        if args.client_out else "无运行时证据（未提供 --client-out）",
            "sanitized_table_count": len(sanitized),
            "sanitized_by_pack": dict(sanitized_by_pack),
            "sanitized_tables": sanitized,
            "mod_table_parse_failures": mod_failures,
            "missing_items_from_preview": missing_items_preview,
            "missing_items_note": "sanitizer 日志预览截断在 6 项/表，此清单天然不全，仅统计参考",
        },
        "A3_chest_refs_unmapped": chests_stats,
    },
    "B_shouldnt_change_but_did": {
        "leftover_namespaces": [{"ns": ns, "files": pack_ns[ns]} for ns in extra_ns],
        "leftover_files": [{"ns": k[0], "path": k[1]} for k in extra_files],
    },
}

(out_dir / "coverage_audit.json").write_text(
    json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")

# ---------------------------------------------------------------- Markdown 报告

L = []
L.append("# nbt-packgen 整合统计（coverage_audit）")
L.append("")
L.append("- 生成时间：%s" % report["generated"])
L.append("- 实例 mods：`%s`（%d jar）" % (mods_dir, len(list(mods_dir.glob("*.jar")))))
L.append("- 内容包：`%s`" % pack_root)
L.append("- 运行时证据：%s" % (args.client_out or "未提供"))
L.append("")
L.append("## 摘要")
L.append("")
L.append("| 指标 | 数值 |")
L.append("|---|---|")
L.append("| 实例结构模板 / 包内结构模板 | %d / %d |" % (len(instance_keys), len(pack_keys)))
L.append("| A1 该改没改（缺失） | %d（已知不可解析 %d + 意外 %d） |"
         % (len(missing_keys), len(missing_known), len(missing_unexpected)))
L.append("| A2 sanitizer 清理表 | %d（%s） |"
         % (len(sanitized), " / ".join("%s %d" % kv for kv in sanitized_by_pack.most_common()) or "-"))
L.append("| A2 mod 自带表解析失败 | %d |" % len(mod_failures))
L.append("| A3 箱子引用未改写 | %s |" % (chests_stats or {}).get("unmapped", "无 chests.json"))
L.append("| B 残留命名空间 / 残留文件 | %d / %d |" % (len(extra_ns), len(extra_files)))
L.append("")

L.append("## A. 应该被修改而没有")
L.append("")
L.append("### A1 结构模板未被包覆盖（%d）" % len(missing_keys))
L.append("")
if missing_known:
    L.append("**已知不可解析（extract 记录在案，属预期跳过）**：%d" % len(missing_known))
    for k in missing_known:
        L.append("- `%s:%s`（源 jar：`%s`）" % (k[0], k[1], instance[k][1]))
    L.append("")
if missing_unexpected:
    L.append("**意外缺失（不在 unparseable_skipped 里，需要查）**：%d" % len(missing_unexpected))
    for k in missing_unexpected[:100]:
        L.append("- `%s:%s`（源 jar：`%s`）" % (k[0], k[1], instance[k][1]))
    if len(missing_unexpected) > 100:
        L.append("- ...（其余 %d 条见 JSON）" % (len(missing_unexpected) - 100))
    L.append("")
if not missing_keys:
    L.append("无缺失：实例 mods 里的结构模板全部在包内。")
    L.append("")

L.append("### A2 掉落表物品 error（运行时证据）")
L.append("")
if not args.client_out:
    L.append("未提供 --client-out，无运行时证据。物品存在性权威在运行时注册表，离线不可证。")
else:
    L.append("宿主 `LootTableItemSanitizer`（MC 解析前清洗）清理表 **%d** 张：%s"
             % (len(sanitized), "、".join("`%s` %d" % kv for kv in sanitized_by_pack.most_common())))
    L.append("")
    L.append("| 包 | 表 | 缺失物品数 | 预览（截断 6 项） |")
    L.append("|---|---|---|---|")
    for s in sanitized[:80]:
        L.append("| %s | `%s` | %d | %s%s |" % (
            s["pack"], s["table"], s["missing_count"],
            ", ".join("`%s`" % i for i in s["visible_items"][:6]),
            " +(%d)" % s["hidden_count"] if s["hidden_count"] else ""))
    if len(sanitized) > 80:
        L.append("| ... | 其余 %d 张见 JSON | | |" % (len(sanitized) - 80))
    L.append("")
    L.append("**mod 自带表解析失败（sanitizer 不覆盖，整表被 MC 丢弃）：%d**" % len(mod_failures))
    for f in mod_failures:
        L.append("- `%s`：缺物品 %s%s" % (
            f["table"],
            ("`%s`" % "`、`".join(f["missing_items"])) if f["missing_items"] else "无",
            ("；条件类型失败 `%s`" % "、".join(f["condition_failures"])) if f["condition_failures"] else ""))
    L.append("")
    L.append("缺失物品去重（来自日志预览，**天然不全**）：%d 个 —— %s"
             % (len(missing_items_preview), "、".join("`%s`" % i for i in missing_items_preview[:30])))
    L.append("")

L.append("### A3 箱子引用未改写")
L.append("")
if chests_stats:
    L.append("chests.json：tables %(tables)s / rewritten %(rewritten)s / **unmapped %(unmapped)s** / files %(files)s"
             % chests_stats)
else:
    L.append("无 chests.json（先跑过 chests 阶段才有）。")
L.append("")

L.append("## B. 不应该被修改而被修改了")
L.append("")
if extra_ns or extra_files:
    if extra_ns:
        L.append("**残留命名空间（包里有结构、实例 mods 里没有对应 jar）：%d**" % len(extra_ns))
        for ns in extra_ns:
            L.append("- `%s`：%d 个文件" % (ns, pack_ns[ns]))
        L.append("")
    L.append("**残留文件（命名空间在实例里存在、但单个文件找不到对应模板）：%d**" % len(extra_files))
    for k in extra_files[:100]:
        L.append("- `%s:%s`" % (k[0], k[1]))
    if len(extra_files) > 100:
        L.append("- ...（其余 %d 条见 JSON）" % (len(extra_files) - 100))
    L.append("")
else:
    L.append("无残留：包内结构模板与实例 mods 一一对应。")
L.append("")

L.append("## 口径备注")
L.append("")
L.append("- 结构模板口径与 extract 阶段一致（`data/<ns>/structure(s)/**/*.nbt`、排除 `%s`、structures→structure）。"
         % "、".join(sorted(exclude_ns)))
L.append("- 「物品是否存在」的权威 = 运行时 `BuiltInRegistries.ITEM`；离线无 registry oracle，"
         "A2 以 sanitizer 自己的 ERROR 日志（client.out）为证据。")
L.append("- 坏 jar（跳过）：%s" % ("、".join(bad_jars) if bad_jars else "无"))
L.append("")

(out_dir / "coverage_audit.md").write_text("\n".join(L), encoding="utf-8")

print("实例模板 %d / 包模板 %d" % (len(instance_keys), len(pack_keys)))
print("A1 缺失 %d（已知不可解析 %d / 意外 %d）" % (len(missing_keys), len(missing_known), len(missing_unexpected)))
print("A2 清理表 %d / mod 表解析失败 %d" % (len(sanitized), len(mod_failures)))
print("A3 unmapped %s" % (chests_stats or {}).get("unmapped", "?"))
print("B 残留命名空间 %d / 残留文件 %d" % (len(extra_ns), len(extra_files)))
print("报告：%s" % (out_dir / "coverage_audit.md"))