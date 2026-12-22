#!/usr/bin/env python3
"""Generate canonical FreeInk NFC NDEF launch payloads (URI + Android AAR).

Writing this two-record NDEF message to the tag's writable ISO 14443-3A Type 2
NFC chip (e.g. GT23NT081D / NT3H1201 / NT3H2211) lets an unlocked Android phone:
  1. Wake OM6626 from ULTRA_DEEP_SLEEP via the 13.56 MHz RF field (GPIO2 low).
  2. Auto-launch the FreeInk Android app immediately via AAR (no chooser popup).
  3. Pass the exact BLE address & board type to auto-connect over BLE.

Usage:
  python host/nfc_ndef.py --board ZKC42V
  python host/nfc_ndef.py --board ZKC21V
  python host/nfc_ndef.py --name ZKC42V --address A5:5A:00:00:42:C0 --pkg com.freeink.app
"""

from __future__ import annotations

import argparse
from urllib.parse import urlencode

DEFAULT_PKG = "com.freeink.app"

BOARD_PRESETS = {
    "ZKC21V": {"name": "ZKC21V", "address": "A5:5A:00:00:21:C0", "w": 128, "h": 250},
    "ZKC42V": {"name": "ZKC42V", "address": "A5:5A:00:00:42:C0", "w": 400, "h": 300},
}


def build_uri(name: str, address: str, width: int | None = None, height: int | None = None) -> str:
    params: dict[str, str | int] = {"v": 1, "addr": address.upper(), "name": name}
    if width and height:
        params["w"] = width
        params["h"] = height
    return f"freeink://tag?{urlencode(params)}"


def encode_ndef_record(tnf: int, rec_type: bytes, payload: bytes, *, mb: bool, me: bool) -> bytes:
    flags = (tnf & 0x07) | 0x10  # SR=1 (short record, payload < 256 B)
    if mb:
        flags |= 0x80
    if me:
        flags |= 0x40
    if len(payload) >= 256:
        raise ValueError("payload must be < 256 bytes for short record")
    return bytes([flags, len(rec_type), len(payload)]) + rec_type + payload


def encode_ndef_message(uri: str, package_name: str) -> bytes:
    # Record 1: Well-Known URI (0x00 prefix = no abbreviation for custom scheme)
    rec_uri = encode_ndef_record(
        tnf=0x01, rec_type=b"U", payload=b"\x00" + uri.encode("utf-8"), mb=True, me=False
    )
    # Record 2: Android Application Record (External Type "android.com:pkg")
    rec_aar = encode_ndef_record(
        tnf=0x04, rec_type=b"android.com:pkg", payload=package_name.encode("utf-8"), mb=False, me=True
    )
    return rec_uri + rec_aar


def encode_type2_tlv(ndef_msg: bytes) -> bytes:
    n = len(ndef_msg)
    if n < 0xFF:
        hdr = bytes([0x03, n])
    else:
        hdr = bytes([0x03, 0xFF, (n >> 8) & 0xFF, n & 0xFF])
    return hdr + ndef_msg + b"\xFE"


def main() -> None:
    ap = argparse.ArgumentParser(description="Generate FreeInk NFC NDEF launch record")
    ap.add_argument("--board", choices=sorted(BOARD_PRESETS), default="ZKC42V")
    ap.add_argument("--name", default=None, help="Advertised BLE name (e.g. ZKC42V-7E4C)")
    ap.add_argument("--address", default=None, help="Board's unique BLE MAC (e.g. E0:A3:10:96:7E:4C)")
    ap.add_argument("--pkg", default=DEFAULT_PKG, help="Android applicationId for AAR")
    args = ap.parse_args()

    preset = BOARD_PRESETS[args.board]
    addr = (args.address or preset["address"]).upper()
    if args.name:
        name = args.name
    elif args.address:
        tail = addr.replace(":", "")[-4:]
        name = f"{preset['name']}-{tail}"
    else:
        name = preset["name"]
    uri = build_uri(name, addr, preset["w"], preset["h"])
    msg = encode_ndef_message(uri, args.pkg)
    tlv = encode_type2_tlv(msg)

    print(f"Board   : {args.board}")
    print(f"URI     : {uri}")
    print(f"AAR     : {args.pkg}")
    print(f"NDEF    : {len(msg)} bytes")
    print(f"TLV hex : {tlv.hex(' ').upper()}")
    print("\nNFC Tools manual setup (before Android app is installed):")
    print(f"  1) Add record -> Custom URL / URI : {uri}")
    print(f"  2) Add record -> Application      : {args.pkg}")
    print("  3) Write to tag (Type 2 NDEF, fits easily in 1868-byte EEPROM)")


if __name__ == "__main__":
    main()
