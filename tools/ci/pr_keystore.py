#!/usr/bin/env python3
"""Write the signing keystore for one pull request's builds.

The key is derived from the PR_KEY_SEED secret and the PR number, so every build of a PR is
signed with the same key (Android only installs an update signed with the same key), each PR
has its own key, and no key has to be stored. The certificate uses fixed dates and a
deterministic ECDSA signature, so it is identical on every run.

Usage: PR_KEY_SEED=... pr_keystore.py <pr number> <output .p12> <password>
The key alias is "pr".
"""
import datetime
import hashlib
import hmac
import os
import sys

from cryptography import x509
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.serialization import BestAvailableEncryption, pkcs12
from cryptography.x509.oid import NameOID

# Order of the P-256 group.
P256_ORDER = 0xFFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551


def derive(seed: bytes, pr: int, purpose: str) -> int:
    digest = hmac.new(seed, f"beatstudio-pr-{pr}-{purpose}".encode(), hashlib.sha512).digest()
    return int.from_bytes(digest, "big")


def main() -> None:
    pr, out, password = int(sys.argv[1]), sys.argv[2], sys.argv[3]
    seed = os.environ["PR_KEY_SEED"].encode()

    key = ec.derive_private_key(derive(seed, pr, "key") % (P256_ORDER - 1) + 1, ec.SECP256R1())
    name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, f"Beatstudio PR {pr}")])
    cert = (
        x509.CertificateBuilder()
        .subject_name(name)
        .issuer_name(name)
        .public_key(key.public_key())
        .serial_number(derive(seed, pr, "serial") >> (512 - 159))  # positive, under 20 bytes
        .not_valid_before(datetime.datetime(2026, 1, 1, tzinfo=datetime.timezone.utc))
        .not_valid_after(datetime.datetime(2126, 1, 1, tzinfo=datetime.timezone.utc))
        .sign(key, hashes.SHA256(), ecdsa_deterministic=True)
    )
    with open(out, "wb") as f:
        f.write(pkcs12.serialize_key_and_certificates(
            b"pr", key, cert, None, BestAvailableEncryption(password.encode())))


if __name__ == "__main__":
    main()
