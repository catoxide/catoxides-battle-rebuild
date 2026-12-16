# -*- coding: utf-8 -*-
"""20261214（目标实例）与标定表的双向比对：
  A. 已删 mod：20260714 有、20261214 没有的命名空间（标定表已剔除，列出来备查）
  B. 新增 mod：20261214 有、20260714 没有的命名空间 —— 标定表零覆盖，需要新标定
  C. 实例里有 mod 但标定表没有任何建筑行的命名空间（含 B 与共同但漏标记者）

口径：命名空间存活 = 实例 mods 里至少一个 jar 含 data/<ns>/ 条目；
「NBT 数」= 该 ns 在 jar 里 data/<ns>/ 下的 .nbt 文件数（结构模板）。
结果写入 BUILDING_CALIBRATION_20261215.xlsx 第三张工作表「实例比对」。
"""
import csv
import zipfile
from pathlib import Path

from openpyxl import load_workbook
from openpyxl.styles import Font, PatternFill

HERE = Path(__file__).resolve().parent
MODS_0714 = Path(r"D:\喵喵\PCL\.minecraft\versions\20260714\mods")
MODS_214 = Path(r"D:\喵喵\PCL\.minecraft\versions\20261214\mods")
XLSX = HERE / "BUILDING_CALIBRATION_20261215_v2.xlsx"
TIER_CSV = HERE / "BUILDING_TIER_pruned_20261215.csv"
PAIRS_CSV = HERE / "BUILDING_CHEST_PAIRS_pruned_20261215.csv"
TIER_CSV_FULL = Path(r"D:\喵喵\PCL\.minecraft\versions\20260714\temp\export_final\building_tier.csv")
REPORT = HERE / "INSTANCE_COMPARE_20261214.md"


def scan(mods_dir: Path):
    """{ns: {'jars': set(), 'nbt': int}}"""
    out = {}
    for jar in sorted(mods_dir.glob("*.jar")):
        try:
            with zipfile.ZipFile(jar) as zf:
                per = {}
                for name in zf.namelist():
                    if not name.startswith("data/"):
                        continue
                    parts = name.split("/", 2)
                    if len(parts) < 2 or not parts[1]:
                        continue
                    ns = parts[1]
                    e = per.setdefault(ns, 0)
                    if name.endswith(".nbt"):
                        per[ns] = e + 1
        except zipfile.BadZipFile:
            continue
        for ns, nbt in per.items():
            rec = out.setdefault(ns, {"jars": set(), "nbt": 0})
            rec["jars"].add(jar.name)
            rec["nbt"] += nbt
    return out


def count_rows(path: Path, ns: str):
    n = 0
    with path.open(encoding="utf-8-sig", newline="") as f:
        for r in csv.DictReader(f):
            b = r.get("building", "")
            if b.split(":", 1)[0] == ns:
                n += 1
    return n


def main():
    s0714 = scan(MODS_0714)
    s214 = scan(MODS_214)

    # 标定表覆盖的 ns（裁剪后 CSV 的 building ns）
    calib_ns = set()
    with TIER_CSV.open(encoding="utf-8-sig", newline="") as f:
        for r in csv.DictReader(f):
            calib_ns.add(r["building"].split(":", 1)[0])

    removed = sorted(set(s0714) - set(s214))
    added = sorted(set(s214) - set(s0714))
    common = sorted(set(s0714) & set(s214))
    uncovered_in_214 = sorted(ns for ns in s214 if ns not in calib_ns and ns != "minecraft")

    lines = []
    lines.append("# 20261214（目标实例）× 标定表 双向比对")
    lines.append("")
    lines.append(f"> 20260714: {len(s0714)} 个 data 命名空间 / 20261214: {len(s214)} 个。")
    lines.append(f"> 标定表（裁剪后）覆盖 {len(calib_ns)} 个建筑命名空间。")
    lines.append("")
    lines.append(f"## A. 已删 mod（20260714 有、20261214 没有）：{len(removed)} 个 ns")
    lines.append("")
    lines.append("| 命名空间 | 原 jar（20260714） | 原评级表行数 | 原 pairs 行数 |")
    lines.append("|---|---|---|---|")
    for ns in removed:
        jars = ", ".join(sorted(s0714[ns]["jars"]))
        rt = count_rows(TIER_CSV_FULL, ns)
        rp = count_rows(HERE.parent / "analysis" / "_tmp_pairs_full.csv", ns) if False else ""
        lines.append(f"| {ns} | {jars} | {rt} | （见裁剪报告） |")
    lines.append("")
    lines.append(f"## B. 新增 mod（20261214 有、20260714 没有）：{len(added)} 个 ns —— 标定零覆盖")
    lines.append("")
    lines.append("| 命名空间 | jar（20261214） | NBT 文件数 | 标定表覆盖 |")
    lines.append("|---|---|---|---|")
    for ns in added:
        jars = ", ".join(sorted(s214[ns]["jars"]))
        lines.append(f"| {ns} | {jars} | {s214[ns]['nbt']} | {'有' if ns in calib_ns else '**无**'} |")
    lines.append("")
    lines.append(f"## C. 20261214 里有 mod、但标定表没有任何建筑行：{len(uncovered_in_214)} 个 ns")
    lines.append("")
    lines.append("| 命名空间 | jar（20261214） | NBT 文件数 | 属于新增 mod |")
    lines.append("|---|---|---|---|")
    added_set = set(added)
    for ns in uncovered_in_214:
        jars = ", ".join(sorted(s214[ns]["jars"]))
        lines.append(f"| {ns} | {jars} | {s214[ns]['nbt']} | {'是' if ns in added_set else '否'} |")
    lines.append("")
    REPORT.write_text("\n".join(lines), encoding="utf-8")

    # ---------- 写入 Excel 第三张工作表 ----------
    wb = load_workbook(XLSX)
    name = "实例比对"
    if name in wb.sheetnames:
        del wb[name]
    ws = wb.create_sheet(name)
    bold = Font(bold=True)
    sec_fill = PatternFill("solid", fgColor="D9E1F2")

    def section(title, header, rows):
        ws.append([])
        ws.append([title])
        ws.cell(row=ws.max_row, column=1).font = Font(bold=True, size=12)
        ws.cell(row=ws.max_row, column=1).fill = sec_fill
        ws.append(header)
        hr = ws.max_row
        for c in range(1, len(header) + 1):
            ws.cell(row=hr, column=c).font = bold
        for r in rows:
            ws.append(r)

    section(f"A. 已删 mod（20260714 有、20261214 没有）：{len(removed)} 个",
            ["命名空间", "原 jar（20260714）", "原评级表行数"],
            [[ns, ", ".join(sorted(s0714[ns]["jars"])), count_rows(TIER_CSV_FULL, ns)] for ns in removed])
    section(f"B. 新增 mod（20261214 有、20260714 没有）：{len(added)} 个 —— 标定零覆盖",
            ["命名空间", "jar（20261214）", "NBT 文件数", "标定表覆盖"],
            [[ns, ", ".join(sorted(s214[ns]["jars"])), s214[ns]["nbt"],
              "有" if ns in calib_ns else "无"] for ns in added])
    section(f"C. 20261214 有 mod 但标定表无建筑行：{len(uncovered_in_214)} 个",
            ["命名空间", "jar（20261214）", "NBT 文件数", "属于新增 mod"],
            [[ns, ", ".join(sorted(s214[ns]["jars"])), s214[ns]["nbt"],
              "是" if ns in added_set else "否"] for ns in uncovered_in_214])
    for col, w in zip("ABCD", (34, 60, 12, 12)):
        ws.column_dimensions[col].width = w
    wb.save(XLSX)

    print(f"已删 ns: {len(removed)} -> {[ns for ns in removed]}")
    print(f"新增 ns: {len(added)}")
    for ns in added:
        print(f"  {ns}\t{s214[ns]['nbt']} NBT\t{', '.join(sorted(s214[ns]['jars']))}")
    print(f"实例有但标定无: {len(uncovered_in_214)} -> {uncovered_in_214}")
    print(f"报告: {REPORT.name}; Excel 已加工作表「实例比对」")


if __name__ == "__main__":
    main()