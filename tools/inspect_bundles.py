#!/usr/bin/env python3
"""List what is inside Unity bundles: Beatstar's cache files (all named __data) or .bundle files.

Usage:
    python3 inspect_bundles.py <folder or file> [...]

For each bundle it prints the size, the bundle name (from the cache folder), the asset paths
it contains, and a guess of its kind (chart, Wwise audio bank, image...). No dependencies.
"""
import lzma
import os
import struct
import sys

CLASS_NAMES = {
    1: "GameObject", 21: "Material", 28: "Texture2D", 48: "Shader", 49: "TextAsset",
    83: "AudioClip", 114: "MonoBehaviour", 115: "MonoScript", 142: "AssetBundle", 213: "Sprite",
}


class Reader:
    def __init__(self, data, pos=0, big=True):
        self.d, self.p, self.big = data, pos, big

    def _u(self, fmt, n):
        v = struct.unpack((">" if self.big else "<") + fmt, self.d[self.p:self.p + n])[0]
        self.p += n
        return v

    def u8(self): return self._u("B", 1)
    def u16(self): return self._u("H", 2)
    def i16(self): return self._u("h", 2)
    def i32(self): return self._u("i", 4)
    def u32(self): return self._u("I", 4)
    def i64(self): return self._u("q", 8)

    def raw(self, n):
        v = self.d[self.p:self.p + n]
        self.p += n
        return v

    def cstr(self):
        e = self.d.index(b"\0", self.p)
        v = self.d[self.p:e].decode("utf-8", "replace")
        self.p = e + 1
        return v

    def align(self, n):
        self.p = (self.p + n - 1) // n * n

    def astr(self):
        v = self.raw(self.i32()).decode("utf-8", "replace")
        self.align(4)
        return v


def lz4_block(src, size):
    dst = bytearray()
    i = 0
    while i < len(src):
        t = src[i]; i += 1
        n = t >> 4
        if n == 15:
            while True:
                b = src[i]; i += 1; n += b
                if b != 255: break
        dst += src[i:i + n]; i += n
        if i >= len(src): break
        off = src[i] | (src[i + 1] << 8); i += 2
        m = t & 15
        if m == 15:
            while True:
                b = src[i]; i += 1; m += b
                if b != 255: break
        for _ in range(m + 4):
            dst.append(dst[-off])
    if len(dst) != size:
        raise ValueError("LZ4 size mismatch")
    return bytes(dst)


def decompress(data, size, kind):
    if kind == 0:
        return data
    if kind in (2, 3):
        return lz4_block(data, size)
    if kind == 1:
        props = data[0]
        dict_size = struct.unpack("<I", data[1:5])[0]
        f = {"id": lzma.FILTER_LZMA1, "dict_size": dict_size,
             "lc": props % 9, "lp": (props // 9) % 5, "pb": props // 45}
        return lzma.LZMADecompressor(lzma.FORMAT_RAW, filters=[f]).decompress(data[5:])[:size]
    raise ValueError("unknown compression %d" % kind)


def read_bundle(d):
    r = Reader(d)
    if r.cstr() != "UnityFS":
        raise ValueError("not a UnityFS bundle")
    version = r.i32(); r.cstr(); r.cstr()
    r.i64()
    csize, usize, flags = r.i32(), r.i32(), r.i32()
    if version >= 7:
        r.align(16)
    if flags & 0x80:
        info_raw, data_start = d[len(d) - csize:], r.p
    else:
        info_raw, data_start = d[r.p:r.p + csize], r.p + csize
    if flags & 0x200:
        data_start = (data_start + 15) // 16 * 16
    info = Reader(decompress(info_raw, usize, flags & 0x3f))
    info.raw(16)
    blocks = [(info.u32(), info.u32(), info.u16()) for _ in range(info.i32())]
    nodes = [(info.i64(), info.i64(), info.u32(), info.cstr()) for _ in range(info.i32())]
    stream, p = bytearray(), data_start
    for u, c, f in blocks:
        stream += decompress(d[p:p + c], u, f & 0x3f)
        p += c
    return [(name, bytes(stream[off:off + size])) for off, size, _, name in nodes]


def read_serialized(d):
    r = Reader(d)
    r.u32(); r.u32()
    version = r.i32()
    data_offset = r.u32()
    endian = r.u8(); r.raw(3)
    if version >= 22:
        r.u32(); r.i64(); data_offset = r.i64(); r.i64()
    if not 17 <= version <= 22:
        raise ValueError("serialized file version %d not supported" % version)
    r.big = endian != 0
    r.cstr(); r.i32()
    type_tree = r.u8() != 0
    classes = []
    for _ in range(r.i32()):
        cid = r.i32(); r.u8(); sti = r.i16()
        if cid == 114 or sti >= 0:
            r.raw(16)
        r.raw(16)
        if type_tree:
            nodes, strings = r.i32(), r.i32()
            r.p += nodes * (32 if version >= 19 else 24) + strings
            if version >= 21:
                deps = r.i32()
                r.p += 4 * deps
        classes.append(cid)
    objects = []
    for _ in range(r.i32()):
        r.align(4)
        r.i64()
        start = r.i64() if version >= 22 else r.u32()
        size = r.u32()
        cls = classes[r.i32()]
        objects.append((cls, data_offset + start, size))
    return objects, (not r.big)


def describe(d):
    kinds, paths, notes = [], [], []
    for name, data in read_bundle(d):
        if name.endswith((".resS", ".resource")):
            notes.append("streamed data %s (%d bytes)" % (name.rsplit(".", 1)[-1], len(data)))
            continue
        objects, little = read_serialized(data)
        for cls, off, size in objects:
            kinds.append(CLASS_NAMES.get(cls, "class %d" % cls))
            r = Reader(data, off, big=not little)
            if cls == 142:
                r.astr()
                preload = r.i32()
                r.p += 12 * preload  # preload table
                for _ in range(r.i32()):
                    paths.append(r.astr())
                    r.p += 20  # preload index, size, asset pointer
            elif cls == 49:
                asset = r.astr()
                script = r.raw(r.i32())
                magic = script[:4]
                if magic == b"BKHD":
                    notes.append("TextAsset %s: Wwise sound bank (%d bytes)" % (asset, len(script)))
                elif magic == b"RIFF":
                    notes.append("TextAsset %s: RIFF/WEM audio (%d bytes)" % (asset, len(script)))
                elif "beatmap" in " ".join(paths) or asset.isdigit():
                    notes.append("TextAsset %s: probably a chart (%d bytes)" % (asset, len(script)))
                else:
                    notes.append("TextAsset %s (%d bytes)" % (asset, len(script)))
    return sorted(set(kinds)), paths, notes


def bundle_name(path):
    parts = os.path.normpath(path).split(os.sep)
    if parts[-1] == "__data" and len(parts) >= 3:
        return parts[-3]
    return parts[-1]


def main(args):
    if not args:
        print(__doc__)
        return 1
    files = []
    for a in args:
        if os.path.isdir(a):
            for root, _, names in os.walk(a):
                files += [os.path.join(root, n) for n in names if n == "__data" or n.endswith(".bundle")]
        else:
            files.append(a)
    for f in sorted(files, key=lambda x: (-os.path.getsize(x), x)):
        size = os.path.getsize(f)
        print("%9.1f KB  %s" % (size / 1024, bundle_name(f)))
        print("            %s" % f)
        try:
            with open(f, "rb") as fh:
                kinds, paths, notes = describe(fh.read())
            print("            objects: %s" % ", ".join(kinds))
            for p in paths[:8]:
                print("            asset:   %s" % p)
            if len(paths) > 8:
                print("            ... and %d more assets" % (len(paths) - 8))
            for n in notes:
                print("            %s" % n)
        except Exception as e:  # keep going on unreadable files
            print("            could not read: %s" % e)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
