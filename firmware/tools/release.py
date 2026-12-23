#!/usr/bin/env python3
"""Build and publish the single-App FreeInk firmware images."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import struct
import subprocess
import zlib


FIRMWARE = Path(__file__).resolve().parents[1]
BUILD = FIRMWARE / "build"
RELEASES = FIRMWARE / "releases"
DEFINES = (FIRMWARE / "src" / "fw_update.h").read_text(encoding="utf-8")


def define(name: str) -> str:
    match = re.search(rf"^#define {name}\s+(\S+)", DEFINES, re.MULTILINE)
    if not match:
        raise ValueError(f"Missing {name} in fw_update.h")
    return match.group(1)


def number(name: str) -> int:
    return int(define(name), 0)


BOOT = number("FW_BOOT_ADDRESS")
APP = number("FW_APP_ADDRESS")
META = number("FW_META_ADDRESS")
REQUEST = number("FW_REQUEST_ADDRESS")
END = number("FW_END_ADDRESS")
IDENTITY_OFFSET = number("FW_IDENTITY_OFFSET")
VERSION = define("FW_VERSION_NAME").strip('"')
VERSION_CODE = number("FW_VERSION_CODE")


def generate_linker(image: str, source: Path, destination: Path) -> None:
    origin, limit = (BOOT, APP) if image == "boot" else (APP, META)
    original = source.read_text(encoding="utf-8")
    memory = "ORIGIN = 0x00404000, LENGTH = 1012K"
    if original.count(memory) != 1:
        raise ValueError("Unexpected SDK FLASH declaration")
    script = original.replace(memory, f"ORIGIN = 0x{origin:08X}, LENGTH = {limit - origin}")
    if image == "app":
        marker = "    /* RAM */"
        if script.count(marker) != 1:
            raise ValueError("Could not locate the vector table in the SDK linker script")
        script = script.replace(
            marker,
            f"    .app_identity ORIGIN(FLASH) + {IDENTITY_OFFSET} :\n"
            "    {\n"
            "        KEEP(*(.app_identity))\n"
            "    } > FLASH\n\n" + marker,
        )
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_text(script, encoding="utf-8", newline="\n")


def validate_vectors(image: bytes, address: int, limit: int) -> None:
    if len(image) < 40 or len(image) > limit - address or len(image) % 4:
        raise ValueError(f"Invalid image size at 0x{address:08X}: {len(image)}")
    stack, entry = struct.unpack_from("<II", image)
    vector_base = struct.unpack_from("<I", image, 36)[0]
    if not 0x20000000 < stack <= 0x20013EA0 or stack % 8:
        raise ValueError(f"Invalid initial stack pointer: 0x{stack:08X}")
    if not entry & 1 or not address <= (entry & ~1) < address + len(image):
        raise ValueError(f"Invalid reset vector: 0x{entry:08X}")
    if vector_base != address:
        raise ValueError(f"Image linked for 0x{vector_base:08X}, expected 0x{address:08X}")


def package(board: str, board_id: int, destination: Path) -> dict:
    boot = (BUILD / f"freeink_{board}_boot.bin").read_bytes()
    app = (BUILD / f"freeink_{board}_app.bin").read_bytes()
    validate_vectors(boot, BOOT, APP)
    validate_vectors(app, APP, META)
    identity = struct.unpack_from("<III", app, IDENTITY_OFFSET)
    if identity != (number("FW_IDENTITY_MAGIC"), board_id, VERSION_CODE):
        raise ValueError(f"{board} image identity does not match this release")

    crc = zlib.crc32(app)
    fields = struct.pack("<IIII", board_id, VERSION_CODE, len(app), crc)
    descriptor = (
        struct.pack("<I", number("FW_RECORD_MAGIC"))
        + fields
        + struct.pack("<III", zlib.crc32(fields), 0xFFFFFFFF, 0xFFFFFFFF)
    )
    install = bytearray(b"\xff" * (END - BOOT))
    install[: len(boot)] = boot
    install[APP - BOOT : APP - BOOT + len(app)] = app
    install[META - BOOT : META - BOOT + len(descriptor)] = descriptor
    # The request sector stays erased. Nothing beyond the original App range
    # is included in the image.
    assert REQUEST == META + 4096 and END == REQUEST + 4096

    app_name = f"freeink_{board}_app.bin"
    install_name = f"freeink_{board}_install.bin"
    (BUILD / install_name).write_bytes(install)
    (destination / app_name).write_bytes(app)
    (RELEASES / install_name).write_bytes(install)
    print(f"{board}: boot {len(boot)} B, app {len(app)} B, install {len(install)} B")
    return {
        "boardId": board_id,
        "url": f"v{VERSION}/{app_name}",
        "size": len(app),
        "crc32": crc,
        "sha256": hashlib.sha256(app).hexdigest(),
        "installUrl": install_name,
        "installSha256": hashlib.sha256(install).hexdigest(),
    }


def build_release(jobs: int, package_only: bool) -> None:
    boards = {"ZKC21V": 21, "ZKC42V": 42}
    if not package_only:
        for board in boards:
            for directory in (FIRMWARE / "gcc", FIRMWARE / "boot" / "gcc"):
                subprocess.run(
                    ["make", "-C", str(directory), f"BOARD={board}", "-B", f"-j{jobs}"],
                    check=True,
                )
    destination = RELEASES / f"v{VERSION}"
    destination.mkdir(parents=True, exist_ok=True)
    manifest = {
        "schemaVersion": 1,
        "version": VERSION,
        "versionCode": VERSION_CODE,
        "bootProtocol": number("FW_BOOT_PROTOCOL"),
        "appAddress": APP,
        "boards": {board: package(board, board_id, destination)
                   for board, board_id in boards.items()},
    }
    (RELEASES / "latest.json").write_text(
        json.dumps(manifest, indent=2) + "\n", encoding="utf-8", newline="\n"
    )


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    linker = commands.add_parser("linker", help="Generate a bounded linker script")
    linker.add_argument("image", choices=("app", "boot"))
    linker.add_argument("source", type=Path)
    linker.add_argument("destination", type=Path)
    release = commands.add_parser("release", help="Build both boards and publish files")
    release.add_argument("-j", "--jobs", type=int, default=4)
    release.add_argument("--package-only", action="store_true")
    args = parser.parse_args()
    if args.command == "linker":
        generate_linker(args.image, args.source, args.destination)
    else:
        build_release(args.jobs, args.package_only)


if __name__ == "__main__":
    main()
