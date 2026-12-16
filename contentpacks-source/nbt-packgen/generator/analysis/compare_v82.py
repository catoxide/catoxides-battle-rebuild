# -*- coding: utf-8 -*-
"""对比生成的 zip 与 v8.2 基准：结构集合、表、eject、vault、枪与弹匣、箱子引用。"""
import gzip
import re
import sys
import zipfile
import zlib
from collections import Counter
from pathlib import Path

GEN = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(
    "D:/喵喵/PCL/.minecraft/versions/20260714/temp/packgen-out.zip")
REF = Path(sys.argv[2]) if len(sys.argv) > 2 else Path(
    "D:/喵喵/PCL/.minecraft/versions/20260714/temp/override_datapack_v8.2-preview2.zip")


def dec(raw):
    if raw[:2] != b"\x1f\x8b":
        return raw
    try:
        return gzip.decompress(raw)
    except (EOFError, OSError, zlib.error):
        d = zlib.decompressobj(31)
        return d.decompress(raw) + d.flush()


def inventory(path):
    z = zipfile.ZipFile(path)
    nbt = set()
    for n in z.namelist():
        if n.endswith(".nbt"):
            nbt.add(n)
    return z, nbt


def gun_ids(z):
    out = Counter()
    ammo = Counter()
    for n in z.namelist():
        if not n.endswith(".nbt"):
            continue
        d = dec(z.read(n))
        for m in re.finditer(rb"\x08\x00\x05GunId\x00", d):
            ln = d[m.end()]
            gid = d[m.end() + 1:m.end() + 1 + ln].decode("ascii", "replace")
            out[gid] += 1
            # 紧随其后的 GunCurrentAmmoCount
            tail = d[m.end() + 1 + ln:m.end() + 1 + ln + 80]
            am = re.search(rb"GunCurrentAmmoCount(.{4})", tail, re.S)
            if am:
                ammo[int.from_bytes(am.group(1), "big")] += 1
    return out, ammo


def main():
    gz, gnbt = inventory(GEN)
    rz, rnbt = inventory(REF)
    print("NBT: gen=%d ref=%d  set_equal=%s" % (len(gnbt), len(rnbt), gnbt == rnbt))
    if gnbt != rnbt:
        print("  only gen:", list(sorted(gnbt - rnbt))[:5])
        print("  only ref:", list(sorted(rnbt - gnbt))[:5])

    for label, z in (("gen", gz), ("ref", rz)):
        names = z.namelist()
        print("%s: combo108=%d processor_list=%d lootcombo_json=%d" % (
            label,
            sum(1 for n in names if n.startswith("data/combo108/loot_table/")),
            sum(1 for n in names if "processor_list" in n),
            sum(1 for n in names if n.startswith("data/lootcombo/loot_table/"))))

    ref_tables = {n.rsplit("/", 1)[-1] for n in rz.namelist() if n.startswith("data/combo108/loot_table/")}
    gen_tables = {n.rsplit("/", 1)[-1] for n in gz.namelist() if n.startswith("data/combo108/loot_table/")}
    print("combo108 表差: gen-only=%s ref-only=%s" %
          (sorted(gen_tables - ref_tables), sorted(ref_tables - gen_tables)))

    for label, z in (("gen", gz), ("ref", rz)):
        eject = Counter()
        vault = Counter()
        chest_files = set()
        for n in z.namelist():
            if not n.endswith(".nbt"):
                continue
            d = dec(z.read(n))
            for m in re.finditer(rb"combo108:spawner/[A-Za-z0-9_]+", d):
                eject[m.group().decode()] += 1
            for m in re.finditer(rb"lootcombo:material/t\d_(?:loot|treasure)", d):
                vault[m.group().decode()] += 1
            if b"lootcombo:chests/" in d:
                chest_files.add(n)
        print("%s: eject_refs=%d (unique %d)  vault_refs=%d  chest_files=%d" %
              (label, sum(eject.values()), len(eject), sum(vault.values()), len(chest_files)))

    for label, z in (("gen", gz), ("ref", rz)):
        ids, ammo = gun_ids(z)
        print("%s: guns=%d types=%d  ammo_hist=%s" %
              (label, sum(ids.values()), len(ids), dict(ammo.most_common(8))))


if __name__ == "__main__":
    main()