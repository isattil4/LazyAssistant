# Pure-Python Ed25519 signature verification and public key/signature decoding helpers.
import base64
import hashlib
import hmac
import re

_ED25519_P = (1 << 255) - 19
_ED25519_L = (1 << 252) + 27742317777372353535851937790883648493
_ED25519_D = (-121665 * pow(121666, -1, _ED25519_P)) % _ED25519_P
_ED25519_I = pow(2, (_ED25519_P - 1) // 4, _ED25519_P)


def _ed_xrecover(y):
    p = _ED25519_P
    xx = ((y * y - 1) * pow((_ED25519_D * y * y + 1) % p, -1, p)) % p
    x = pow(xx, (p + 3) // 8, p)
    if (x * x - xx) % p != 0:
        x = (x * _ED25519_I) % p
    if (x * x - xx) % p != 0:
        raise ValueError("Invalid Ed25519 point: not on curve")
    if x % 2 != 0:
        x = p - x
    return x


_ED25519_BY = (4 * pow(5, -1, _ED25519_P)) % _ED25519_P
_ED25519_BX = _ed_xrecover(_ED25519_BY)
_ED25519_B = (_ED25519_BX, _ED25519_BY, 1, (_ED25519_BX * _ED25519_BY) % _ED25519_P)
_ED25519_ZERO = (0, 1, 1, 0)


def _ed_add(pt1, pt2):
    p = _ED25519_P
    x1, y1, z1, t1 = pt1
    x2, y2, z2, t2 = pt2
    a = ((y1 - x1) * (y2 - x2)) % p
    b = ((y1 + x1) * (y2 + x2)) % p
    c = (t1 * 2 * _ED25519_D * t2) % p
    d = (z1 * 2 * z2) % p
    e = (b - a) % p
    f = (d - c) % p
    g = (d + c) % p
    h = (b + a) % p
    return ((e * f) % p, (g * h) % p, (f * g) % p, (e * h) % p)


def _ed_scalarmult(pt, e):
    res = _ED25519_ZERO
    cur = pt
    while e > 0:
        if e & 1:
            res = _ed_add(res, cur)
        cur = _ed_add(cur, cur)
        e >>= 1
    return res


def _ed_encode_point(pt):
    p = _ED25519_P
    x, y, z, _ = pt
    inv_z = pow(z, -1, p)
    xp = (x * inv_z) % p
    yp = (y * inv_z) % p
    bits = yp | ((xp & 1) << 255)
    return bits.to_bytes(32, "little")


def _ed_decode_point(raw_bytes):
    if len(raw_bytes) != 32:
        raise ValueError("Invalid Ed25519 point length")
    p = _ED25519_P
    bits = int.from_bytes(raw_bytes, "little")
    y = bits & ((1 << 255) - 1)
    if y >= p:
        raise ValueError("Invalid Ed25519 y coordinate")
    x_sign = (bits >> 255) & 1
    x = _ed_xrecover(y)
    if (x & 1) != x_sign:
        if x == 0:
            raise ValueError("Invalid Ed25519 negative zero x")
        x = p - x
    return (x, y, 1, (x * y) % p)


def _ed25519_verify_pure(pub_bytes, sig_bytes, message_bytes):
    if len(pub_bytes) != 32 or len(sig_bytes) != 64:
        raise ValueError("Invalid Ed25519 key or signature length")
    a_pt = _ed_decode_point(pub_bytes)
    r_bytes = sig_bytes[:32]
    r_pt = _ed_decode_point(r_bytes)
    s = int.from_bytes(sig_bytes[32:], "little")
    if s >= _ED25519_L:
        raise ValueError("Ed25519 signature scalar out of range")
    h = hashlib.sha512(r_bytes + pub_bytes + message_bytes).digest()
    k = int.from_bytes(h, "little") % _ED25519_L
    lhs = _ed_encode_point(_ed_scalarmult(_ED25519_B, s))
    rhs = _ed_encode_point(_ed_add(r_pt, _ed_scalarmult(a_pt, k)))
    if not hmac.compare_digest(lhs, rhs):
        raise ValueError("Ed25519 signature mismatch")


def _decode_key_or_sig_bytes(raw_value):
    if not raw_value or not isinstance(raw_value, str):
        return b""
    cleaned = raw_value.strip()
    if re.fullmatch(r"[0-9a-fA-F]+", cleaned) and len(cleaned) % 2 == 0:
        return bytes.fromhex(cleaned)
    padded = cleaned + "=" * ((4 - len(cleaned) % 4) % 4)
    try:
        return base64.b64decode(padded, validate=True)
    except Exception:
        return base64.urlsafe_b64decode(padded)


def _load_ed25519_public_bytes(public_key_str):
    """Extract raw 32-byte Ed25519 public key from base64, hex, PEM, or DER."""
    key_str = (public_key_str or "").strip()
    if not key_str:
        raise ValueError("Ed25519 public key is not configured")
    try:
        from cryptography.hazmat.primitives import serialization
        from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PublicKey

        if "BEGIN PUBLIC KEY" in key_str:
            loaded = serialization.load_pem_public_key(key_str.encode("utf-8"))
            if not isinstance(loaded, Ed25519PublicKey):
                raise ValueError("Configured PEM public key is not Ed25519")
            return loaded.public_bytes(
                encoding=serialization.Encoding.Raw,
                format=serialization.PublicFormat.Raw,
            )
    except ImportError:
        if "BEGIN PUBLIC KEY" in key_str:
            lines = [
                ln.strip()
                for ln in key_str.splitlines()
                if ln.strip() and "BEGIN PUBLIC KEY" not in ln and "END PUBLIC KEY" not in ln
            ]
            der = base64.b64decode("".join(lines), validate=True)
            if len(der) == 44 and der[:12] == bytes.fromhex("302a300506032b6570032100"):
                return der[12:]
            raise ValueError("Unsupported PEM Ed25519 key without cryptography package")

    raw = _decode_key_or_sig_bytes(key_str)
    if len(raw) == 32:
        return raw
    if len(raw) == 44 and raw[:12] == bytes.fromhex("302a300506032b6570032100"):
        return raw[12:]
    raise ValueError("Configured public key is not a valid 32-byte Ed25519 key")
