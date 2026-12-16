# -*- coding: utf-8 -*-
"""合成 20261214 实测用的完整数据包：

- 基底 = packgen-out-20261215.zip（新链产物：结构 NBT 替换 + idas processor 修复
  + 本链生成的 combo108 spawner 表）
- + v8.2-preview2.zip 的 data/lootcombo/**（179 张内容表——本链只写引用不产内容）
- + v8.2 的 data/combo108/** 中基底没有的（如 t6_loot_pool；同名以基底为准，
  基底的是当前规则新生产的）
- 不动 v8.2 的结构 NBT（那是旧基准）与 v8.2 的 idas/worldgen（基底已含修复版）

输出：temp/override_datapack_packgen_20261215.zip
"""
import json
import zipfile
from pathlib import Path

TEMP = Path(r"D:/喵喵/PCL/.minecraft/versions/20260714/temp")
BASE = TEMP / "packgen-out-20261215.zip"
V82 = TEMP / "override_datapack_v8.2-preview2.zip"
OUT = TEMP / "override_datapack_packgen_20261215.zip"

stats = {"base": 0, "lootcombo": 0, "combo108_added": 0, "combo108_kept_base": 0,
         "idas_worldgen_skipped": 0, "other_v82_skipped": 0}

with zipfile.ZipFile(BASE) as zb, zipfile.ZipFile(V82) as zv, \
        zipfile.ZipFile(OUT, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as zo:
    base_names = set(zb.namelist())
    for n in zb.namelist():
        info = zipfile.ZipInfo(n, date_time=(1980, 1, 1, 0, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        info.external_attr = 0o644 << 16
        zo.writestr(info, zb.read(n))
        stats["base"] += 1

    for n in zv.namelist():
        if n.endswith("/"):
            continue
        if n.startswith("data/lootcombo/"):
            info = zipfile.ZipInfo(n, date_time=(1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            zo.writestr(info, zv.read(n))
            stats["lootcombo"] += 1
        elif n.startswith("data/combo108/"):
            if n in base_names:
                stats["combo108_kept_base"] += 1
            else:
                info = zipfile.ZipInfo(n, date_time=(1980, 1, 1, 0, 0, 0))
                info.compress_type = zipfile.ZIP_DEFLATED
                info.external_attr = 0o644 << 16
                zo.writestr(info, zv.read(n))
                stats["combo108_added"] += 1
        elif n.startswith("data/idas/worldgen/"):
            stats["idas_worldgen_skipped"] += 1
        elif n.startswith("data/") and "/structure/" not in n and not n.endswith(".mcmeta"):
            stats["other_v82_skipped"] += 1

print(json.dumps(stats, ensure_ascii=False, indent=1))
print("输出:", OUT, OUT.stat().st_size // 1048576, "MB")