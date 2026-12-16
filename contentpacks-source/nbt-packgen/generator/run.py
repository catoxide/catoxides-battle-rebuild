#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""nbt-packgen CLI。

用法（活动配置 20261214 = 唯一目标实例；旧配置仅作参考）：
  python run.py -c configs/20261214.json                 # 全链路（输出到内容包 data/）
  python run.py -c configs/20261214.json --only arm      # 单阶段
  python run.py -c configs/20261214.json --from repair   # 从某阶段续跑
  python run.py -c configs/20261214.json --output D:/x   # 覆盖输出目录
"""
import argparse
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

from nbtgen import config as cfgmod  # noqa: E402
from nbtgen.stages import arm, chests, containers, content, extract, package, repair, validate  # noqa: E402

STAGES = [
    ("extract", extract.run),
    ("repair", repair.run),
    ("containers", containers.run),
    ("content", content.run),
    ("chests", chests.run),
    ("arm", arm.run),
    ("validate", validate.run),
    ("package", package.run),
]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("-c", "--config", required=True)
    ap.add_argument("--only", help="只跑一个阶段")
    ap.add_argument("--from", dest="start", help="从该阶段开始")
    ap.add_argument("--output", help="覆盖配置里的 output")
    args = ap.parse_args()

    overrides = {}
    if args.output:
        overrides["output"] = str(Path(args.output).resolve())
    cfg = cfgmod.load(args.config, overrides)

    names = [n for n, _ in STAGES]
    if args.only:
        if args.only not in names:
            raise SystemExit("未知阶段: %s（可选: %s）" % (args.only, ", ".join(names)))
        todo = [args.only]
    elif args.start:
        if args.start not in names:
            raise SystemExit("未知阶段: %s" % args.start)
        todo = names[names.index(args.start):]
    else:
        todo = names

    print("输出: %s" % cfg["output"])
    print("阶段: %s" % " -> ".join(todo))
    for name, fn in STAGES:
        if name in todo:
            print("\n=== %s ===" % name)
            fn(cfg)
    print("\n完成")


if __name__ == "__main__":
    main()