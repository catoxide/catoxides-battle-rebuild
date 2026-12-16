# -*- coding: utf-8 -*-
"""阶段 2：结构修复（gzip、idas processor、空笼补实体）。

证据：
- v8.2-preview1：106 个 NBT 以 RAW 写入，试炼刷怪笼在游戏内消失 → 全部 gzip。
- Bug#4 第八节：idas `spawner_randomizing_processor` 在放置时覆盖笼内实体，
  数据包预置的枪会被抹掉；需覆盖 processor_list 去掉该 processor。
- 去掉随机化后，原本“空笼”必须补 SpawnData/SpawnPotentials，否则不刷怪。
"""
import json
import re
import zipfile
from pathlib import Path

from nbt import nbt

from .. import jsonlen, nbtio
from ..report import Report


def _idas_jar(mods_dir, pattern):
    hits = sorted(Path(mods_dir).glob(pattern))
    return hits[0] if hits else None


def _load_spawner_configs(jar):
    out = {}
    with zipfile.ZipFile(jar) as z:
        for name in z.namelist():
            if "integrated_structure_spawners/" in name and name.endswith(".json"):
                sid = name.rsplit("/", 1)[-1][:-5]
                data = jsonlen.loads(z.read(name).decode("utf-8"))
                out[sid] = [(m["name"], int(m.get("weight", 1))) for m in data.get("mobs", [])]
    return out


def _patch_processors(jar, out_data, report):
    patched = []
    with zipfile.ZipFile(jar) as z:
        for name in sorted(z.namelist()):
            if not name.endswith(".json") or "processor_list" not in name:
                continue
            try:
                data = jsonlen.loads(z.read(name).decode("utf-8"))
            except Exception:
                continue
            procs = data.get("processors") or []
            keep = []
            sids = []
            for p in procs:
                ptype = str(p.get("processor_type", ""))
                if "spawner_randomizing_processor" in ptype:
                    sid = p.get("integrated_api_spawner_resourcelocation")
                    if sid:
                        sids.append(str(sid).split(":")[-1])
                else:
                    keep.append(p)
            if len(keep) == len(procs):
                continue
            data["processors"] = keep
            # jar 内条目名自带 `data/` 前缀；out_data 已经是包的 data 根，
            # 直接拼会出现 data/data/<ns>/...（2026-12-15 审计发现：21 个
            # idas processor 补丁因此没落在游戏会读的位置 → idas 笼子随机化
            # 覆盖预置实体，对应聊天里的「idas 全部笼子未替换」）。
            rel_name = name[5:] if name.startswith("data/") else name
            dst = out_data / rel_name
            dst.parent.mkdir(parents=True, exist_ok=True)
            dst.write_text(json.dumps(data, indent=1, ensure_ascii=False), encoding="utf-8")
            parent = name.rsplit("/", 2)[-2]
            stem = name.rsplit("/", 1)[-1][:-5]
            hint = parent if parent != "processor_list" else (
                stem[:-10] if stem.endswith("_processor") else stem)
            patched.append((name, sids, hint))
    report.add("patched_processors", len(patched))
    for name, sids, hint in patched:
        report.log("processor 去随机化: %s -> %s (hint=%s)" %
                   (name, ", ".join(sids) or "?", hint))
    return patched


def _norm(s):
    return re.sub(r"[^a-z0-9]+", "_", s.lower())


def _dirs_for_name(data_dir, namespace, name, overrides):
    if name in overrides:
        return [data_dir / namespace / "structure" / d for d in overrides[name]]
    root = data_dir / namespace / "structure"
    if not root.is_dir():
        return []
    target = _norm(name)
    exact = []
    fuzzy = []
    for d in root.iterdir():
        if not d.is_dir():
            continue
        cand = _norm(d.name)
        if cand == target:
            exact.append(d)
        elif len(target) >= 5 and target in cand:
            fuzzy.append(d)
    return exact or fuzzy


def _entity_ids(bnbt):
    ids = []

    def take(comp):
        eid = nbtio.sval(comp, "id")
        if eid:
            ids.append(eid)

    sd = bnbt.get("SpawnData")
    if sd is not None and hasattr(sd, "keys"):
        take(sd.get("entity"))
    for key in ("SpawnPotentials", "spawn_potentials"):
        lst = bnbt.get(key)
        if lst is not None and hasattr(lst, "tags"):
            for pot in lst.tags:
                data = pot.get("data") if hasattr(pot, "get") else None
                if data is not None and hasattr(data, "keys"):
                    take(data.get("entity"))
    for cfg_key in ("normal_config", "ominous_config"):
        cfg = bnbt.get(cfg_key)
        if cfg is not None and hasattr(cfg, "keys"):
            lst = cfg.get("spawn_potentials")
            if lst is not None and hasattr(lst, "tags"):
                for pot in lst.tags:
                    data = pot.get("data") if hasattr(pot, "get") else None
                    if data is not None and hasattr(data, "keys"):
                        take(data.get("entity"))
    return ids


def _fill_spawner(bnbt, mobs):
    sd = bnbt.get("SpawnData")
    if sd is None or not hasattr(sd, "keys"):
        sd = nbt.TAG_Compound()
        bnbt["SpawnData"] = sd
    ent0 = nbt.TAG_Compound()
    ent0["id"] = nbt.TAG_String(mobs[0][0])
    sd["entity"] = ent0
    sp = nbt.TAG_List(type=nbt.TAG_Compound)
    bnbt["SpawnPotentials"] = sp
    for eid, weight in mobs:
        pot = nbt.TAG_Compound()
        data = nbt.TAG_Compound()
        ent = nbt.TAG_Compound()
        ent["id"] = nbt.TAG_String(eid)
        data["entity"] = ent
        pot["data"] = data
        pot["weight"] = nbt.TAG_Int(weight)
        sp.tags.append(pot)


def _fill_empty(data_dir, namespace, targets, overrides, report):
    filled_files = 0
    filled_cages = 0
    seen_dirs = set()
    for hint, sid, mobs in targets:
        if not mobs:
            continue
        dirs = _dirs_for_name(data_dir, namespace, hint, overrides)
        if not dirs:
            dirs = _dirs_for_name(data_dir, namespace, sid, overrides)
        for d in dirs:
            if d in seen_dirs:
                continue
            seen_dirs.add(d)
            for fp in sorted(d.glob("*.nbt")):
                raw = fp.read_bytes()
                dec, _ = nbtio.decode(raw)
                if b"SpawnData" not in dec and b"spawn_potentials" not in dec:
                    continue
                nf = nbtio.load_bytes(raw)
                changed = 0
                for bnbt in nbtio.spawner_block_nbt(nf):
                    if _entity_ids(bnbt):
                        continue
                    _fill_spawner(bnbt, mobs)
                    changed += 1
                if changed:
                    nbtio.save(fp, nf)
                    filled_files += 1
                    filled_cages += changed
    report.add("filled_spawner_files", filled_files)
    report.add("filled_spawner_cages", filled_cages)
    report.log("空笼补实体: %d 文件 / %d 笼" % (filled_files, filled_cages))


def run(cfg):
    out = Path(cfg["output"])
    data_dir = out / "data"
    report = Report("repair", out)

    raw_fixed = 0
    for p in data_dir.rglob("*.nbt"):
        if nbtio.gzip_in_place(p):
            raw_fixed += 1
    report.add("raw_nbt_gzipped", raw_fixed)
    report.log("未压缩 NBT 转 gzip: %d" % raw_fixed)

    idas = cfg["rules"]["idas"]
    if idas.get("enabled", True):
        jar = _idas_jar(cfg["mods_dir"], idas.get("jar_glob", "*idas*.jar"))
        if jar is None:
            report.log("未找到 idas jar，跳过 processor 修复")
        else:
            patched = _patch_processors(jar, data_dir, report)
            spawners = _load_spawner_configs(jar)
            targets = []
            for _, sids, hint in patched:
                for sid in sids:
                    if sid in spawners:
                        targets.append((hint, sid, spawners[sid]))
            _fill_empty(data_dir, "idas", targets, idas.get("spawner_dir_map", {}), report)
    return report