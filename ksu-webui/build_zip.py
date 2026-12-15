#!/usr/bin/env python3
"""Pack the ShortcutBlocker KernelSU WebUI module into shortcut_blocker_ksu.zip.

The zip root (no wrapping folder) is the module: module.prop sits at its top,
exactly what the KernelSU manager installer expects.
"""
from pathlib import Path
import zipfile

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "shortcut_blocker_ksu.zip"

# (relative path in zip, unix mode)
FILES = [
    ("module.prop", 0o644),
    ("customize.sh", 0o755),
    ("service.sh", 0o755),
    ("post-fs-data.sh", 0o755),
    ("uninstall.sh", 0o755),
    ("webroot/index.html", 0o644),
    ("README.md", 0o644),
]


def main():
    with zipfile.ZipFile(OUT, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
        for rel, mode in FILES:
            src = ROOT / rel
            if not src.is_file():
                raise SystemExit(f"missing: {src}")
            info = zipfile.ZipInfo(rel, date_time=(2026, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.create_system = 3  # unix
            info.external_attr = (mode & 0xFFFF) << 16
            zf.writestr(info, src.read_bytes())
    print(f"wrote {OUT} ({OUT.stat().st_size} bytes)")
    for rel, _ in FILES:
        print("  " + rel)


if __name__ == "__main__":
    main()
