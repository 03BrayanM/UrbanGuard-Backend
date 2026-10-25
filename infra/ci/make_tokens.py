#!/usr/bin/env python3
import argparse
import base64
import json
import os
import time
from pathlib import Path

import jwt
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa


def b64url(value: int) -> str:
    raw = value.to_bytes((value.bit_length() + 7) // 8, "big")
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode("ascii")


def load_or_create_key(private_path: Path, public_path: Path):
    if private_path.exists():
        private_key = serialization.load_pem_private_key(private_path.read_bytes(), password=None)
    else:
        private_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        private_path.write_bytes(
            private_key.private_bytes(
                encoding=serialization.Encoding.PEM,
                format=serialization.PrivateFormat.PKCS8,
                encryption_algorithm=serialization.NoEncryption(),
            )
        )
        os.chmod(private_path, 0o600)

    public_key = private_key.public_key()
    public_path.write_bytes(
        public_key.public_bytes(
            encoding=serialization.Encoding.PEM,
            format=serialization.PublicFormat.SubjectPublicKeyInfo,
        )
    )
    return private_key, public_key


def write_json(path: Path, value) -> None:
    path.write_text(json.dumps(value, indent=2) + "\n", encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--output-dir", required=True)
    parser.add_argument("--issuer", default="http://mock-oauth:8484")
    parser.add_argument("--audience", default="https://urbanguard.com")
    parser.add_argument("--ttl-seconds", type=int, default=21600)
    args = parser.parse_args()

    output_dir = Path(args.output_dir).resolve()
    oidc_dir = output_dir / "mock-oauth"
    tokens_dir = output_dir / "tokens"
    oidc_dir.mkdir(parents=True, exist_ok=True)
    tokens_dir.mkdir(parents=True, exist_ok=True)

    private_path = oidc_dir / "rsa_private.pem"
    public_path = oidc_dir / "rsa_public.pem"
    private_key, public_key = load_or_create_key(private_path, public_path)

    numbers = public_key.public_numbers()
    kid = "urbanguard-ci"
    write_json(
        oidc_dir / "jwks.json",
        {
            "keys": [
                {
                    "kty": "RSA",
                    "use": "sig",
                    "alg": "RS256",
                    "kid": kid,
                    "n": b64url(numbers.n),
                    "e": b64url(numbers.e),
                }
            ]
        },
    )

    issuer = args.issuer.rstrip("/")
    write_json(
        oidc_dir / "openid-configuration.json",
        {
            "issuer": issuer,
            "jwks_uri": f"{issuer}/jwks.json",
            "authorization_endpoint": f"{issuer}/authorize",
            "token_endpoint": f"{issuer}/token",
            "response_types_supported": ["code"],
            "subject_types_supported": ["public"],
            "id_token_signing_alg_values_supported": ["RS256"],
        },
    )

    (oidc_dir / "nginx.conf").write_text(
        """server {
    listen 8484;
    server_name mock-oauth;
    root /usr/share/nginx/html;

    location = /.well-known/openid-configuration {
        default_type application/json;
        try_files /openid-configuration.json =404;
    }

    location = /jwks.json {
        default_type application/json;
        try_files /jwks.json =404;
    }

    location = /healthz {
        access_log off;
        default_type text/plain;
        return 200 "ok\\n";
    }

    location / {
        try_files $uri =404;
    }
}
""",
        encoding="utf-8",
    )

    now = int(time.time())
    roles = {
        "admin": ("ADMIN", "auth0|zap-admin", "zap-admin@example.test", "ZAP Admin", True),
        "guard": ("GUARD", "auth0|zap-guard", "zap-guard@example.test", "ZAP Guard", False),
        "resident": ("RESIDENT", "auth0|zap-resident", "zap-resident@example.test", "ZAP Resident", False),
    }

    for filename, (role, subject, email, name, staff) in roles.items():
        claims = {
            "iss": issuer,
            "aud": args.audience,
            "sub": subject,
            "iat": now,
            "nbf": now,
            "exp": now + args.ttl_seconds,
            "email": email,
            "email_verified": True,
            "name": name,
            "https://urbanguard.com/name": name,
            "https://urbanguard.com/rol": role,
            "https://urbanguard.com/staff": staff,
            "https://urbanguard.com/auth_time": now,
        }
        token = jwt.encode(claims, private_key, algorithm="RS256", headers={"kid": kid})
        token_path = tokens_dir / f"{filename}.jwt"
        token_path.write_text(token, encoding="utf-8")
        os.chmod(token_path, 0o600)

    verification = jwt.decode(
        (tokens_dir / "admin.jwt").read_text(encoding="utf-8"),
        public_key,
        algorithms=["RS256"],
        audience=args.audience,
        issuer=issuer,
    )
    if verification["https://urbanguard.com/rol"] != "ADMIN":
        raise SystemExit("Token verification failed")


if __name__ == "__main__":
    main()
