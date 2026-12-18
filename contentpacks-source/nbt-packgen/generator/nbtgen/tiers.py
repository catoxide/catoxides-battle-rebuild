# -*- coding: utf-8 -*-
"""结构 → tier 映射。

证据：v7.16 质检 Bug#1/Bug#2
- 旧 CSV 合并条目 `heavenly_challenger/conqueror/rider` 匹配不到 sibling；
- 读 `orig_tier` 列导致“无评级”降 T0。
规则：
- 只读 `normalized_tier`（第 3 列）；`无评级` 显式按 T0。
- **未标定（CSV 里没有该建筑 / tier 为空或非法）→ 返回 None**：箱子、宝库、试炼刷怪笼等
  tier 相关改写全部跳过，保留原表，不做 T0 默认替换。
- 匹配取最长命中；`first_dir.endswith("_" + comp)` 用于 heavenly_rider 这类前缀名。
"""
import csv
import re
from pathlib import Path

VALID_TIERS = ("T0", "T1", "T2", "T3", "T4", "T5", "T6")
TIER_ALIASES = {"无评级": "T0"}


class TierTable:
    def __init__(self, entries):
        self.entries = entries  # {ns:path 或 ns:structure/path -> tier}
        self._by_ns = {}
        for key, tier in entries.items():
            ns, path = key.split(":", 1)
            # Excel 结构级键带 structure/ 前缀；按文件精确匹配，不走旧组件通配。
            strict = False
            for prefix in ("structure/", "structures/"):
                if path.startswith(prefix):
                    path = path[len(prefix):]
                    strict = True
                    break
            self._by_ns.setdefault(ns, []).append((path, tier, strict))

    @classmethod
    def from_csv(cls, csv_path):
        entries = {}
        with open(csv_path, encoding="utf-8-sig", newline="") as f:
            reader = csv.DictReader(f)
            for row in reader:
                key = (row.get("building") or "").strip()
                if not key or ":" not in key:
                    continue
                norm = (row.get("normalized_tier") or "").strip()
                tier = norm if norm in VALID_TIERS else TIER_ALIASES.get(norm)
                if tier:
                    entries[key] = tier
                # 空白/非法 = 未标定：不写入 entries，match 返回 None（不替换）
        if not entries:
            raise ValueError("tier CSV 没有可用行: %s" % csv_path)
        return cls(entries)

    def match(self, namespace, rel_path):
        """返回 (tier, matched_key, match_len)。未命中（未标定）→ (None, None, 0)。"""
        rel_path = rel_path.strip("/")
        first = rel_path.split("/")[0]
        best = None
        best_len = -1
        for key_path, tier, strict in self._by_ns.get(namespace, ()):
            if rel_path == key_path or rel_path.startswith(key_path + "/"):
                if len(key_path) > best_len:
                    best, best_len = (key_path, tier), len(key_path)
                continue
            if strict:
                # 新命名空间结构级键：只认完整路径（或其子路径），不做组件/后缀通配，
                # 否则 forest/camp1 会把 forest/gnome_tall_tower 也按组件 forest 命中。
                continue
            for comp in key_path.split("/"):
                comp = comp.strip()
                if not comp:
                    continue
                if rel_path == comp or rel_path.startswith(comp + "/") \
                        or first == comp or first.endswith("_" + comp):
                    if len(comp) > best_len:
                        best, best_len = (key_path, tier), len(comp)
        if best is None:
            return None, None, 0
        return best[1], "%s:%s" % (namespace, best[0]), best_len

    def top_dirs(self, rel_paths):
        """按 (namespace, 第一层目录) 汇总 tier，用于发现 CSV 漏项。"""
        out = {}
        for path in rel_paths:
            parts = path.split("/")
            if len(parts) < 4:
                continue
            ns, rel = parts[1], "/".join(parts[3:])[:-4]
            tier, key, _ = self.match(ns, rel)
            out.setdefault((ns, rel.split("/")[0]), (tier, key))
        return out


def tier_num(tier):
    m = re.match(r"T([0-6])$", tier or "")
    return int(m.group(1)) if m else 0


def cap_tier(n, hi=6):
    return "T%d" % max(0, min(hi, n))


def iter_nbt_paths(data_dir):
    for p in Path(data_dir).rglob("*.nbt"):
        rel = p.relative_to(data_dir).as_posix()
        if rel.startswith("data/"):
            yield p, rel


def split_structure_rel(rel):
    """`data/<ns>/structure/<...>.nbt` 或 `<ns>/structure/<...>.nbt` -> (ns, <...>)。"""
    parts = rel.split("/")
    if parts and parts[0] == "data":
        parts = parts[1:]
    if len(parts) < 3 or parts[1] != "structure":
        return None, None
    return parts[0], "/".join(parts[2:])[:-4]