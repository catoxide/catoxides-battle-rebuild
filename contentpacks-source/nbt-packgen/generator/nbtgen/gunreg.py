# -*- coding: utf-8 -*-
"""枪械注册表：GunId -> 弹匣容量。

关键坑（2026-08-07 质检 Bug#3 + v8.2 实测）：
- 注册名来自 `data/<ns>/index/guns/<path>.json`，不是目录名猜的；
- 枪包 index 的 `data` 字段可以指向**别的**枪数据（ccrp:m110 -> ccrp:sr25_data），
  弹匣必须按 index.data 解析，不能假设 `<id>_data.json`。
"""
import zipfile
from pathlib import Path

from . import jsonlen


def _iter_json(root, needle):
    """root 是目录或 zip/jar；yield (virtual_path, loader)。"""
    root = Path(root)
    if root.is_dir():
        for p in root.rglob("*.json"):
            rel = p.relative_to(root).as_posix()
            if needle in rel:
                yield rel, (lambda p=p: jsonlen.loads(p.read_text(encoding="utf-8")))
    elif root.suffix.lower() in (".zip", ".jar"):
        with zipfile.ZipFile(root) as z:
            for name in z.namelist():
                if name.endswith(".json") and needle in name:
                    yield name, (lambda n=name, z=z: jsonlen.loads(z.read(n).decode("utf-8")))


class GunRegistry:
    def __init__(self):
        self.index = {}            # GunId -> index json
        self.data = {}             # (ns, path) -> gun data json
        self.ammo = {}             # GunId -> ammo_amount
        self.ammo_source = {}      # GunId -> 数据来源标签

    def add_pack(self, root):
        root = Path(root)
        if not root.exists():
            raise FileNotFoundError("枪包不存在: %s" % root)
        added_index = 0
        added_data = 0
        for rel, load in _iter_json(root, "/index/guns/"):
            parts = rel.split("/")
            if len(parts) < 5 or parts[0] != "data" or parts[2] != "index":
                continue
            ns = parts[1]
            path = "/".join(parts[4:])[:-5]
            gid = "%s:%s" % (ns, path)
            try:
                self.index[gid] = load()
                added_index += 1
            except Exception as exc:
                raise ValueError("坏枪索引 %s: %s" % (rel, exc))
        for rel, load in _iter_json(root, "/data/guns/"):
            parts = rel.split("/")
            if len(parts) < 5 or parts[0] != "data" or parts[2] != "data":
                continue
            ns = parts[1]
            path = "/".join(parts[4:])[:-5]
            try:
                self.data[(ns, path)] = load()
                added_data += 1
            except Exception as exc:
                raise ValueError("坏枪数据 %s: %s" % (rel, exc))
        return added_index, added_data

    def build_ammo(self):
        for gid, idx in self.index.items():
            ref = idx.get("data")
            src = None
            if isinstance(ref, str) and ":" in ref:
                rns, rpath = ref.split(":", 1)
                if (rns, rpath) in self.data:
                    src = (rns, rpath)
            if src is None:
                ns, path = gid.split(":", 1)
                stem = path.rsplit("/", 1)[-1]
                for cand in ((ns, stem + "_data"), (ns, path)):
                    if cand in self.data:
                        src = cand
                        break
            if src is None:
                continue
            val = self.data[src].get("ammo_amount")
            if isinstance(val, int) and val > 0:
                self.ammo[gid] = val
                self.ammo_source[gid] = "%s:%s" % src

    def check(self, gun_ids):
        missing = sorted(g for g in gun_ids if g not in self.index)
        no_ammo = sorted(g for g in gun_ids if g in self.index and g not in self.ammo)
        return missing, no_ammo