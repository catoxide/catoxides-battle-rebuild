# -*- coding: utf-8 -*-
"""把最初的 bootstrap 映射表（chest_map-bootstrap-20260714.json）按
「20261214 实例里 mod 是否还在」裁剪：命名空间对应的 mod jar 不在
20261214\\mods 里的，整组从表中剔除，并给出剔除证据。

判定口径：某命名空间 ns 存活 = 20261214\\mods 里至少一个 jar 含
`data/<ns>/` 开头的条目（minecraft 恒存活）。
"""
import json
import os
import sys
import zipfile
from pathlib import Path

BASE = Path(__file__).resolve().parent.parent
BOOTSTRAP = BASE / "configs" / "chest_map-bootstrap-20260714.json"
MODS_214 = Path(r"D:\喵喵\PCL\.minecraft\versions\20261214\mods")
MODS_0714 = Path(r"D:\喵喵\PCL\.minecraft\versions\20260714\mods")
OUT_MD = Path(__file__).resolve().parent / "BOOTSTRAP_TABLE_PRUNED_20261215.md"
OUT_JSON = Path(__file__).resolve().parent / "bootstrap_table_pruned_20261215.json"


def namespaces_of_jars(mods_dir: Path):
    """返回 {ns: [jar 文件名,...]}：每个 jar 里 data/<ns>/ 的命名空间。"""
    ns_map = {}
    jars = sorted(p for p in mods_dir.glob("*.jar"))
    for jar in jars:
        try:
            with zipfile.ZipFile(jar) as zf:
                seen = set()
                for name in zf.namelist():
                    if name.startswith("data/"):
                        parts = name.split("/", 2)
                        if len(parts) >= 2 and parts[1]:
                            seen.add(parts[1])
        except zipfile.BadZipFile:
            continue
        for ns in seen:
            ns_map.setdefault(ns, []).append(jar.name)
    return ns_map, len(jars)


def main():
    table = json.loads(BOOTSTRAP.read_text(encoding="utf-8"))
    table_class = table["table_class"]
    namespace_theme = table.get("namespace_theme", {})

    ns_214, jar_count_214 = namespaces_of_jars(MODS_214)
    ns_0714, jar_count_0714 = namespaces_of_jars(MODS_0714)
    print(f"20261214: {jar_count_214} jars, {len(ns_214)} data namespaces")
    print(f"20260714: {jar_count_0714} jars, {len(ns_0714)} data namespaces")

    # 表里出现的命名空间（table_class 的 key 前缀 + namespace_theme 的键）
    table_ns = {k.split(":", 1)[0] for k in table_class}
    table_ns |= set(namespace_theme)

    alive = {}   # ns -> 20261214 里的 jar
    dead = {}    # ns -> (0714 里的 jar 或 None)
    for ns in sorted(table_ns):
        if ns == "minecraft":
            alive[ns] = ["<vanilla>"]
            continue
        if ns in ns_214:
            alive[ns] = ns_214[ns]
        else:
            dead[ns] = ns_0714.get(ns)  # 可能为 None（0714 也没有 → 表里是死条目）

    # 裁剪
    pruned_class = {k: v for k, v in table_class.items() if k.split(":", 1)[0] in alive}
    pruned_theme = {k: v for k, v in namespace_theme.items() if k in alive}
    removed_class = {k: v for k, v in table_class.items() if k.split(":", 1)[0] not in alive}

    # 输出 JSON（裁剪后的表，保持原结构）
    pruned = dict(table)
    pruned["table_class"] = pruned_class
    pruned["namespace_theme"] = pruned_theme
    pruned["_pruned_note"] = ("2026-12-15 按 20261214 实例裁剪：命名空间对应 mod 不在 "
                              "20261214\\mods 的条目已剔除。原表 = chest_map-bootstrap-20260714.json")
    OUT_JSON.write_text(json.dumps(pruned, ensure_ascii=False, indent=2), encoding="utf-8")

    # 输出 Markdown
    lines = []
    lines.append("# bootstrap 映射表裁剪（按 20261214 实例）")
    lines.append("")
    lines.append(f"> 原表：`configs/chest_map-bootstrap-20260714.json`"
                 f"（{len(table_class)} 条 table_class / {len(namespace_theme)} 个命名空间主题）")
    lines.append(f"> 裁剪依据：20261214\\mods 共 {jar_count_214} 个 jar；"
                 f"命名空间存活 = 有 jar 含 `data/<ns>/` 条目。")
    lines.append(f"> 裁剪后：{len(pruned_class)} 条 / {len(pruned_theme)} 个命名空间。")
    lines.append("")
    lines.append("## 剔除的命名空间（mod 已不在 20261214）")
    lines.append("")
    lines.append("| 命名空间 | 20260714 来源 jar | 20261214 状态 | 被剔条目数 |")
    lines.append("|---|---|---|---|")
    for ns, src in dead.items():
        n = sum(1 for k in table_class if k.split(":", 1)[0] == ns)
        src_s = ", ".join(src) if src else "（20260714 里也没有此 ns 的 jar——表内死条目）"
        lines.append(f"| {ns} | {src_s} | 不存在 | {n} |")
    lines.append("")
    lines.append("## 存活的命名空间")
    lines.append("")
    lines.append("| 命名空间 | 20261214 来源 jar | 主题 | 保留条目数 |")
    lines.append("|---|---|---|---|")
    for ns in sorted(alive):
        src = ", ".join(alive[ns])
        n = sum(1 for k in pruned_class if k.split(":", 1)[0] == ns)
        theme = pruned_theme.get(ns, table.get("default_theme", "normal"))
        lines.append(f"| {ns} | {src} | {theme} | {n} |")
    lines.append("")
    lines.append("## 裁剪后的完整表（table → class）")
    lines.append("")
    lines.append("| 原表 id | class |")
    lines.append("|---|---|")
    for k in sorted(pruned_class):
        lines.append(f"| {k} | {pruned_class[k]} |")
    lines.append("")
    OUT_MD.write_text("\n".join(lines), encoding="utf-8")

    print(f"\n保留 {len(pruned_class)} 条，剔除 {len(removed_class)} 条")
    for ns, src in dead.items():
        n = sum(1 for k in removed_class if k.split(":", 1)[0] == ns)
        print(f"  剔除 {ns}: {n} 条（0714 来源: {src}）")
    print(f"输出: {OUT_MD.name} / {OUT_JSON.name}")


if __name__ == "__main__":
    main()