# Self-signed TLS SAN certificate lifecycle, SHA-256 fingerprint calculation, and expiration renewal.
import datetime
import hashlib
import ipaddress
import os
import socket
import ssl
import threading

from server.config import (
    CERT_FILE,
    CERT_RENEW_BEFORE_DAYS,
    KEY_FILE,
    _run_cmd_quiet,
    logger,
)
from server.network_adapters import detect_adapters


class TlsCertManager:
    """Manages self-signed TLS SAN certificate generation and expiration renewal."""

    _fp_lock = threading.Lock()
    _fp_cache = {"key": None, "fp": ""}

    @staticmethod
    def _resolve_paths(cert_path=None, key_path=None):
        resolved_cert = CERT_FILE if (not cert_path or cert_path == "cert.pem") else cert_path
        resolved_key = KEY_FILE if (not key_path or key_path == "key.pem") else key_path
        return resolved_cert, resolved_key

    @staticmethod
    def _is_cert_valid(cert_path):
        try:
            from cryptography import x509

            with open(cert_path, "rb") as f:
                cert = x509.load_pem_x509_certificate(f.read())
            now = datetime.datetime.now(datetime.timezone.utc)
            not_after = getattr(cert, "not_valid_after_utc", None)
            if not_after is None:
                not_after = cert.not_valid_after.replace(tzinfo=datetime.timezone.utc)
            if (not_after - now) < datetime.timedelta(days=CERT_RENEW_BEFORE_DAYS):
                logger.info("[HTTPS] Existing certificate expired or expiring soon; regenerating.")
                return False
            return True
        except ImportError:
            return os.path.getsize(cert_path) > 0
        except Exception as e:
            logger.warning("[HTTPS] Could not validate existing cert.pem (%s); regenerating.", e)
            return False

    @classmethod
    def invalidate_fingerprint_cache(cls):
        with cls._fp_lock:
            cls._fp_cache = {"key": None, "fp": ""}

    @classmethod
    def get_cert_sha256_fingerprint(cls, cert_path=None):
        """Return lowercase SHA-256 hex digest of the DER-encoded server certificate, or empty string."""
        resolved_cert, _ = cls._resolve_paths(cert_path, None)
        if not resolved_cert:
            return ""
        try:
            st = os.stat(resolved_cert)
            if not os.path.isfile(resolved_cert):
                return ""
            cache_key = (os.path.abspath(resolved_cert), getattr(st, "st_mtime_ns", int(st.st_mtime * 1e9)), st.st_size)
        except OSError:
            return ""

        with cls._fp_lock:
            if cls._fp_cache["key"] == cache_key:
                return cls._fp_cache["fp"]

        fp = ""
        try:
            with open(resolved_cert, "r", encoding="utf-8") as f:
                pem_text = f.read()
            der_bytes = ssl.PEM_cert_to_DER_cert(pem_text)
            fp = hashlib.sha256(der_bytes).hexdigest().lower()
        except Exception:
            try:
                from cryptography import x509
                from cryptography.hazmat.primitives import hashes

                with open(resolved_cert, "rb") as f:
                    cert = x509.load_pem_x509_certificate(f.read())
                fp = cert.fingerprint(hashes.SHA256()).hex().lower()
            except Exception:
                fp = ""

        if fp:
            with cls._fp_lock:
                cls._fp_cache = {"key": cache_key, "fp": fp}
        return fp

    @classmethod
    def ensure_self_signed_cert(cls, cert_path=None, key_path=None):
        cert_path, key_path = cls._resolve_paths(cert_path, key_path)
        if os.path.exists(cert_path) and os.path.exists(key_path) and cls._is_cert_valid(cert_path):
            return cert_path, key_path

        for path in (cert_path, key_path):
            parent = os.path.dirname(path)
            if parent:
                os.makedirs(parent, exist_ok=True)

        logger.info("[HTTPS] Creating self-signed TLS certificate (%s, %s)...", cert_path, key_path)
        san_dns = ["localhost"]
        try:
            hname = socket.gethostname()
            if hname and hname not in san_dns:
                san_dns.append(hname)
        except Exception:
            pass

        seen_ips = {"127.0.0.1"}
        try:
            for ad in detect_adapters():
                a_ip = ad.get("ip")
                if a_ip:
                    seen_ips.add(a_ip)
        except Exception:
            pass
        try:
            local_ip = socket.gethostbyname(socket.gethostname())
            if local_ip:
                seen_ips.add(local_ip)
        except Exception:
            pass

        try:
            from cryptography import x509
            from cryptography.hazmat.primitives import hashes, serialization
            from cryptography.hazmat.primitives.asymmetric import ec, rsa
            from cryptography.x509.oid import ExtendedKeyUsageOID, NameOID

            try:
                key = ec.generate_private_key(ec.SECP256R1())
                is_rsa = False
            except Exception:
                key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
                is_rsa = True
            subject = issuer = x509.Name(
                [
                    x509.NameAttribute(NameOID.COUNTRY_NAME, "US"),
                    x509.NameAttribute(NameOID.ORGANIZATION_NAME, "Lazy Assistant"),
                    x509.NameAttribute(NameOID.COMMON_NAME, "LazyAssistant"),
                ]
            )
            san_list = [x509.DNSName(d) for d in san_dns]
            for ip in seen_ips:
                try:
                    san_list.append(x509.IPAddress(ipaddress.IPv4Address(ip)))
                except Exception:
                    pass

            now = datetime.datetime.now(datetime.timezone.utc)
            cert = (
                x509.CertificateBuilder()
                .subject_name(subject)
                .issuer_name(issuer)
                .public_key(key.public_key())
                .serial_number(x509.random_serial_number())
                .not_valid_before(now - datetime.timedelta(days=1))
                .not_valid_after(now + datetime.timedelta(days=365))
                .add_extension(x509.BasicConstraints(ca=True, path_length=None), critical=True)
                .add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]), critical=False)
                .add_extension(
                    x509.KeyUsage(
                        digital_signature=True,
                        key_encipherment=is_rsa,
                        key_cert_sign=True,
                        content_commitment=False,
                        data_encipherment=False,
                        key_agreement=False,
                        crl_sign=False,
                        encipher_only=False,
                        decipher_only=False,
                    ),
                    critical=True,
                )
                .add_extension(x509.SubjectAlternativeName(san_list), critical=False)
                .sign(key, hashes.SHA256())
            )

            key_format = (
                serialization.PrivateFormat.TraditionalOpenSSL
                if is_rsa
                else serialization.PrivateFormat.PKCS8
            )
            key_bytes = key.private_bytes(
                encoding=serialization.Encoding.PEM,
                format=key_format,
                encryption_algorithm=serialization.NoEncryption(),
            )
            fd = os.open(key_path, os.O_CREAT | os.O_WRONLY | os.O_TRUNC, 0o600)
            with os.fdopen(fd, "wb") as f:
                f.write(key_bytes)
            with open(cert_path, "wb") as f:
                f.write(cert.public_bytes(serialization.Encoding.PEM))
            logger.info("[HTTPS] Self-signed certificate created successfully: %s", cert_path)
            cls.invalidate_fingerprint_cache()
            return cert_path, key_path
        except Exception as e:
            try:
                san_entries = [f"DNS:{d}" for d in san_dns] + [f"IP:{ip}" for ip in seen_ips]
                cmd = [
                    "openssl",
                    "req",
                    "-x509",
                    "-newkey",
                    "rsa:2048",
                    "-nodes",
                    "-out",
                    cert_path,
                    "-keyout",
                    key_path,
                    "-days",
                    "365",
                    "-subj",
                    "/CN=LazyAssistant",
                    "-addext",
                    f"subjectAltName={','.join(san_entries)}",
                ]
                _run_cmd_quiet(cmd, timeout=10.0)
                if os.name == "posix":
                    try:
                        os.chmod(key_path, 0o600)
                    except Exception:
                        pass
                logger.info("[HTTPS] OpenSSL CLI generated certificate successfully: %s", cert_path)
                cls.invalidate_fingerprint_cache()
                return cert_path, key_path
            except Exception as sub_err:
                logger.warning("[HTTPS Warning] Could not auto-generate certificate (%s / %s).", e, sub_err)
                return None, None


def ensure_self_signed_cert(cert_path=None, key_path=None):
    return TlsCertManager.ensure_self_signed_cert(cert_path, key_path)


def get_cert_sha256_fingerprint(cert_path=None):
    return TlsCertManager.get_cert_sha256_fingerprint(cert_path)
