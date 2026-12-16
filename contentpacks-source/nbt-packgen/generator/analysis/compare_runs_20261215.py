# -*- coding: utf-8 -*-
"""对比 11-29 基准（packgen-out）与 2026-12-15 重跑（packgen-out-20261215）的阶段报告。

用法：D:\\AI\\miniconda\\python.exe analysis\\compare_runs_20261215.py
"""
import json
from pathlib import Path

TEMP = Path(r"D:/喵喵/PCL/.minecraft/versions/20260714/temp")
OLD = TEMP / "packgen-out" / "_reports"
NEW = TEMP / "packgen-out-20261215" / "_reports"
STAGES = ["extract", "repair", "containers", "chests", "arm", "validate", "package"]


def load(d, stage):
    p = d / (stage + ".json")
    return json.loads(p.read_text(encoding="utf-8")) if p.exists() else None


def fmt(v):
    if isinstance(v, dict):
        return json.dumps(v, ensure_ascii=False, sort_keys=True)
    return str(v)


def main():
    for stage in STAGES:
        o, n = load(OLD, stage), load(NEW, stage)
        print("=" * 72)
        print("阶段: %s" % stage)
        if o is None and n is None:
            print("  两边都没有报告")
            continue
        if o is None:
            print("  仅新运行有（基准缺失）")
        if n is None:
            print("  仅基准有（新运行缺失/未完成）")
            continue
        od, nd = o.get("data", {}), n.get("data", {})
        keys = sorted(set(od) | set(nd))
        for k in keys:
            ov, nv = od.get(k), nd.get(k)
            if fmt(ov) != fmt(nv):
                print("  %-28s 旧=%s  新=%s" % (k, fmt(ov)[:120], fmt(nv)[:120]))
        same = all(fmt(od.get(k)) == fmt(nd.get(k)) for k in keys)
        if same:
            print("  与基准完全一致")


if __name__ == "__main__":
    main()