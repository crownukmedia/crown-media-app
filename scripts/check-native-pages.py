#!/usr/bin/env python3
"""Check 64-bit ELF LOAD/RELRO alignment and stored APK library ZIP alignment.

Usage: python scripts/check-native-pages.py path/to/decoder.aar path/to/app.apk
Uses only the Python standard library. An AAR check does not replace an APK check
or a launch/playback test on a 16 KB device.
"""

import struct
import sys
import zipfile
from pathlib import Path

PAGE = 16384


def elf_errors(data):
    if data[:4] != b"\x7fELF":
        return ["not an ELF library"]
    if data[4] != 2:
        return []  # 16 KB requirement concerns 64-bit libraries.
    if data[5] != 1:
        return ["unsupported ELF byte order"]
    offset = struct.unpack_from("<Q", data, 32)[0]
    size, count = struct.unpack_from("<HH", data, 54)
    if size < 56 or offset + size * count > len(data):
        return ["invalid ELF program headers"]
    headers = [struct.unpack_from("<IIQQQQQQ", data, offset + i * size)
               for i in range(count)]
    loads = [h for h in headers if h[0] == 1]
    errors = []
    if not loads:
        errors.append("ELF has no LOAD segments")
    for _, _, file_offset, address, _, _, _, alignment in loads:
        if alignment < PAGE or alignment % PAGE or (address - file_offset) % PAGE:
            errors.append(f"LOAD segment is not 16 KB aligned (alignment={alignment})")
    for header in headers:
        if header[0] != 0x6474E552:  # PT_GNU_RELRO
            continue
        start, end = header[3], header[3] + header[6]
        for load in loads:
            load_end = load[3] + load[6]
            if load[1] & 2 and load[3] <= start < load_end:
                if end % PAGE and end < load_end:
                    errors.append("RELRO ends inside a 16 KB page shared with writable data")
    return errors


def check_archive(path):
    errors = []
    count = 0
    with zipfile.ZipFile(path) as archive, path.open("rb") as raw:
        for entry in archive.infolist():
            if not entry.filename.endswith(".so"):
                continue
            data = archive.read(entry)
            issues = elf_errors(data)
            if data[:5] == b"\x7fELF\x02":
                count += 1
                if path.suffix.lower() == ".apk" and entry.compress_type == zipfile.ZIP_STORED:
                    raw.seek(entry.header_offset + 26)
                    name_size, extra_size = struct.unpack("<HH", raw.read(4))
                    payload = entry.header_offset + 30 + name_size + extra_size
                    if payload % PAGE:
                        issues.append(f"APK ZIP payload is not 16 KB aligned (offset={payload})")
                print(f"{'FAIL' if issues else 'PASS'} {path.name}: {entry.filename}")
            errors.extend(f"{entry.filename}: {issue}" for issue in issues)
    if not count:
        print(f"INFO {path.name}: no 64-bit native libraries")
    return errors


def main():
    if len(sys.argv) < 2:
        print(__doc__, file=sys.stderr)
        return 2
    failed = False
    for filename in sys.argv[1:]:
        path = Path(filename)
        try:
            errors = check_archive(path)
        except (OSError, ValueError, zipfile.BadZipFile, struct.error, IndexError) as error:
            errors = [str(error)]
        for error in errors:
            print(f"ERROR {path}: {error}", file=sys.stderr)
        failed |= bool(errors)
    return int(failed)


if __name__ == "__main__":
    sys.exit(main())
