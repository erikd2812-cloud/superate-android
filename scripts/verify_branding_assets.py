#!/usr/bin/env python3
"""Verify the exact Supérate master logo and app-icon derivative are bundled."""
from hashlib import sha256
from pathlib import Path
import struct
import sys

ROOT = Path(__file__).resolve().parents[1]
MASTER = ROOT / "app/src/main/assets/branding/superate_logo_master.png"
ICON = ROOT / "app/src/main/res/drawable-nodpi/superate_launcher_foreground.png"

EXPECTED = {
    MASTER: ("0785c0a1512341f2b0b66577fcff2cccf5587d9e5dc1675feb125a1e404aa03d", (1254, 1254)),
    ICON: ("74b04a1e9ee370f3aa225023e6d9f2a009056ffbca95f51f9ee80828e3fe0b21", (432, 432)),
}

def png_info(path: Path):
    data = path.read_bytes()
    if data[:8] != b"\x89PNG\r\n\x1a\n":
        raise ValueError(f"{path} is not a PNG")
    width, height, bit_depth, color_type = struct.unpack(">IIBB", data[16:26])
    if bit_depth != 8 or color_type != 6:
        raise ValueError(f"{path} must be 8-bit RGBA PNG (got bit_depth={bit_depth}, color_type={color_type})")
    return data, (width, height)

for path, (expected_hash, expected_size) in EXPECTED.items():
    if not path.is_file():
        print(f"Missing required official branding asset: {path.relative_to(ROOT)}", file=sys.stderr)
        sys.exit(1)
    data, size = png_info(path)
    digest = sha256(data).hexdigest()
    if size != expected_size:
        print(f"Wrong dimensions for {path.relative_to(ROOT)}: {size}; expected {expected_size}", file=sys.stderr)
        sys.exit(1)
    if digest != expected_hash:
        print(f"Unexpected image content for {path.relative_to(ROOT)}; use the exact supplied asset", file=sys.stderr)
        sys.exit(1)
    print(f"Verified {path.relative_to(ROOT)} — {size[0]}x{size[1]}, RGBA, SHA-256 OK")
