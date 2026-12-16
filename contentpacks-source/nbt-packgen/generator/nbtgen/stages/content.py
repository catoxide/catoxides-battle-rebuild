# -*- coding: utf-8 -*-
"""阶段 3c：内容基线。

本链只生成结构 NBT 与引用，不生成 lootcombo 内容表；lootcombo 的
179 张表与 v8.2 独有的 2 张 combo108 表来自参考包，已固化在
`generator/inputs/loot_content/`（v8.2-preview2，2026-08-16），
运行链不再读取 20260714 实例里的 zip。

拷入规则：输出包里已有的同名文件优先（例如 containers 阶段新生成的
combo108:spawner/* 表），基线只补缺失项。
"""
import shutil
from pathlib import Path

from ..report import Report


def run(cfg):
    out = Path(cfg["output"])
    content = cfg.get("content") or {}
    report = Report("content", out)

    copied = 0
    kept = 0
    for d in content.get("baseline_dirs") or []:
        d = Path(d)
        if not d.is_dir():
            report.log("跳过不存在的内容基线目录: %s" % d)
            continue
        for p in sorted(d.rglob("*")):
            if not p.is_file():
                continue
            dst = out / p.relative_to(d)
            if dst.exists():
                kept += 1
                continue
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(p, dst)
            copied += 1

    report.add("copied", copied)
    report.add("kept_existing", kept)
    report.log("内容基线: 拷入 %d / 保留已有 %d" % (copied, kept))
    return report
