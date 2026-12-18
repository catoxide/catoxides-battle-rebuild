# -*- coding: utf-8 -*-
"""阶段 5：机械断言。

覆盖 v7-v8.2 实际踩过的坑：
- RAW NBT（游戏内消失）
- 非生物被写枪（结构 place 损坏）
- GunId 未注册 / 弹匣超过该枪容量（v8.2 的死数据）
- trial_spawner 无 eject、vault 无 loot_table
- spawned 结构集合与 mods jar 不一致
"""
import re
import zipfile
from collections import Counter
from pathlib import Path

from .. import entities, nbtio
from ..gunreg import GunRegistry
from ..report import Report
from ..tiers import TierTable, split_structure_rel


def _walk_gun_holders(nf):
    for comp in nbtio.walk_compounds(nf):
        if entities.has_gun(comp):
            yield comp


def _loot_ids(pack):
    """收集数据包/zip 里的 loot_table id。

    目录既可以是包根（含 data/ 子目录），也可以是 data/ 目录本身
    （本链的输出目录 out/data；旧实现只认前者，导致「输出包自身」恒为空集）。
    """
    out = set()
    pack = Path(pack)
    if pack.is_dir():
        for p in pack.rglob("*.json"):
            parts = p.relative_to(pack).as_posix().split("/")
            if parts and parts[0] == "data":
                parts = parts[1:]
            if len(parts) >= 3 and parts[1] in ("loot_table", "loot_tables"):
                out.add("%s:%s" % (parts[0], "/".join(parts[2:])[:-5]))
    elif pack.suffix.lower() in (".zip", ".jar"):
        with zipfile.ZipFile(pack) as z:
            for name in z.namelist():
                parts = name.split("/")
                if parts and parts[0] == "data":
                    parts = parts[1:]
                if len(parts) >= 3 and parts[1] in ("loot_table", "loot_tables") \
                        and name.endswith(".json"):
                    out.add("%s:%s" % (parts[0], "/".join(parts[2:])[:-5]))
    return out


def run(cfg):
    out = Path(cfg["output"])
    data_dir = out / "data"
    report = Report("validate", out)
    errors = []
    warns = Counter()
    tiers = TierTable.from_csv(cfg["tier_csv"])

    guns = GunRegistry()
    for root in cfg["gunpack_roots"]:
        guns.add_pack(root)
    guns.build_ammo()

    n_files = 0
    n_raw = 0
    n_parse_fail = 0
    n_guns = 0
    bad_ids = Counter()
    bad_ammo = Counter()
    bad_count = Counter()
    decor = Counter()
    full_parse = bool((cfg.get("validate") or {}).get("full_parse", False))
    cages = 0
    cages_no_eject = 0
    vaults = 0
    vaults_no_lt = 0
    unrated_no_eject = 0
    unrated_vaults_no_lt = 0
    loot_refs = Counter()

    # 引用检查要覆盖本链自己生成的表命名空间（combo108:spawner/*），
    # 不能只扫 lootcombo:（2026-12-15 审计发现 G2：旧正则漏掉新 eject 表）。
    ref_ns = {"lootcombo", (cfg["rules"]["trial_spawner"] or {}).get("spawner_table_ns", "combo108")}
    ref_re = re.compile(("(%s):[A-Za-z0-9_/]+" % "|".join(sorted(ref_ns))).encode())

    for fp in sorted(data_dir.rglob("*.nbt")):
        raw = fp.read_bytes()
        n_files += 1
        if raw[:2] != b"\x1f\x8b":
            n_raw += 1
            errors.append("RAW(未 gzip): %s" % fp.relative_to(data_dir).as_posix())
            continue
        try:
            dec, _ = nbtio.decode(raw)
        except Exception as exc:
            n_parse_fail += 1
            errors.append("解压失败: %s (%s)" % (fp.relative_to(data_dir).as_posix(), exc))
            continue
        for m in ref_re.finditer(dec):
            loot_refs[m.group().decode()] += 1
        if not full_parse and not any(k in dec for k in
                                      (b"modern_kinetic_gun", b"trial_spawner", b"minecraft:vault")):
            continue
        try:
            nf = nbtio.load_bytes(raw)
        except Exception as exc:
            n_parse_fail += 1
            errors.append("解析失败: %s (%s)" % (fp.relative_to(data_dir).as_posix(), exc))
            continue

        rel = fp.relative_to(data_dir).as_posix()
        ns, path = split_structure_rel(rel)
        tier, _, _ = tiers.match(ns, path) if ns is not None else (None, None, 0)
        unrated = tier is None
        for comp in _walk_gun_holders(nf):
            n_guns += 1
            gid, count, barrel = entities.gun_state(comp)
            if gid not in guns.index:
                bad_ids[gid] += 1
                continue
            if gid not in guns.ammo:
                bad_ammo[gid] += 1
                continue
            if count + barrel > guns.ammo[gid]:
                bad_count[gid] += 1
            if not entities.can_arm(comp, set(cfg["rules"]["arm"].get("extra_mobs", [])),
                                    cfg["rules"]["arm"].get("include_mod_mobs", True)):
                decor[entities.entity_id(comp) or "?"] += 1

        if b"trial_spawner" in dec:
            for bnbt in nbtio.spawner_block_nbt(nf, names=("minecraft:trial_spawner",)):
                cages += 1
                has = False
                for key in ("normal_config", "ominous_config"):
                    cfg_tag = bnbt.get(key)
                    if cfg_tag is not None and hasattr(cfg_tag, "keys"):
                        lst = cfg_tag.get("loot_tables_to_eject")
                        if lst is not None and hasattr(lst, "tags") and lst.tags:
                            has = True
                lst = bnbt.get("loot_tables_to_eject")
                if (lst is not None and hasattr(lst, "tags") and lst.tags) or has:
                    continue
                if unrated:
                    unrated_no_eject += 1
                else:
                    cages_no_eject += 1
        if b"minecraft:vault" in dec:
            for vault in nbtio.vault_block_nbt(nf):
                vaults += 1
                config = vault.get("config")
                lt = config.get("loot_table") if config is not None and hasattr(config, "get") else None
                if lt is None or not getattr(lt, "value", ""):
                    if unrated:
                        unrated_vaults_no_lt += 1
                    else:
                        vaults_no_lt += 1

    if bad_ids:
        errors.append("未注册 GunId: %s" % dict(bad_ids))
    if bad_ammo:
        errors.append("查不到弹匣的 GunId: %s" % dict(bad_ammo))
    if bad_count:
        errors.append("弹匣超过该枪容量: %s" % dict(bad_count))
    if decor:
        errors.append("非生物被写枪: %s" % dict(decor))
    if cages_no_eject:
        errors.append("trial_spawner 无 eject: %d" % cages_no_eject)
    if vaults_no_lt:
        errors.append("vault 无 loot_table: %d" % vaults_no_lt)

    ref_pack = (cfg.get("chests") or {}).get("reference_pack")
    # 始终校验：已知表 = 本输出包自带的表 ∪ 可选 reference_pack。
    # （2026-12-15 审计 G2 的修复永久化：旧实现只在配了 reference_pack 时检查，
    #   且已知表集不含输出包自身；纯数据内容包把 lootcombo 基线装进 data/ 后，
    #   自己就是检查对象。）
    known = _loot_ids(data_dir)
    if ref_pack:
        known |= _loot_ids(ref_pack)
    missing_refs = sorted(r for r in loot_refs if r not in known)
    if missing_refs:
        errors.append("引用了 loot 包里不存在的表: %s" % missing_refs[:20])
    report.add("loot_refs_unique", len(loot_refs))
    report.add("loot_ref_pack", str(ref_pack) if ref_pack else None)
    report.add("loot_tables_known", len(known))
    report.add("missing_loot_refs", missing_refs[:50])

    report.add("files", n_files)
    report.add("raw", n_raw)
    report.add("parse_fail", n_parse_fail)
    report.add("guns", n_guns)
    report.add("bad_gun_ids", dict(bad_ids))
    report.add("bad_ammo", dict(bad_ammo))
    report.add("bad_ammo_count", dict(bad_count))
    report.add("decor_armed", dict(decor))
    report.add("cages", cages)
    report.add("cages_no_eject", cages_no_eject)
    report.add("vaults", vaults)
    report.add("vaults_no_loot_table", vaults_no_lt)
    report.add("unrated_trial_spawners_without_eject", unrated_no_eject)
    report.add("unrated_vaults_without_loot_table", unrated_vaults_no_lt)
    report.add("utf8_lenient_decodes", nbtio.sanitized_hits)
    report.add("errors", errors)
    for e in errors:
        report.log("ERROR: " + e)
    report.log("校验: %d 文件 / %d 枪 / %d 笼 / %d 宝库 / 错误 %d" %
               (n_files, n_guns, cages, vaults, len(errors)))
    if errors:
        raise SystemExit("校验失败，见 _reports/validate.log")
    return report