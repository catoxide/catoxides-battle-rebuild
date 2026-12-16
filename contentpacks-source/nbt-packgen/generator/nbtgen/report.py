# -*- coding: utf-8 -*-
"""阶段报告：结构化 JSON + 人类可读摘要。"""
import json
from pathlib import Path

_reports_root = None


def set_reports_root(path):
    """把报告写到输出目录之外（config 的 reports_dir）。None = 沿用 output/_reports。"""
    global _reports_root
    _reports_root = Path(path) if path else None


class Report:
    def __init__(self, stage, output_dir):
        self.stage = stage
        self.output_dir = Path(output_dir)
        self.data = {}
        self.lines = []

    @property
    def reports_dir(self):
        if _reports_root is not None:
            return _reports_root
        return self.output_dir / "_reports"

    def add(self, key, value):
        self.data[key] = value
        self.write()

    def log(self, msg):
        self.lines.append(str(msg))
        print(msg)

    def write(self):
        out = self.reports_dir
        out.mkdir(parents=True, exist_ok=True)
        payload = {"stage": self.stage, "data": self.data, "log": self.lines}
        (out / ("%s.json" % self.stage)).write_text(
            json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
        (out / ("%s.log" % self.stage)).write_text("\n".join(self.lines) + "\n", encoding="utf-8")