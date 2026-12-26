"""Headers of pictures by hand. A picture with a size but without its pixels is enough for SCAN."""

PNG_SIGN = b"\x89PNG\r\n\x1a\n"


def png(width: int, height: int) -> bytes:
    size = width.to_bytes(4, "big") + height.to_bytes(4, "big")
    return PNG_SIGN + b"\0\0\0\x0dIHDR" + size + b"\x08\0\0\0\0\0\0\0\0"


def part(name: int, content: bytes) -> bytes:
    return bytes([0xFF, name]) + (len(content) + 2).to_bytes(2, "big") + content


def size_part(width: int, height: int, name: int = 0xC0) -> bytes:
    return part(name, b"\x08" + height.to_bytes(2, "big") + width.to_bytes(2, "big") + b"\x01")


def jpeg(*parts: bytes) -> bytes:
    return b"\xff\xd8" + part(0xE0, b"JFIF\0") + b"".join(parts)
