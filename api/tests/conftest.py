import os
import tempfile
import time
import uuid

import jwt
import pytest
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from fastapi.testclient import TestClient

ISS = "https://auth.musiwatch.local/"
AUD = "musiwatch-api"


def _siapkan_kunci() -> str:
    """Pakai kunci dari JWT_*_FILE bila ada; jika tidak, buat pasangan kunci sementara."""
    priv = os.environ.get("JWT_PRIVATE_KEY_FILE")
    pub = os.environ.get("JWT_PUBLIC_KEY_FILE")
    if priv and pub and os.path.exists(priv) and os.path.exists(pub):
        return open(priv).read()
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    pem_priv = key.private_bytes(
        serialization.Encoding.PEM,
        serialization.PrivateFormat.PKCS8,
        serialization.NoEncryption(),
    )
    pem_pub = key.public_key().public_bytes(
        serialization.Encoding.PEM,
        serialization.PublicFormat.SubjectPublicKeyInfo,
    )
    d = tempfile.mkdtemp()
    priv_path, pub_path = os.path.join(d, "jwt.pem"), os.path.join(d, "jwt.pub")
    open(priv_path, "wb").write(pem_priv)
    open(pub_path, "wb").write(pem_pub)
    os.environ["JWT_PRIVATE_KEY_FILE"] = priv_path
    os.environ["JWT_PUBLIC_KEY_FILE"] = pub_path
    return pem_priv.decode()


PRIVATE_PEM = _siapkan_kunci()


def buat_token(region="ilir-barat", role="petugas", aud=AUD, exp_delta=900):
    now = int(time.time())
    claims = {
        "sub": "u-test", "role": role, "region": region,
        "iss": ISS, "aud": aud, "iat": now, "exp": now + exp_delta,
        "jti": str(uuid.uuid4()),
    }
    return jwt.encode(claims, PRIVATE_PEM, algorithm="RS256")


@pytest.fixture(scope="session")
def client():
    from app.main import app
    with TestClient(app) as c:
        yield c


@pytest.fixture
def token_ilir_barat():
    return buat_token(region="ilir-barat")


@pytest.fixture
def token_audiens_lain():
    return buat_token(aud="dashboard-web")


@pytest.fixture
def token_kedaluwarsa():
    return buat_token(exp_delta=-60)
