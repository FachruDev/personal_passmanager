#!/usr/bin/env python3
"""Membuka file cadangan Brankas di komputer, tanpa aplikasinya.

Pakai:  pip install argon2-cffi cryptography
        python3 buka_brankas.py cadangan.brankas > isi.json
        python3 buka_brankas.py --pemulihan cadangan.brankas > isi.json

File lampiran ditulis ke folder "lampiran" di tempat perintah ini dijalankan.

Hasilnya TIDAK terenkripsi. Hapus setelah dipakai.
"""
import base64
import getpass
import hashlib
import json
import os
import re
import struct
import sys
import unicodedata

from argon2.low_level import Type, hash_secret_raw
from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.asymmetric.x25519 import X25519PrivateKey, X25519PublicKey
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.hashes import SHA256
from cryptography.hazmat.primitives.kdf.hkdf import HKDF


ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"


def multiply(a: int, b: int) -> int:
    product = 0
    for _ in range(8):
        if b & 1:
            product ^= a
        a = (a << 1) ^ (0x11B if a & 0x80 else 0)
        b >>= 1
    return product


def read_part(text: str) -> tuple[int, bytes]:
    clean = [c for c in text.upper() if c.isalnum()]
    if len(clean) != 33 or clean[0] not in "123" or any(c not in ALPHABET for c in clean[1:]):
        raise SystemExit("Bagian kunci pemulihan salah ketik.")
    number = 0
    for char in clean[1:]:
        number = number << 5 | ALPHABET.index(char)
    raw, x = number.to_bytes(20, "big"), int(clean[0])
    if hashlib.sha256(bytes([x]) + raw[:17]).digest()[:3] != raw[17:]:
        raise SystemExit("Bagian kunci pemulihan salah ketik.")
    return x, raw[:17]


def combine(first: str, second: str) -> bytes:
    (x1, a), (x2, b) = read_part(first), read_part(second)
    if x1 == x2 or a[:2] != b[:2]:
        raise SystemExit("Kedua bagian ini bukan pasangan.")
    inverse = next(i for i in range(1, 256) if multiply(x1 ^ x2, i) == 1)
    wa, wb = multiply(x2, inverse), multiply(x1, inverse)
    return bytes(multiply(p, wa) ^ multiply(q, wb) for p, q in zip(a[2:], b[2:]))


def hkdf(secret: bytes, info: bytes) -> bytes:
    return HKDF(SHA256(), 32, None, info).derive(secret)


def unseal(stretched: bytes, sender: bytes) -> bytes:
    pair = X25519PrivateKey.from_private_bytes(hkdf(stretched, b"brankas recovery key pair"))
    shared = pair.exchange(X25519PublicKey.from_public_bytes(sender))
    return hkdf(shared, b"brankas recovery slot" + sender + pair.public_key().public_bytes_raw())


def open_vault(blob: bytes, secret: bytes, recovery: bool) -> dict:
    magic, version, memory, iterations, lanes = struct.unpack(">4sBiii", blob[:17])
    if magic != b"BRNK" or version not in (1, 2):
        raise SystemExit("Ini bukan file cadangan Brankas.")
    header = 169 if version == 1 else 201
    slot = blob[93:header] if recovery else blob[17:93]
    salt, nonce, wrapped = slot[:16], slot[-60:-48], slot[-48:]
    wrapping = hash_secret_raw(secret, salt, iterations, memory, lanes, 32, Type.ID)
    try:
        if recovery and version == 2:
            wrapping = unseal(wrapping, slot[16:48])
        key = AESGCM(wrapping).decrypt(nonce, wrapped, blob[:17] + bytes([recovery]) + salt)
    except (InvalidTag, ValueError):
        raise SystemExit("Master password atau kunci pemulihan salah.")
    return json.loads(AESGCM(key).decrypt(blob[header:header + 12], blob[header + 12:], blob[:header]))["data"]


def save_files(data: dict) -> None:
    """Moves attached files out of the data and into a folder."""
    for item in data["items"]:
        for file in item.get("files", []):
            # The name comes from inside the backup, so it must not choose the folder.
            name = file["id"][:8] + "-" + re.sub(r"[^\w.\- ]", "_", file["name"])
            os.makedirs("lampiran", exist_ok=True)
            with open(os.path.join("lampiran", re.sub(r"[^\w.\- ]", "_", name)), "wb") as target:
                target.write(base64.b64decode(file.pop("base64")))


if __name__ == "__main__":
    arguments = [a for a in sys.argv[1:] if a != "--pemulihan"]
    by_parts = "--pemulihan" in sys.argv
    if len(arguments) != 1:
        raise SystemExit(__doc__)
    with open(arguments[0], "rb") as source:
        content = source.read()
    if by_parts:
        typed = combine(getpass.getpass("Bagian pertama: "), getpass.getpass("Bagian kedua: "))
    else:
        typed = unicodedata.normalize("NFKC", getpass.getpass("Master password: ")).encode()
    opened = open_vault(content, typed, by_parts)
    save_files(opened)
    print(json.dumps(opened, ensure_ascii=False, indent=2))
