#!/usr/bin/env python3
"""Capture FULL chunks in one dimension of a stopped world (Python 3.10+, local POSIX).

Stop the server cleanly, then run as its OS user; no archive or copy required:
  python3 tools/index_chunks.py --stopped-world /path/to/world --timing before-ores
Use before-ores ONLY if you know the world has never generated with the target
ore rules. Otherwise use --timing current: records what is FULL now, not what
predates the ores. Both record the UTC capture date, not a chunk birth date.
Do not move/replace the world, delete session.lock, or edit terrain during capture.
Use --dimension <namespace:id> for a different dimension; still pass the world
root with level.dat and session.lock, not a DIM folder. The index is installed
once at the printed path. Retrogen directories must be owned and mode 0700.

After a world reset, prune, or chunk regeneration, the same seed and coordinates
cannot verify age. Invalidate the stale index; rebuild with the truthful timing
and preview anew, or explicitly exclude regenerated/uncertain areas before use.

Legacy import: supply a trusted immutable .tar.gz and exact world-root prefix,
or --stopped-world pointing at an immutable copy, with --output in an existing,
owned private directory. These modes retain v1 (no date or timing). Only level.dat
and immediate Overworld region/*.mca are selected. No archive member is extracted.
Publication never replaces an existing file. Errors abort the whole build.

Format v1 (big endian): TSUOLDIX, u32 version, u8 source kind (1 = SHA256 of
compressed archive, 2 = selected-file manifest), literal minecraft:overworld,
i64 seed, 32 provenance bytes, u32 count, signed-sorted distinct i64 vanilla
ChunkPos keys, SHA256 of all preceding bytes. Unkeyed digest detects corruption;
trust the source/operator, not arbitrary self-checksummed files. A copy manifest
hashes the domain below, then sorted (u16 name length, ASCII relative name,
SHA256(file)) records. Neither archive metadata nor player files enter that hash.
Format v2: same as v1, kind 2 only, with i64 UTC epoch seconds and u8 operator
attestation (1 before-ores, 2 current) between provenance and count, inside SHA256.
Format v3 (non-Overworld): as v2, with the dimension stored as a u16 ASCII length
and exact resource ID instead of the implicit Overworld literal. The save path is
<world>/tsuretrogen/dimensions/<SHA256 of ASCII resource ID>/old-index.bin.
"""
import argparse
import concurrent.futures
from contextlib import contextmanager, nullcontext
from datetime import datetime, timezone
import errno
import fcntl
import gzip
import hashlib
import os
from pathlib import Path
import re
import stat
import struct
import sys
import tarfile
import tempfile
import zlib

MAGIC = b'TSUOLDIX'
DIM = b'minecraft:overworld'
OVERWORLD = DIM.decode('ascii')
DIM_ID = re.compile(r'([a-z0-9_.-]+):([a-z0-9_./-]+)', re.ASCII)
MIB = 1 << 20
MAX_CHUNKS = 4_000_000
MAX_REGION = 128 * MIB
MAX_NBT = 32 * MIB
MAX_REGIONS = 65536
MAX_ARCHIVE = 128 << 30
MAX_EXPANDED = 512 << 30
REGION = re.compile(r'r\.(0|-?[1-9][0-9]{0,9})\.(0|-?[1-9][0-9]{0,9})\.mca', re.ASCII)
STATUS = set(b'minecraft:' + s for s in b'empty structure_starts structure_references biomes noise surface carvers features initialize_light light spawn full'.split())


class Invalid(ValueError):
    pass


def require(ok, message):
    if not ok:
        raise Invalid(message)


def inflate(blob, mode):
    stream = zlib.decompressobj(mode)
    data = stream.decompress(blob, MAX_NBT + 1)
    require(len(data) <= MAX_NBT and stream.eof and not stream.unused_data,
            'oversized, incomplete or trailing compressed NBT')
    return data


# Java DataInput.readUTF uses modified UTF-8 (surrogates are legal code units).
MUTF = re.compile(rb'(?:[\x01-\x7f]|\xc0\x80|[\xc2-\xdf][\x80-\xbf]|\xe0[\xa0-\xbf][\x80-\xbf]|[\xe1-\xef][\x80-\xbf]{2})*')
SCALAR = (0, 1, 2, 4, 8, 4, 8)


class Nbt:
    """Walk the whole document; retain only the fields selected by a tiny schema."""
    def __init__(self, data):
        require(len(data) <= MAX_NBT, 'oversized NBT')
        self.data, self.pos, self.budget = data, 0, 2_000_000

    def skip(self, n):
        pos = self.pos
        self.pos += n
        require(self.pos <= len(self.data), 'truncated NBT')
        return pos

    def u8(self):
        return self.data[self.skip(1)]

    def string(self):
        n, = struct.unpack_from('>H', self.data, self.skip(2))
        start = self.skip(n)
        value = self.data[start:start + n]
        if not value.isascii() or b'\0' in value:
            require(MUTF.fullmatch(value), 'invalid modified UTF-8')
        return value

    def length(self):
        n, = struct.unpack_from('>i', self.data, self.skip(4))
        require(n >= 0, 'negative NBT length')
        return n

    def compound(self, schema, depth):
        seen, result = set(), {}
        while (kind := self.u8()):
            self.budget -= 1
            require(self.budget >= 0 and len(seen) < 65536, 'NBT compound limit')
            name = self.string()
            require(name not in seen, 'duplicate NBT field')
            seen.add(name)
            want = schema.get(name) if schema else None
            result_value = self.payload(kind, want, depth + 1)
            if want is not None:
                result[name] = result_value
        require(not schema or len(result) == len(schema), 'required NBT field absent')
        return result

    def payload(self, kind, want, depth):
        require(depth <= 64 and 1 <= kind <= 12, 'unsupported NBT type or depth')
        if want is not None:
            require(kind == (10 if isinstance(want, dict) else want), 'wrong NBT field type')
        if kind <= 6:
            pos = self.skip(SCALAR[kind])
            if want:
                return struct.unpack_from('>i' if kind == 3 else '>q', self.data, pos)[0]
        elif kind in (7, 11, 12):
            self.skip(self.length() * {7: 1, 11: 4, 12: 8}[kind])
        elif kind == 8:
            return self.string()
        elif kind == 9:
            item, n = self.u8(), self.length()
            require(item <= 12 and (item or not n), 'invalid NBT list')
            if item <= 6:
                self.skip(n * SCALAR[item])
            else:
                self.budget -= n
                require(self.budget >= 0, 'NBT list limit')
                for _ in range(n):
                    self.payload(item, None, depth + 1)
        else:
            return self.compound(want, depth)

    def root(self, schema):
        require(self.u8() == 10 and self.string() == b'', 'expected unnamed root compound')
        result = self.compound(schema, 0)
        require(self.pos == len(self.data), 'trailing NBT')
        return result


def seed_from(data):
    return Nbt(inflate(data, 31)).root({b'Data': {b'WorldGenSettings': {b'seed': 4}}})[b'Data'][b'WorldGenSettings'][b'seed']


def region_keys(name, data):
    match = REGION.fullmatch(name)
    require(match, 'unsupported region filename')
    rx, rz = map(int, match.groups())
    require(all(-(1 << 26) <= i < (1 << 26) for i in (rx, rz)), 'region outside int chunk range')
    # Opening a region can create a zero-byte placeholder; no header means no entries.
    if not data:
        return []
    # The final sector need not have its unused padding written. Require every
    # referenced record (including prefix and compressed payload) physically present.
    sectors = (len(data) + 4095) // 4096
    require(8192 <= len(data) <= MAX_REGION, 'invalid region length')
    used = bytearray(sectors)
    used[:2] = b'\1\1'
    keys = []
    for slot, (word,) in enumerate(struct.iter_unpack('>I', data[:4096])):
        if word == 0:
            continue
        start, n = word >> 8, word & 255
        require(n and start + n <= sectors and not any(used[start:start + n]), 'invalid or overlapping sectors')
        used[start:start + n] = b'\1' * n
        pos = start * 4096
        require(pos + 5 <= len(data), 'truncated terrain record')
        length, codec = struct.unpack_from('>IB', data, pos)
        require(1 < length <= n * 4096 - 4 and pos + 4 + length <= len(data), 'invalid terrain record length')
        require(codec in (1, 2, 3), 'unsupported or external terrain codec')
        blob = data[pos + 5:pos + 4 + length]
        fields = Nbt(blob if codec == 3 else inflate(blob, 31 if codec == 1 else 15)).root(
            {b'xPos': 3, b'zPos': 3, b'Status': 8})
        x, z = rx * 32 + slot % 32, rz * 32 + slot // 32
        require((x, z) == (fields[b'xPos'], fields[b'zPos']), 'terrain coordinates do not match slot')
        require(fields[b'Status'] in STATUS, 'unsupported terrain status')
        if fields[b'Status'] == b'minecraft:full':
            keys.append(z << 32 | (x & 0xffffffff))
    return keys


def exact(stream, n):
    data = stream.read(n)
    require(len(data) == n, 'truncated input')
    return data


def clean_name(name):
    while name.startswith('./'):
        name = name[2:]
    require(name and all(p not in ('', '.', '..') for p in name.split('/')) and '\x00' not in name,
            'noncanonical member path')
    return name


def pax(data):
    """Bounded POSIX local metadata only; reject sparse/size/global extensions."""
    fields = {}
    while data:
        match = re.match(rb'([1-9][0-9]{0,5}) ', data)
        require(match, 'malformed pax record')
        length = int(match[1])
        require(match.end() < length <= len(data) and data[length-1] == 10, 'invalid pax length')
        k, sep, v = data[match.end():length-1].partition(b'=')
        require(sep and k in (b'path', b'atime', b'ctime', b'mtime', b'uid', b'gid', b'uname', b'gname')
                and k not in fields, 'unsupported pax field')
        fields[k] = v
        data = data[length:]
    return fields


class HashReader:
    def __init__(self, raw):
        self.raw, self.digest = raw, hashlib.sha256()

    def read(self, n):
        data = self.raw.read(n)
        self.digest.update(data)
        return data


def terrain_name(name):
    require(REGION.fullmatch(name), 'unexpected file in terrain region directory')
    return 'region/' + name


def tar_selected(stream, root):
    """Whitelist exact member paths; discard everything else in bounded blocks."""
    meta = None
    prefix = root + '/' if root else ''
    ancestors = {'/'.join(root.split('/')[:i]) for i in range(1, len(root.split('/')) + 1)}
    for _ in range(1_000_000):
        header = exact(stream, 512)
        if not any(header):
            require(meta is None and not any(exact(stream, 512)), 'bad tar terminator')
            # Drain to verify the gzip trailer and reject appended/hidden archives.
            while tail := stream.read(1 << 20):
                require(not any(tail) and stream.tell() <= MAX_EXPANDED, 'invalid trailing archive data')
            return
        m = tarfile.TarInfo.frombuf(header, 'utf-8', 'strict')
        size = m.size
        require(0 <= size <= MAX_ARCHIVE and stream.tell() + size <= MAX_EXPANDED, 'tar size limit')
        if m.type == b'x':
            require(meta is None and 0 < size <= 65536, 'invalid pax metadata size')
            meta = pax(exact(stream, size))
        else:
            require(m.type in (b'0', b'\0', b'5', b'1', b'2'), 'unsupported tar member type')
            rawname = (meta or {}).get(b'path')
            meta = None
            name = rawname.decode('utf-8') if rawname is not None else m.name
            isdir = m.type == b'5'
            if isdir:
                name = name.rstrip('/')
            name = '' if isdir and name == '.' else clean_name(name)
            selected = None
            if name in ancestors or name == prefix + 'region':
                require(isdir, 'world root or terrain directory is not a directory')
            elif name == prefix + 'level.dat':
                selected = 'level.dat'
            elif name.startswith(prefix + 'region/'):
                selected = terrain_name(name[len(prefix + 'region/'):])
            if selected:
                require(m.type in (b'0', b'\0') and size <= (MAX_NBT if selected == 'level.dat' else MAX_REGION),
                        'nonregular or oversized world input')
                yield selected, exact(stream, size)
            else:
                left = size
                while left:
                    left -= len(exact(stream, min(left, MIB)))
        exact(stream, -size % 512)
    raise Invalid('tar entry limit')


def regular_open(path):
    fd = os.open(path, os.O_RDONLY | os.O_NONBLOCK | os.O_NOFOLLOW)
    file = os.fdopen(fd, 'rb')
    if not stat.S_ISREG(os.fstat(fd).st_mode):
        file.close()
        raise Invalid('expected regular source file')
    return file


@contextmanager
def stopped_lock(world, *, immutable_copy=False):
    require(stat.S_ISDIR(world.lstat().st_mode), 'expected a real world directory')
    try:
        fd = os.open(world / 'session.lock', os.O_RDWR | os.O_NONBLOCK | os.O_NOFOLLOW)
    except FileNotFoundError:
        # Old --output workflow accepts immutable off-server copies without a lock file.
        require(immutable_copy, 'missing session.lock: select the stopped world root; do not create a lock file')
        yield
        return
    try:
        st = os.fstat(fd)
        require(stat.S_ISREG(st.st_mode) and st.st_nlink == 1, 'expected a regular, non-linked session.lock')
        try:
            # POSIX record lock covering [0, EOF), including future growth. Java's
            # FileChannel.tryLock() conflicts with this, NOT with Linux flock().
            fcntl.lockf(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError as exc:
            if exc.errno in (errno.EAGAIN, errno.EACCES):
                raise Invalid('session.lock is held: stop the server and retry; do not delete the lock') from exc
            raise
        yield
    finally:
        os.close(fd)


def dimension_parts(dimension):
    match = DIM_ID.fullmatch(dimension)
    require(match is not None and len(dimension) <= 32767, 'expected explicit namespace:path dimension ID')
    ns, path = match.groups()
    parts = (ns, *path.split('/'))
    require(not any(p in ('', '.', '..') for p in parts), 'unsafe dimension path component')
    if dimension == OVERWORLD:
        return ()
    if dimension == 'minecraft:the_nether':
        return ('DIM-1',)
    if dimension == 'minecraft:the_end':
        return ('DIM1',)
    return ('dimensions', *parts)


def existing_dir(world, components):
    path = world
    for component in (None, *components):
        if component is not None:
            path = path / component
        require(stat.S_ISDIR(path.lstat().st_mode), f'expected real terrain directory: {path}')
    return path


def copy_selected(world, dimension=OVERWORLD):
    region = existing_dir(world, (*dimension_parts(dimension), 'region'))
    def read_one(path, limit):
        with regular_open(path) as raw:
            n = os.fstat(raw.fileno()).st_size
            require(n <= limit, 'oversized world file')
            data = exact(raw, n)
            require(not raw.read(1), 'world file grew')
            return data
    yield 'level.dat', read_one(world / 'level.dat', MAX_NBT)
    with os.scandir(region) as entries:
        for entry in entries:
            yield terrain_name(entry.name), read_one(entry.path, MAX_REGION)


def collect(selected, workers):
    seed, keys, manifest = None, [], {}
    pending = []

    def merge(batch):
        require(len(keys) + len(batch) <= MAX_CHUNKS, 'index entry limit')
        keys.extend(batch)

    with concurrent.futures.ProcessPoolExecutor(workers) if workers > 1 else nullcontext() as pool:
        for name, data in selected:
            require(name not in manifest and len(manifest) <= MAX_REGIONS, 'duplicate member or region limit')
            manifest[name] = hashlib.sha256(data).digest()
            if name == 'level.dat':
                seed = seed_from(data)
            elif pool is None:
                merge(region_keys(name[7:], data))
            else:
                pending.append(pool.submit(region_keys, name[7:], data))
                if len(pending) >= workers:
                    merge(pending.pop(0).result())
        for future in pending:
            merge(future.result())
    require(seed is not None and len(manifest) >= 2, 'missing level.dat or selected terrain regions')
    keys.sort()
    # Unique region names + disjoint slots already imply unique keys.
    digest = hashlib.sha256(b'TSUOLDIX selected files v1\0')
    for name, file_hash in sorted(manifest.items()):
        b = name.encode('ascii')
        digest.update(struct.pack('>H', len(b)) + b + file_hash)
    return seed, keys, digest.digest()


def private_directory(path):
    parent = path.lstat()
    require(stat.S_ISDIR(parent.st_mode) and parent.st_uid == os.getuid() and not parent.st_mode & 0o077,
            'output parent must be an owned private directory; check ownership and set mode 0700')


def sync_directory(path):
    directory = os.open(path, os.O_DIRECTORY | os.O_NOFOLLOW)
    try:
        os.fsync(directory)
    finally:
        os.close(directory)


def publish(path, seed, keys, source, kind, *, capture=None, dimension=OVERWORLD):
    dimension_parts(dimension)
    if dimension == OVERWORLD:
        version, field = (2 if capture else 1), DIM
    else:
        require(capture is not None and kind == 2, 'dimension snapshots require dated stopped-world capture')
        raw = dimension.encode('ascii')
        version, field = 3, struct.pack('>H', len(raw)) + raw
    private_directory(path.parent)
    fd, tmp = tempfile.mkstemp(dir=path.parent, prefix='.index-')
    try:
        with os.fdopen(fd, 'wb') as out:
            digest = hashlib.sha256()
            def write(b):
                digest.update(b)
                out.write(b)
            write(MAGIC + struct.pack('>IB', version, kind) + field + struct.pack('>q', seed) + source)
            if capture:
                write(struct.pack('>qB', *capture))
            write(struct.pack('>I', len(keys)))
            for i in range(0, len(keys), 8192):
                batch = keys[i:i+8192]
                write(struct.pack(f'>{len(batch)}q', *batch))
            out.write(digest.digest())
            out.flush()
            os.fchmod(fd, 0o400)
            os.fsync(fd)
        os.link(tmp, path)  # atomic create-only; no replace fallback
    finally:
        os.unlink(tmp)
    sync_directory(path.parent)
    return digest.hexdigest()


def prepare_snapshot(world, timing, workers, dimension=OVERWORLD):
    mark = {'before-ores': 1, 'current': 2}[timing]
    parts = dimension_parts(dimension)
    with stopped_lock(world):
        existing_dir(world, (*parts, 'region'))
        folders = ('tsuretrogen',) if dimension == OVERWORLD else ('tsuretrogen', 'dimensions', hashlib.sha256(dimension.encode('ascii')).hexdigest())
        parent = world
        for folder in folders:
            here = parent / folder
            here.mkdir(mode=0o700, exist_ok=True)
            private_directory(here)
            sync_directory(parent)
            parent = here
        out = parent / 'old-index.bin'
        require(not os.path.lexists(out), 'old-index.bin already exists; refusing to overwrite it')
        at = datetime.now(timezone.utc).replace(microsecond=0)
        require(at.year >= 1970, 'invalid UTC capture date; check the system clock')
        seed, keys, source = collect(copy_selected(world, dimension), workers)
        fingerprint = publish(out, seed, keys, source, 2, capture=(int(at.timestamp()), mark), dimension=dimension)
    print(f'FULL={len(keys)} fingerprint={fingerprint} captured_utc={at.isoformat()} timing={timing}'
          f' installed={out.relative_to(world)} dimension={dimension}')
    if timing == 'current':
        print('Current snapshot: membership does not prove a chunk predates the ores.')
    print('After resets or regeneration, invalidate and rebuild the index or exclude affected coordinates.')


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument('--archive', type=Path)
    group.add_argument('--stopped-world', type=Path)
    parser.add_argument('--world-root', help='exact directory inside tar (use . for tar root)')
    parser.add_argument('--expect-sha256', help='trusted SHA256 of the entire compressed tar.gz')
    parser.add_argument('--timing', choices=('before-ores', 'current'), help='operator attestation for in-world capture')
    parser.add_argument('--dimension', default=OVERWORLD, help='exact registered dimension ID (dated stopped-world capture only)')
    parser.add_argument('--output', type=Path, help='legacy archive/immutable-copy output (v1)')
    parser.add_argument('--workers', type=int, choices=range(1, 9), default=1)
    args = parser.parse_args()
    if args.timing:
        if not args.stopped_world or args.output or args.world_root is not None or args.expect_sha256 is not None:
            parser.error('--timing requires --stopped-world only (output is installed automatically)')
        prepare_snapshot(args.stopped_world, args.timing, args.workers, args.dimension)
        return
    if args.dimension != OVERWORLD:
        parser.error('--dimension requires dated stopped-world capture')
    if args.output is None:
        parser.error('in-world capture requires --timing before-ores or --timing current')
    if args.archive:
        if not args.world_root or not re.fullmatch('[0-9a-fA-F]{64}', args.expect_sha256 or ''):
            parser.error('--archive requires --world-root and --expect-sha256')
        root = '' if args.world_root == '.' else clean_name(args.world_root)
        with regular_open(args.archive) as raw:
            require(os.fstat(raw.fileno()).st_size <= MAX_ARCHIVE, 'archive size limit')
            reader = HashReader(raw)
            with gzip.GzipFile(fileobj=reader, mode='rb') as gz:
                seed, keys, _ = collect(tar_selected(gz, root), args.workers)
            source = reader.digest.digest()
        require(source == bytes.fromhex(args.expect_sha256), 'archive SHA256 mismatch')
        fingerprint = publish(args.output, seed, keys, source, 1)
    else:
        if args.world_root or args.expect_sha256:
            parser.error('archive options do not apply to a stopped copy')
        with stopped_lock(args.stopped_world, immutable_copy=True):
            seed, keys, source = collect(copy_selected(args.stopped_world), args.workers)
            fingerprint = publish(args.output, seed, keys, source, 2)
    print(f'FULL={len(keys)} fingerprint={fingerprint} source_sha256={source.hex()}')


if __name__ == '__main__':
    try:
        main()
    except (Invalid, OSError, EOFError, tarfile.TarError, UnicodeError, zlib.error) as exc:
        # Avoid disclosing member names/coordinates via exception text or tracebacks.
        sys.exit(str(exc) if isinstance(exc, Invalid) else 'I/O, compression or archive format error; import failed')
