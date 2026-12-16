# -*- coding: utf-8 -*-
"""宽容 JSON 解析：mod 的 index/data 用 Gson lenient 格式（允许 // 注释、尾逗号）。

只去掉字符串外的注释与尾逗号，不尝试完整的 JSON5。
"""
import json
import re


def strip(text):
    out = []
    i = 0
    n = len(text)
    in_str = False
    esc = False
    while i < n:
        ch = text[i]
        if in_str:
            out.append(ch)
            if esc:
                esc = False
            elif ch == "\\":
                esc = True
            elif ch == '"':
                in_str = False
            i += 1
            continue
        if ch == '"':
            in_str = True
            out.append(ch)
            i += 1
            continue
        if ch == "/" and i + 1 < n and text[i + 1] == "/":
            j = text.find("\n", i)
            i = n if j < 0 else j
            continue
        if ch == "/" and i + 1 < n and text[i + 1] == "*":
            j = text.find("*/", i + 2)
            i = n if j < 0 else j + 2
            continue
        if ch == "+" and i + 1 < n and text[i + 1].isdigit():
            prev = next((c for c in reversed(out) if not c.isspace()), "")
            if prev in ":[,":
                i += 1
                continue
        out.append(ch)
        i += 1
    return re.sub(r",(\s*[}\]])", r"\1", "".join(out))


def loads(text):
    return json.loads(strip(text))