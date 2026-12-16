# -*- coding: utf-8 -*-
"""字节窗口扫描：枚举所有带 LootTable 的方块实体 id（不做完整 NBT 解析，防 MemoryError）。

原理：NBT 复合里 "LootTable" 是键名字符串；其前方 256 字节窗口内通常有
"id" 键 + 实体 id 字符串。用正则抽窗口内的可打印字符串，取像命名空间 id 的候选。
只统计候选频次，不做精确归属——够回答「还有哪些异形容器」。
"""
import re
import sys
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
from nbtgen import nbtio  # noqa: E402

DATA = Path(r"D:/喵喵/PCL/.minecraft/versions/20260714/temp/packgen-out-20261215/data")
ID_RE = re.compile(rb"[a-z0-9_.\-]+:[a-z0-9_./\-]{2,60}")
SKIP = {b"lootcombo", b"combo108", b"minecraft"}

counts = Counter()
files_with = Counter()
for fp in sorted(DATA.rglob("*.nbt")):
    try:
        dec, _ = nbtio.decode(fp.read_bytes())
    except Exception:
        continue
    if b"LootTable" not in dec:
        continue
    ns = fp.relative_to(DATA).parts[0]
    seen_here = set()
    for m in re.finditer(rb"LootTable", dec):
        start = max(0, m.start() - 256)
        window = dec[start:m.start()]
        for cand in ID_RE.findall(window):
            if cand.split(b":")[0] in SKIP:
                continue
            counts[cand.decode()] += 1
            seen_here.add(cand.decode())
    for c in seen_here:
        files_with[c] += 1

print("候选 block entity id（出现次数 / 文件数），按次数排：")
for k, v in counts.most_common(30):
    print("  %-55s %6d 次 / %5d 文件" % (k, v, files_with[k]))