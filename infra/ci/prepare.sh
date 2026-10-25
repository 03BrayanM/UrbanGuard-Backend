#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
CI_DIR="$ROOT_DIR/infra/ci"
GENERATED_DIR="$CI_DIR/.generated"
SECRETS_DIR="$GENERATED_DIR/secrets"
MOCK_DIR="$GENERATED_DIR/mock-oauth"
TOKENS_DIR="$GENERATED_DIR/tokens"
ENV_FILE="$GENERATED_DIR/ci.env"
ISSUER="http://mock-oauth:8484"
AUDIENCE="https://urbanguard.com"

if [[ ! -d "$CI_DIR/mock-oauth-config.json" ]]; then
  echo "ERROR: infra/ci/mock-oauth-config.json debe existir como directorio" >&2
  exit 1
fi

umask 077
mkdir -p "$GENERATED_DIR" "$SECRETS_DIR" "$MOCK_DIR" "$TOKENS_DIR"
chmod 755 "$GENERATED_DIR" "$MOCK_DIR"

write_secret() {
  local name="$1"
  local value="$2"
  local path="$SECRETS_DIR/$name"
  if [[ ! -s "$path" ]]; then
    printf '%s' "$value" > "$path"
  fi
  chmod 600 "$path"
}

write_secret "postgres_admin_password" "$(openssl rand -hex 16)"
write_secret "identity_db_password" "$(openssl rand -hex 16)"
write_secret "community_db_password" "$(openssl rand -hex 16)"
write_secret "security_db_password" "$(openssl rand -hex 16)"
write_secret "notification_db_password" "$(openssl rand -hex 16)"
write_secret "rabbitmq_password" "$(openssl rand -hex 16)"
write_secret "internal_shared_secret" "$(openssl rand -hex 16)"
write_secret "auth0_client_secret" "$(openssl rand -hex 16)"
write_secret "join_code_hmac_secret" "$(openssl rand -base64 32 | tr -d '\n')"
write_secret "visitor_token_encryption_key" "$(openssl rand -base64 32 | tr -d '\n')"
write_secret "activation_fixed_code" "123456"
write_secret "fcm_service_account.json" "{}"

: > "$ENV_FILE"
while IFS= read -r line || [[ -n "$line" ]]; do
  case "$line" in
    AUTH0_DOMAIN=*|AUTH0_ISSUER_URI=*|JWT_ISSUER_URI=*|AUTH0_MANAGEMENT_AUDIENCE=*|AUTH0_AUDIENCE=*|JWT_AUDIENCE=*|AUTH0_CLIENT_ID=*|AUTH0_ADMIN_ROLE_ID=*|AUTH0_RESIDENT_ROLE_ID=*|AUTH0_GUARD_ROLE_ID=*|FCM_ENABLED=*|NOTIFICATION_PROFILES=*|CLOUDINARY_CLOUD_NAME=*|CLOUDINARY_API_KEY=*|CLOUDINARY_API_SECRET=*)
      continue
      ;;
  esac
  printf '%s\n' "$line" >> "$ENV_FILE"
done < "$ROOT_DIR/.env.example"

cat >> "$ENV_FILE" <<EOF
JWT_ISSUER_URI=$ISSUER
AUTH0_ISSUER_URI=$ISSUER
JWT_AUDIENCE=$AUDIENCE
AUTH0_AUDIENCE=$AUDIENCE
AUTH0_DOMAIN=ci.invalid
AUTH0_MANAGEMENT_AUDIENCE=https://ci.invalid/api/v2/
AUTH0_CLIENT_ID=ci-fake-client
AUTH0_ADMIN_ROLE_ID=rol_ci_admin
AUTH0_RESIDENT_ROLE_ID=rol_ci_resident
AUTH0_GUARD_ROLE_ID=rol_ci_guard
FCM_ENABLED=false
NOTIFICATION_PROFILES=prototype
CLOUDINARY_CLOUD_NAME=xxx
CLOUDINARY_API_KEY=xxx
CLOUDINARY_API_SECRET=xxx
EOF
chmod 644 "$ENV_FILE"

PYTHON_BIN="${PYTHON_BIN:-python3}"
if ! "$PYTHON_BIN" -c 'import jwt, cryptography' >/dev/null 2>&1; then
  VENV_DIR="$GENERATED_DIR/venv"
  if [[ ! -x "$VENV_DIR/bin/python" ]]; then
    "$PYTHON_BIN" -m venv --system-site-packages "$VENV_DIR"
  fi
  PYTHON_BIN="$VENV_DIR/bin/python"
  if ! "$PYTHON_BIN" -c 'import jwt, cryptography' >/dev/null 2>&1; then
    "$PYTHON_BIN" -m pip install --quiet --disable-pip-version-check pyjwt cryptography
  fi
fi

"$PYTHON_BIN" "$CI_DIR/make_tokens.py" \
  --output-dir "$GENERATED_DIR" \
  --issuer "$ISSUER" \
  --audience "$AUDIENCE"

chmod 644 "$MOCK_DIR"/*.json "$MOCK_DIR/nginx.conf" "$MOCK_DIR/rsa_public.pem"
chmod 600 "$MOCK_DIR/rsa_private.pem"
chmod 700 "$SECRETS_DIR" "$TOKENS_DIR"

"$PYTHON_BIN" - "$GENERATED_DIR" "$ISSUER" "$AUDIENCE" <<'PY'
import pathlib
import sys

import jwt
from cryptography.hazmat.primitives import serialization

root = pathlib.Path(sys.argv[1])
issuer = sys.argv[2]
audience = sys.argv[3]
public_key = serialization.load_pem_public_key((root / "mock-oauth" / "rsa_public.pem").read_bytes())
expected = {"admin": "ADMIN", "guard": "GUARD", "resident": "RESIDENT"}

for role, claim in expected.items():
    token = (root / "tokens" / f"{role}.jwt").read_text(encoding="utf-8")
    payload = jwt.decode(token, public_key, algorithms=["RS256"], audience=audience, issuer=issuer)
    if payload["https://urbanguard.com/rol"] != claim:
        raise SystemExit(f"Rol inesperado en token {role}")
    if not payload["sub"].startswith("auth0|zap-"):
        raise SystemExit(f"Subject inesperado en token {role}")
    if token.endswith("\n"):
        raise SystemExit(f"El token {role} termina en salto de línea")

for path in (root / "secrets").iterdir():
    if path.is_file() and path.read_bytes().endswith(b"\n"):
        raise SystemExit(f"El secreto {path.name} termina en salto de línea")
PY

echo "Preparación CI completa en infra/ci/.generated"
