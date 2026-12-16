# -*- coding: utf-8 -*-
"""阶段 6：打包。

证据：v8.0-preview1 修复“打包路径反斜杠 → Minecraft 资源加载失败”。
这里统一用 posix 路径，并强制 `_reports/` 不进包。
"""
import json
import zipfile
from pathlib import Path

from ..report import Report


def run(cfg):
    out = Path(cfg["output"])
    pkg = cfg["package"]
    report = Report("package", out)

    # target=contentpack：输出目录就是 ContentPack 源根（data/ + MANIFEST.MF），
    # jar 交给共享构建 `gradlew :packs:<Module-Name>:contentpackJar`。
    if pkg.get("target", "zip") == "contentpack":
        attrs = {}
        manifest_path = out / "MANIFEST.MF"
        if manifest_path.is_file():
            for line in manifest_path.read_text(encoding="utf-8").splitlines():
                line = line.strip()
                if not line or line.startswith("#") or ":" not in line:
                    continue
                k, v = line.split(":", 1)
                attrs[k.strip()] = v.strip()
        errs = []
        if attrs.get("Module-Type") != "contentpack":
            errs.append("MANIFEST.MF 缺 Module-Type: contentpack")
        if not attrs.get("Module-Name"):
            errs.append("MANIFEST.MF 缺 Module-Name")
        if "Module-Entry" in attrs:
            errs.append("纯数据内容包不应声明 Module-Entry")
        data_dir = out / "data"
        if not data_dir.is_dir():
            errs.append("缺少 data/ 目录")
        files = [p for p in data_dir.rglob("*") if p.is_file()] if data_dir.is_dir() else []
        nbt = sum(1 for p in files if p.suffix == ".nbt")
        report.add("target", "contentpack")
        report.add("module", attrs.get("Module-Name"))
        report.add("version", attrs.get("Module-Version"))
        report.add("entries", len(files))
        report.add("nbt", nbt)
        report.add("errors", errs)
        if errs:
            for e in errs:
                report.log("ERROR: " + e)
            raise SystemExit("内容包源校验失败")
        report.log("内容包源: %s v%s（%d 文件 / %d NBT）；jar 用 `gradlew :packs:%s:contentpackJar` 构建" %
                   (attrs.get("Module-Name"), attrs.get("Module-Version"), len(files), nbt,
                    attrs.get("Module-Name")))
        return report

    mcmeta = {"pack": {
        "pack_format": int(pkg.get("pack_format", 48)),
        "description": pkg.get("description", "NBT override pack"),
    }}
    (out / "pack.mcmeta").write_text(json.dumps(mcmeta, ensure_ascii=False, indent=2), encoding="utf-8")

    zip_path = Path(pkg.get("zip") or (str(out) + ".zip"))
    if not zip_path.is_absolute():
        zip_path = out.parent / zip_path
    zip_path.parent.mkdir(parents=True, exist_ok=True)

    entries = []
    for p in sorted(out.rglob("*")):
        if not p.is_file():
            continue
        rel = p.relative_to(out).as_posix()
        if rel.startswith("_reports/"):
            continue
        entries.append((rel, p))

    with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for rel, p in entries:
            info = zipfile.ZipInfo(rel, date_time=(1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            z.writestr(info, p.read_bytes())

    nbt = sum(1 for rel, _ in entries if rel.endswith(".nbt"))
    report.add("zip", str(zip_path))
    report.add("entries", len(entries))
    report.add("nbt", nbt)
    report.add("bytes", zip_path.stat().st_size)
    report.log("打包: %s（%d 条目 / %d NBT / %.1f MB）" %
               (zip_path.name, len(entries), nbt, zip_path.stat().st_size / 1048576))
    return report