# -*- coding: utf-8 -*-
"""NBT 读写与遍历。

两条硬规则（v8.2-preview1 事故）：
1. 写回一律 gzip；结构 NBT 允许未压缩读取，但不允许未压缩落盘。
2. 修改后不得复用 type=0 的空 TAG_List（向空 list append 会静默失败）。
"""
import gzip
import io
import os
import struct
import time
import zlib
from pathlib import Path

from nbt import nbt


def read_raw(path):
    return Path(path).read_bytes()


def _gzip_header_len(raw):
    """gzip 头长度（RFC 1952 可选字段）。"""
    flg = raw[3]
    pos = 10
    if flg & 0x04:  # FEXTRA
        xlen = int.from_bytes(raw[pos:pos + 2], "little")
        pos += 2 + xlen
    if flg & 0x08:  # FNAME
        pos = raw.index(b"\x00", pos) + 1
    if flg & 0x10:  # FCOMMENT
        pos = raw.index(b"\x00", pos) + 1
    if flg & 0x02:  # FHCRC
        pos += 2
    return pos


def decode(raw):
    """返回 (decompressed_bytes, was_gzip)。

    宽松语义对齐 Minecraft：NBT 读完根标签就停，不校验 gzip 尾部。
    - 缺尾部（v8.2 实测 182 个）；
    - 尾部 CRC 错（20261214 的 jvs/structure/stonehenge.nbt 实测，
      gzip.decompress 报 CRC check failed，但 deflate 内容完整）。
    这两种都用「跳过 gzip 头 + raw deflate」解码，不触发 CRC/ISIZE 校验。
    deflate 流本身损坏（jvs/structure/villager_balloon.nbt 实测）仍抛 zlib.error，
    由 extract 阶段记为不可解析并跳过。
    """
    if raw[:2] != b"\x1f\x8b":
        return raw, False
    try:
        return gzip.decompress(raw), True
    except (EOFError, OSError, zlib.error):
        try:
            pos = _gzip_header_len(raw)
            d = zlib.decompressobj(-15)
            return d.decompress(raw[pos:]) + d.flush(), True
        except (ValueError, IndexError) as exc:
            raise zlib.error("bad gzip header: %s" % exc)


# Java 侧读 NBT 字符串走 CharsetDecoder，默认 REPLACE 容错；nbt 库严格解码，
# 碰到非法字节直接崩（2026-12-15 实测：integrated_stronghold 的
# grand_library_secret_lab.nbt 把 emoji 按 WTF-8 代理对存，\xed\xa0\xb5\xed\xb9\xb9）。
# 这里对齐 Java 行为：长度前缀照常消费，只在 decode 一步宽松 —— 不改字节流、
# 不会错位（缓冲区级替换会因长度变化导致解析错位，已实测失败）。
sanitized_hits = 0


def _install_lenient_string():
    if getattr(nbt.TAG_String._parse_buffer, "_lenient_patched", False):
        return

    def _parse(self, buffer):
        global sanitized_hits
        length = nbt.TAG_Short(buffer=buffer)
        read = buffer.read(length.value)
        if len(read) != length.value:
            raise nbt.StructError()
        try:
            self.value = read.decode("utf-8")
        except UnicodeDecodeError:
            sanitized_hits += 1
            self.value = read.decode("utf-8", "replace")

    _parse._lenient_patched = True
    nbt.TAG_String._parse_buffer = _parse


_install_lenient_string()


_FIXED_TAG_SIZES = {1: 1, 2: 2, 3: 4, 4: 8, 5: 4, 6: 8}


def validate_structure(dec, max_bytes=None):
    """按 Java 侧 ContentPackDataValidator 的口径校验 NBT 结构（不构造对象）。

    - 根标签类型 1..12；TAG_String/数组长度非负；TAG_List 元素类型合法；
    - 嵌套深度 ≤ 512；任何长度越过数据末尾 → truncated；
    - 只解析标签树，不消费根标签之后的尾字节（Minecraft 读完根标签即停）；
    - 大数组直接按偏移跳过（O(1)），超大结构也能快速校验。
    返回 (ok, error_message_or_None, used_bytes)。
    """
    n = len(dec)
    if n < 1:
        return False, "truncated NBT payload", 0
    used = 0
    pos = 0

    def over():
        return "NBT payload exceeds the %d byte budget" % max_bytes

    rt = dec[0]
    if rt < 1 or rt > 12:
        return False, "root tag type %d is not a valid NBT tag type" % rt, 0
    pos = 1
    if pos + 2 > n:
        return False, "truncated NBT payload", used
    nl = (dec[pos] << 8) | dec[pos + 1]
    pos += 2
    used += nl
    if max_bytes is not None and used > max_bytes:
        return False, over(), used
    pos += nl
    if pos > n:
        return False, "truncated NBT payload", used

    def payload(t, depth):
        nonlocal pos, used
        if depth > 512:
            raise ValueError("NBT nesting deeper than 512 levels")
        used += 1
        if max_bytes is not None and used > max_bytes:
            raise ValueError(over())
        if t in _FIXED_TAG_SIZES:
            pos += _FIXED_TAG_SIZES[t]
            if pos > n:
                raise ValueError("truncated NBT payload")
            return
        if t == 7 or t == 11 or t == 12:
            if pos + 4 > n:
                raise ValueError("truncated NBT payload")
            ln = struct.unpack_from(">i", dec, pos)[0]
            pos += 4
            if ln < 0:
                raise ValueError("negative length %d" % ln)
            size = ln if t == 7 else (4 * ln if t == 11 else 8 * ln)
            used += size
            if max_bytes is not None and used > max_bytes:
                raise ValueError(over())
            pos += size
            if pos > n:
                raise ValueError("truncated NBT payload")
            return
        if t == 8:
            if pos + 2 > n:
                raise ValueError("truncated NBT payload")
            ln = (dec[pos] << 8) | dec[pos + 1]
            pos += 2
            used += ln
            if max_bytes is not None and used > max_bytes:
                raise ValueError(over())
            pos += ln
            if pos > n:
                raise ValueError("truncated NBT payload")
            return
        if t == 9:
            if pos + 5 > n:
                raise ValueError("truncated NBT payload")
            et = dec[pos]
            ln = struct.unpack_from(">i", dec, pos + 1)[0]
            pos += 5
            if ln < 0:
                raise ValueError("negative list length %d" % ln)
            if et == 0:
                if ln != 0:
                    raise ValueError("TAG_End list type with non-zero length %d" % ln)
                return
            if et < 1 or et > 12:
                raise ValueError("list element type %d is not a valid NBT tag type" % et)
            if et in _FIXED_TAG_SIZES:
                size = ln * _FIXED_TAG_SIZES[et]
                used += size
                if max_bytes is not None and used > max_bytes:
                    raise ValueError(over())
                pos += size
                if pos > n:
                    raise ValueError("truncated NBT payload")
                return
            for _ in range(ln):
                payload(et, depth + 1)
            return
        if t == 10:
            while True:
                if pos + 1 > n:
                    raise ValueError("truncated NBT payload")
                ct = dec[pos]
                pos += 1
                if ct == 0:
                    return
                if ct < 1 or ct > 12:
                    raise ValueError("compound member type %d is not a valid NBT tag type" % ct)
                if pos + 2 > n:
                    raise ValueError("truncated NBT payload")
                nl2 = (dec[pos] << 8) | dec[pos + 1]
                pos += 2
                used += nl2
                if max_bytes is not None and used > max_bytes:
                    raise ValueError(over())
                pos += nl2
                if pos > n:
                    raise ValueError("truncated NBT payload")
                payload(ct, depth + 1)
        raise ValueError("tag type %d is not a valid NBT tag type" % t)

    try:
        payload(rt, 1)
    except ValueError as exc:
        return False, str(exc), used
    return True, None, used


def load(path):
    """读 NBT 文件，自动识别 gzip；非法 UTF-8 字符串按 Java REPLACE 语义宽容。"""
    data, _ = decode(read_raw(path))
    return nbt.NBTFile(buffer=io.BytesIO(data))


def load_bytes(data):
    data, _ = decode(data)
    return nbt.NBTFile(buffer=io.BytesIO(data))


def dumps(nf):
    buf = io.BytesIO()
    nf.write_file(buffer=buf)
    return gzip.compress(buf.getvalue(), mtime=0)


def _write_atomic(path, data):
    """原子写（同目录临时文件 + replace）+ 瞬时 EINVAL/PermissionError 重试。

    Windows 上偶发 OSError 22/13（杀软/索引瞬时占用）；直接覆盖会中途失败。
    """
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    last = None
    for attempt in range(12):
        tmp = path.with_name("%s.tmp%d" % (path.name, os.getpid()))
        try:
            tmp.write_bytes(data)
            os.replace(tmp, path)
            return
        except OSError as exc:
            last = exc
            try:
                tmp.unlink()
            except OSError:
                pass
            if getattr(exc, "errno", None) not in (13, 22) or attempt == 11:
                raise
            time.sleep(min(2.0, 0.25 * (attempt + 1)))
    raise last


def save(path, nf):
    _write_atomic(path, dumps(nf))


def gzip_in_place(path):
    """未压缩的 NBT 原样 gzip。不解码，避免大结构重复解析。"""
    raw = read_raw(path)
    if raw[:2] == b"\x1f\x8b":
        return False
    _write_atomic(path, gzip.compress(raw, mtime=0))
    return True


def walk_compounds(tag):
    if isinstance(tag, nbt.TAG_Compound):
        yield tag
        for v in tag.tags:
            yield from walk_compounds(v)
    elif isinstance(tag, nbt.TAG_List):
        for v in tag.tags:
            yield from walk_compounds(v)


def sval(comp, key):
    tag = comp.get(key) if comp is not None else None
    if tag is not None and hasattr(tag, "value"):
        return str(tag.value)
    return None


def has_tag(comp, key):
    return comp is not None and comp.get(key) is not None


def empty_list_of_compounds():
    return nbt.TAG_List(type=nbt.TAG_Compound)


def spawner_block_nbt(nf, names=("minecraft:spawner", "minecraft:trial_spawner")):
    """按 palette 索引挑出刷怪笼方块实体。"""
    palette = nf.get("palette")
    if palette is None or not hasattr(palette, "tags"):
        return
    idx = set()
    for i, entry in enumerate(palette.tags):
        name = sval(entry, "Name")
        if name in names:
            idx.add(i)
    blocks = nf.get("blocks")
    if blocks is None or not hasattr(blocks, "tags"):
        return
    for block in blocks.tags:
        state = block.get("state") if hasattr(block, "get") else None
        if state is None or not hasattr(state, "value"):
            continue
        if state.value not in idx:
            continue
        b_nbt = block.get("nbt")
        if b_nbt is not None and hasattr(b_nbt, "keys"):
            yield b_nbt


def vault_block_nbt(nf):
    for comp in walk_compounds(nf):
        if sval(comp, "id") == "minecraft:vault":
            yield comp