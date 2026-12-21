# -*- coding: utf-8 -*-
"""配置加载。路径支持相对配置文件所在目录。"""
import json
from pathlib import Path

DEFAULTS = {
    "exclude_namespaces": ["minecraft"],
    "output": "out",
    "reports_dir": None,
    "gunpack_roots": [],
    "gun_tiers_file": None,
    "content": {"baseline_dirs": []},
    "rules": {
        "trial_spawner": {
            "spawner_table_ns": "combo108",
            "basic_table_pattern": "lootcombo:material/t{t}_basic",
            "t6_pool_table": "combo108:spawner/t6_loot_pool",
            "key_name_markers": ["trial_key", "_key"],
        },
        "vault": {
            "loot_table_pattern": "lootcombo:material/t{t}_loot",
            "t6_targets": [],
        },
        "arm": {
            "min_structure_tier": 1,
            "gun_tier_offset": -1,
            "preload_barrel": False,
            "include_mod_mobs": True,
            "extra_mobs": [],
            "t2_fire_mode": "SEMI",
            "fire_mode": "AUTO",
            "seed": 42,
            "heavy": [],
            "sniper": [],
            "lmg": [],
        },
        "idas": {
            "jar_glob": "*idas*.jar",
            "enabled": True,
        },
    },
    "package": {
        "pack_format": 48,
        "description": "NBT override pack",
    },
}


def _merge(base, over):
    out = dict(base)
    for k, v in (over or {}).items():
        if isinstance(v, dict) and isinstance(out.get(k), dict):
            out[k] = _merge(out[k], v)
        else:
            out[k] = v
    return out


def load(path, overrides=None):
    path = Path(path).resolve()
    data = json.loads(path.read_text(encoding="utf-8"))
    cfg = _merge(DEFAULTS, data)
    base = path.parent

    def resolve(p):
        if p is None:
            return None
        p = Path(p)
        return p.resolve() if p.is_absolute() else (base / p).resolve()

    for key in ("instance", "mods_dir", "output", "reports_dir", "tier_csv", "gun_tiers_file"):
        if key in cfg:
            cfg[key] = resolve(cfg[key])
    cfg["gunpack_roots"] = [resolve(p) for p in cfg.get("gunpack_roots", [])]
    content = cfg.get("content") or {}
    content["baseline_dirs"] = [str(resolve(p)) for p in (content.get("baseline_dirs") or [])]
    cfg["content"] = content
    chests = cfg.get("chests") or {}
    if chests.get("mapping_file"):
        chests["mapping_file"] = str(resolve(chests["mapping_file"]))
    if chests.get("worth_map_file"):
        chests["worth_map_file"] = str(resolve(chests["worth_map_file"]))
    cfg["chests"] = chests
    if overrides:
        cfg = _merge(cfg, overrides)
        for key in ("output",):
            if cfg.get(key) is not None:
                cfg[key] = Path(cfg[key]).resolve()
    cfg["_config_path"] = path
    from . import report as reportmod
    reportmod.set_reports_root(cfg.get("reports_dir"))
    return cfg