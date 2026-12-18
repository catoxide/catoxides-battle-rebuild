# -*- coding: utf-8 -*-
"""阶段 3：刷怪笼弹出表 / 宝库战利品引用（只改 NBT 引用，不生成 lootcombo 内容）。

规则来自 7.16-bugfix#2（用户确认的最终口径）：
- 产钥匙笼：basic 档 = 结构 tier；不祥 +1（封顶 t6）
- 不产钥匙笼：basic 档 = 结构 tier - 1（下限 t0）；不祥 = 结构 tier
- 新表 = [basic 池] + [原版钥匙条目（保留 chance）]；表名沿用 v8 公式。
- 旧/无 normal_config 的笼写顶层 loot_tables_to_eject，按 N 档处理。
- vault：t{N}_loot；T5 的指定不祥宝库指向 t6 池（配置）。
"""
import json
import re
import zipfile
from pathlib import Path

from nbt import nbt

from .. import jsonlen, nbtio
from ..report import Report
from ..tiers import TierTable, split_structure_rel, tier_num


def original_index(mods_dir):
    """(ns, structure/rel.nbt) -> (jar, entry)。用于读取“改写前”的原始 eject。"""
    out = {}
    for jar in sorted(Path(mods_dir).glob("*.jar")):
        try:
            with zipfile.ZipFile(jar) as z:
                for name in z.namelist():
                    parts = name.split("/")
                    if len(parts) >= 4 and parts[0] == "data" and parts[2] in ("structure", "structures") \
                            and name.endswith(".nbt"):
                        out.setdefault((parts[1], "structure/" + "/".join(parts[3:])), (jar, name))
        except zipfile.BadZipFile:
            continue
    return out


def _original_spawners(index, ns, path, cache):
    key = (ns, "structure/" + path + ".nbt")
    if key not in index:
        return []
    jar, entry = index[key]
    if key not in cache:
        try:
            with zipfile.ZipFile(jar) as z:
                cache[key] = list(nbtio.spawner_block_nbt(
                    nbtio.load_bytes(z.read(entry)), names=("minecraft:trial_spawner",)))
        except Exception:
            cache[key] = []
    return cache[key]


def load_loot_tables(mods_dir):
    tables = {}
    for jar in sorted(Path(mods_dir).glob("*.jar")):
        try:
            with zipfile.ZipFile(jar) as z:
                for name in z.namelist():
                    if not name.endswith(".json"):
                        continue
                    parts = name.split("/")
                    if len(parts) < 4 or parts[0] != "data" or parts[2] not in ("loot_table", "loot_tables"):
                        continue
                    key = "%s:%s" % (parts[1], "/".join(parts[3:])[:-5])
                    if key in tables:
                        continue
                    try:
                        tables[key] = jsonlen.loads(z.read(name).decode("utf-8"))
                    except Exception:
                        tables[key] = None
        except zipfile.BadZipFile:
            continue
    return tables


def _key_entries(obj):
    out = []

    def scan(o):
        if isinstance(o, dict):
            name = str(o.get("name", ""))
            if o.get("type") in ("minecraft:item", "item") and name and (
                    "trial_key" in name or "_key" in name):
                out.append(o)
            for v in o.values():
                scan(v)
        elif isinstance(o, list):
            for v in o:
                scan(v)

    scan(obj)
    return out


class SpawnerTables:
    def __init__(self, out_data, rules, loot_tables):
        self.dir = out_data / rules["spawner_table_ns"] / "loot_table" / "spawner"
        self.dir.mkdir(parents=True, exist_ok=True)
        self.basic_pattern = rules["basic_table_pattern"]
        self.markers = rules.get("key_name_markers", ["trial_key", "_key"])
        self.loot_tables = loot_tables
        self.cache = {}
        self.created = []

    def table_has_key(self, table_id):
        if any(k in table_id for k in ("keys/", "trial_key", "reward")):
            return True
        obj = self.loot_tables.get(table_id)
        return bool(_key_entries(obj)) if obj else False

    def get(self, mode, basic_tier, key_table):
        keys = _key_entries(self.loot_tables.get(key_table)) if key_table else []
        ck = (mode, basic_tier, key_table if keys else "NOKEY")
        if ck in self.cache:
            return self.cache[ck]
        base = key_table.split(":")[-1].replace("/", "_") if keys else "nokey"
        tname = "t%d_%s_%s" % (basic_tier, mode.lower(), base[:40])
        full = "%s:spawner/%s" % (self.dir.parent.parent.name, tname)
        self.cache[ck] = full
        pools = [{"rolls": 1, "entries": [{
            "type": "minecraft:loot_table", "weight": 1,
            "value": self.basic_pattern.format(t=basic_tier)}]}]
        if keys:
            pools.append({"rolls": 1, "entries": keys})
        (self.dir / (tname + ".json")).write_text(
            json.dumps({"type": "minecraft:chest", "pools": pools}, ensure_ascii=False, indent=1),
            encoding="utf-8")
        self.created.append(tname)
        return full


def _eject_ids(comp):
    out = []
    lst = comp.get("loot_tables_to_eject")
    if lst is not None and hasattr(lst, "tags"):
        for entry in lst.tags:
            data = entry.get("data") if hasattr(entry, "get") else None
            if data is not None and hasattr(data, "value"):
                out.append(str(data.value))
    return out


def _set_eject(comp, table_id):
    lst = nbt.TAG_List(type=nbt.TAG_Compound)
    entry = nbt.TAG_Compound()
    entry["data"] = nbt.TAG_String(table_id)
    entry["weight"] = nbt.TAG_Int(1)
    lst.tags.append(entry)
    comp["loot_tables_to_eject"] = lst


def _resolve(spawner_tables, mode, t, comp):
    key_table = None
    for tid in _eject_ids(comp):
        if spawner_tables.table_has_key(tid):
            key_table = tid
            break
    has_key = key_table is not None
    if has_key:
        basic = t if mode == "N" else min(t + 1, 6)
    else:
        basic = max(0, t - 1) if mode == "N" else max(0, t)
    return spawner_tables.get(mode, basic, key_table), has_key


def run(cfg):
    out = Path(cfg["output"])
    data_dir = out / "data"
    rules = cfg["rules"]["trial_spawner"]
    report = Report("containers", out)

    tiers = TierTable.from_csv(cfg["tier_csv"])
    loot_tables = load_loot_tables(cfg["mods_dir"])
    spawner_tables = SpawnerTables(data_dir, rules, loot_tables)
    orig_index = original_index(cfg["mods_dir"])
    orig_cache = {}
    report.log("jar loot_table 缓存: %d" % len(loot_tables))

    stats = {"cages": 0, "new_cfg": 0, "legacy": 0, "files": 0, "key_n": 0, "key_o": 0,
             "unrated_files": 0}
    unrated_spawner_files = set()
    for fp in data_dir.rglob("*.nbt"):
        raw = fp.read_bytes()
        dec, _ = nbtio.decode(raw)
        if b"trial_spawner" not in dec:
            continue
        rel = fp.relative_to(data_dir).as_posix()
        ns, path = split_structure_rel(rel)
        if ns is None:
            continue
        tier, _, _ = tiers.match(ns, path)
        if tier is None:
            # 未标定：不替换 trial_spawner 表，保留原表
            stats["unrated_files"] += 1
            unrated_spawner_files.add(rel)
            continue
        t = tier_num(tier)
        nf = nbtio.load_bytes(raw)
        dirty = 0
        originals = _original_spawners(orig_index, ns, path, orig_cache)
        for i, bnbt in enumerate(nbtio.spawner_block_nbt(nf, names=("minecraft:trial_spawner",))):
            stats["cages"] += 1
            ref = originals[i] if i < len(originals) else bnbt
            ncfg = bnbt.get("normal_config")
            ocfg = bnbt.get("ominous_config")
            if ncfg is not None and hasattr(ncfg, "keys"):
                for mode, comp in (("N", ncfg), ("O", ocfg)):
                    if comp is None or not hasattr(comp, "keys"):
                        continue
                    ref_comp = ref.get("normal_config" if mode == "N" else "ominous_config")
                    if ref_comp is None or not hasattr(ref_comp, "keys"):
                        ref_comp = comp
                    table_id, has_key = _resolve(spawner_tables, mode, t, ref_comp)
                    _set_eject(comp, table_id)
                    dirty += 1
                    stats["new_cfg"] += 1
                    if has_key:
                        stats["key_n" if mode == "N" else "key_o"] += 1
            else:
                key_table = None
                for tid in _eject_ids(ref):
                    if spawner_tables.table_has_key(tid):
                        key_table = tid
                        break
                basic = t if key_table else max(0, t - 1)
                table_id = spawner_tables.get("N", basic, key_table)
                _set_eject(bnbt, table_id)
                dirty += 1
                stats["legacy"] += 1
                if key_table:
                    stats["key_n"] += 1
        if dirty:
            nbtio.save(fp, nf)
            stats["files"] += 1

    # vault
    vrules = cfg["rules"]["vault"]
    t6_targets = {}
    for k, v in (vrules.get("t6_targets") or {}).items():
        k = str(k).replace("\\", "/")
        if k.startswith("data/"):
            k = k[5:]
        t6_targets[k] = v
    vstats = {"vaults": 0, "rewritten": 0, "filled": 0, "files": 0, "warn": 0,
              "unrated_files": 0}
    unrated_vault_files = set()
    for fp in data_dir.rglob("*.nbt"):
        raw = fp.read_bytes()
        dec, _ = nbtio.decode(raw)
        if b"minecraft:vault" not in dec:
            continue
        rel = fp.relative_to(data_dir).as_posix()
        ns, path = split_structure_rel(rel)
        if ns is None:
            continue
        tier, _, _ = tiers.match(ns, path)
        if tier is None:
            # 未标定：不替换 vault 的 config.loot_table，保留原表
            vstats["unrated_files"] += 1
            unrated_vault_files.add(rel)
            continue
        t = tier_num(tier)
        nf = nbtio.load_bytes(raw)
        dirty = 0
        for vault in nbtio.vault_block_nbt(nf):
            vstats["vaults"] += 1
            cfg_tag = vault.get("config")
            if cfg_tag is None or not hasattr(cfg_tag, "keys"):
                continue
            lt = cfg_tag.get("loot_table")
            cur = str(lt.value) if lt is not None and hasattr(lt, "value") else ""
            if rel in t6_targets:
                new = t6_targets[rel]
            elif cur in set(vrules.get("keep_tables") or []):
                vstats["warn"] += 1
                report.log("vault 保留原表: %s -> %s" % (rel, cur))
                continue
            elif not cur:
                new = vrules["loot_table_pattern"].format(t=t)
                vstats["filled"] += 1
            else:
                m = re.search(r"t(\d)_(loot|treasure)", cur)
                new = vrules["loot_table_pattern"].format(t=m.group(1) if m else t)
            if new != cur:
                cfg_tag["loot_table"] = nbt.TAG_String(new)
                dirty += 1
                vstats["rewritten"] += 1
        if dirty:
            nbtio.save(fp, nf)
            vstats["files"] += 1

    owned = {name + ".json" for name in spawner_tables.created}
    stale = 0
    for f in spawner_tables.dir.glob("*.json"):
        if re.match(r"t\d+_[no]_", f.name) and f.name not in owned:
            f.unlink()
            stale += 1
    if stale:
        report.log("清理本次未生成的旧 spawner 表: %d" % stale)

    report.add("spawner", stats)
    report.add("spawner_tables_created", len(spawner_tables.created))
    report.add("vault", vstats)
    report.add("unrated_spawner_files", sorted(unrated_spawner_files))
    report.add("unrated_vault_files", sorted(unrated_vault_files))
    report.log("trial_spawner: %d 笼 / 新格式 %d / 旧格式 %d / 文件 %d / 产钥匙 N=%d O=%d" %
               (stats["cages"], stats["new_cfg"], stats["legacy"], stats["files"],
                stats["key_n"], stats["key_o"]))
    report.log("spawner 表生成: %d" % len(spawner_tables.created))
    report.log("vault: %d / 改写 %d / 补表 %d / 文件 %d" %
               (vstats["vaults"], vstats["rewritten"], vstats["filled"], vstats["files"]))
    report.log("未标定（跳过）: trial_spawner 文件 %d / vault 文件 %d" %
               (stats["unrated_files"], vstats["unrated_files"]))
    return report