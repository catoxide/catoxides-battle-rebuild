# -*- coding: utf-8 -*-
"""阶段 4：给怪装枪。

口径（v7.4 + v7.17 + 本轮修正）：
- 枪 tier = 结构 tier - 1；结构 T0 不武装，结构 T1 起武装（T1→枪 T0）；
- 重武器永不出现；T2/T3 无狙击/轻机枪；T4 无狙击；
- T2 强制 SEMI，其余 AUTO；
- 刷怪笼（普通 + trial 四种路径）+ 结构里直接放置的实体 + Passengers 递归；
- 只允许生物（Bug#4）；主手换枪保留副手；
- **弹匣 = 该枪 ammo_amount**（v8.2 写死 30 的教训），上膛位默认不额外给。
"""
import json
import random
from pathlib import Path

from .. import entities, nbtio
from ..gunreg import GunRegistry
from ..report import Report
from ..tiers import TierTable, split_structure_rel, tier_num


def load_gun_tiers(path):
    data = json.loads(Path(path).read_text(encoding="utf-8"))
    flat = {}
    for tier, ids in data["tiers"].items():
        for gid in ids:
            flat[gid] = tier
    return flat, data


def _spawner_entities(bnbt):
    sd = bnbt.get("SpawnData")
    if sd is not None and hasattr(sd, "keys"):
        ent = sd.get("entity")
        if ent is not None and hasattr(ent, "keys"):
            yield ent
    lists = []
    for key in ("SpawnPotentials", "spawn_potentials"):
        tag = bnbt.get(key)
        if tag is not None and hasattr(tag, "tags"):
            lists.append(tag)
    for cfg_key in ("normal_config", "ominous_config"):
        cfg = bnbt.get(cfg_key)
        if cfg is not None and hasattr(cfg, "keys"):
            tag = cfg.get("spawn_potentials")
            if tag is not None and hasattr(tag, "tags"):
                lists.append(tag)
    for lst in lists:
        for pot in lst.tags:
            data = pot.get("data") if hasattr(pot, "get") else None
            if data is not None and hasattr(data, "keys"):
                ent = data.get("entity")
                if ent is not None and hasattr(ent, "keys"):
                    yield ent


class Armer:
    def __init__(self, cfg, guns, gun_tier):
        self.cfg = cfg
        self.rules = cfg["rules"]["arm"]
        self.guns = guns
        self.gun_tier = gun_tier
        self.rng = random.Random(self.rules.get("seed", 42))
        self.stats = {"armed": 0, "files": 0, "by_tier": {}, "by_gun": {}, "skipped": 0}

    def choices(self, structure_tier):
        g = tier_num(structure_tier) + int(self.rules.get("gun_tier_offset", -1))
        g = max(0, g)
        tier = "T%d" % g
        cand = [gid for gid, t in self.gun_tier.items() if t == tier]
        heavy = set(self.rules.get("heavy", []))
        sniper = set(self.rules.get("sniper", []))
        lmg = set(self.rules.get("lmg", []))
        cand = [gid for gid in cand if gid not in heavy]
        st = tier_num(structure_tier)
        if st in (2, 3):
            cand = [gid for gid in cand if gid not in sniper and gid not in lmg]
        elif st == 4:
            cand = [gid for gid in cand if gid not in sniper]
        return cand

    def arm_one(self, comp, structure_tier, cand):
        if not entities.can_arm(
                comp,
                extra_mobs=set(self.rules.get("extra_mobs", [])),
                include_mod_mobs=self.rules.get("include_mod_mobs", True)):
            return False
        if entities.has_gun(comp):
            return False
        gun_id = self.rng.choice(cand)
        ammo = self.guns.ammo[gun_id]
        mode = (self.rules.get("t2_fire_mode", "SEMI")
                if tier_num(structure_tier) == 2 else self.rules.get("fire_mode", "AUTO"))
        entities.arm_entity(comp, gun_id, ammo, mode, self.rules.get("preload_barrel", False))
        self.stats["armed"] += 1
        self.stats["by_gun"][gun_id] = self.stats["by_gun"].get(gun_id, 0) + 1
        self.stats["by_tier"][structure_tier] = self.stats["by_tier"].get(structure_tier, 0) + 1
        return True

    def arm_graph(self, comp, structure_tier, cand):
        n = 1 if self.arm_one(comp, structure_tier, cand) else 0
        for p in entities.iter_passengers(comp):
            n += self.arm_graph(p, structure_tier, cand)
        return n


def run(cfg):
    out = Path(cfg["output"])
    data_dir = out / "data"
    report = Report("arm", out)

    tiers = TierTable.from_csv(cfg["tier_csv"])
    gun_tier, gun_meta = load_gun_tiers(cfg["gun_tiers_file"])
    arules = cfg["rules"]["arm"]
    for key in ("heavy", "sniper", "lmg"):
        if not arules.get(key):
            arules[key] = list(gun_meta.get(key, []))

    guns = GunRegistry()
    for root in cfg["gunpack_roots"]:
        guns.add_pack(root)
    guns.build_ammo()
    missing, no_ammo = guns.check(gun_tier.keys())
    heavy = set(cfg["rules"]["arm"].get("heavy", []))
    no_ammo = [g for g in no_ammo if g not in heavy]
    report.add("registered_guns", len(guns.index))
    report.add("missing_gun_ids", missing)
    report.add("guns_without_ammo", no_ammo)
    if missing:
        raise SystemExit("gun_tiers 里有未注册枪: %s" % ", ".join(missing))
    if no_ammo:
        raise SystemExit("gun_tiers 里有查不到弹匣的枪: %s" % ", ".join(no_ammo))
    report.log("枪注册表: %d 把，tier 表 %d 把，弹匣全部可解析" % (len(guns.index), len(gun_tier)))

    armer = Armer(cfg, guns, gun_tier)
    min_tier = int(cfg["rules"]["arm"].get("min_structure_tier", 2))
    files = 0
    for fp in sorted(data_dir.rglob("*.nbt")):
        rel = fp.relative_to(data_dir).as_posix()
        ns, path = split_structure_rel(rel)
        if ns is None:
            continue
        tier, _, _ = tiers.match(ns, path)
        if tier is None or tier_num(tier) < min_tier:
            continue
        raw = fp.read_bytes()
        dec, _ = nbtio.decode(raw)
        if b"SpawnData" not in dec and b"spawn_potentials" not in dec \
                and b"Passengers" not in dec and b"entities" not in dec:
            continue
        cand = armer.choices(tier)
        if not cand:
            continue
        nf = nbtio.load_bytes(raw)
        before = armer.stats["armed"]
        for bnbt in nbtio.spawner_block_nbt(nf):
            for ent in _spawner_entities(bnbt):
                armer.arm_graph(ent, tier, cand)
        ents = nf.get("entities")
        if ents is not None and hasattr(ents, "tags"):
            for entry in ents.tags:
                ent = entry.get("nbt") if hasattr(entry, "get") else None
                if ent is not None and hasattr(ent, "keys"):
                    armer.arm_graph(ent, tier, cand)
        if armer.stats["armed"] > before:
            nbtio.save(fp, nf)
            files += 1

    armer.stats["files"] = files
    report.add("arm", armer.stats)
    report.log("武装: %d 个实体 / %d 文件" % (armer.stats["armed"], files))
    report.log("按结构 tier: %s" % armer.stats["by_tier"])
    return report