# -*- coding: utf-8 -*-
"""阶段 1：从 mods jar 提取全部结构 NBT。

v8.2 对账规则（2026-08-29 实测）：
- 6311 个唯一 (ns, structure/路径)，排除 minecraft 命名空间 506 个 = 5805；
- `structures/` 统一为 `structure/`；
- 同一 key 的 plural/singular 重复：singular 优先（ATi 的 castillo 两份内容不同）。
"""
import shutil
import zipfile
from collections import Counter
from pathlib import Path

from .. import nbtio
from ..report import Report


def _iter_jar_entries(jar_path):
    with zipfile.ZipFile(jar_path) as z:
        for info in z.infolist():
            name = info.filename.replace("\\", "/")
            if not name.endswith(".nbt"):
                continue
            parts = name.split("/")
            if len(parts) < 4 or parts[0] != "data" or parts[2] not in ("structure", "structures"):
                continue
            rank = 2 if parts[2] == "structure" else 1
            key = (parts[1], "structure/" + "/".join(parts[3:]))
            yield key, rank, z.read(info)


def run(cfg):
    mods = Path(cfg["mods_dir"])
    out = Path(cfg["output"])
    data_dir = out / "data"
    exclude = set(cfg.get("exclude_namespaces", []))
    report = Report("extract", out)

    jars = sorted(p for p in mods.glob("*.jar"))
    if not jars:
        raise SystemExit("mods 目录没有 jar: %s" % mods)

    chosen = {}
    excluded = Counter()
    duplicates = 0
    for jar in jars:
        try:
            for key, rank, payload in _iter_jar_entries(jar):
                if key[0] in exclude:
                    excluded[key[0]] += 1
                    continue
                prev = chosen.get(key)
                if prev is None:
                    chosen[key] = (rank, payload, jar.name)
                else:
                    duplicates += 1
                    if rank > prev[0]:
                        chosen[key] = (rank, payload, jar.name)
        except zipfile.BadZipFile:
            report.log("跳过坏 jar: %s" % jar.name)

    if data_dir.exists():
        shutil.rmtree(data_dir)
    data_dir.mkdir(parents=True)

    ns_counts = Counter()
    unparseable = []
    for (ns, rel), (_, payload, jar_name) in chosen.items():
        # 结构 NBT 在 20261214 的 jvs jar 里实测有坏文件：
        # - villager_balloon.nbt：deflate 流损坏（invalid distance too far back）；
        # - stonehenge.nbt：gzip 解压能出 159624 字节，但 NBT 根标签本身截断
        #   （ContentPackDataValidator 报 not a valid NBT tag tree / 数据预检会隔离整包）。
        # 这里先解压再按 NBT 结构校验（不构造对象、大数组 O(1) 跳过），坏的记入
        # unparseable_skipped 并跳过，避免把坏 NBT 写进内容包。
        try:
            dec, _ = nbtio.decode(payload)
            ok, err, _ = nbtio.validate_structure(dec)
        except Exception as exc:
            unparseable.append("%s:%s (%s: %s)" % (ns, rel, type(exc).__name__, exc))
            continue
        if not ok:
            unparseable.append("%s:%s (invalid NBT: %s)" % (ns, rel, err))
            continue
        dst = data_dir / ns / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        dst.write_bytes(payload)
        ns_counts[ns] += 1

    report.add("jars", len(jars))
    report.add("nbt_files", sum(ns_counts.values()))
    report.add("duplicates_seen", duplicates)
    report.add("excluded", dict(excluded))
    report.add("unparseable_skipped", unparseable)
    report.add("by_namespace", dict(sorted(ns_counts.items(), key=lambda kv: -kv[1])))
    report.log("提取 %d 个 NBT（%d jar），排除 %d，重复项 %d，不可解析跳过 %d" %
               (sum(ns_counts.values()), len(jars), sum(excluded.values()), duplicates,
                len(unparseable)))
    for item in unparseable:
        report.log("不可解析跳过: %s" % item)
    return report