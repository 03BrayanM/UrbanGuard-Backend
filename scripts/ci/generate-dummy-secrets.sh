#!/bin/sh
set -eu

ROOT_DIR="$(cd "$(dirname "$0")/../.." && pwd)"
SECRETS_DIR="$ROOT_DIR/.secrets"

mkdir -p "$SECRETS_DIR"

gen_base64() {
  # Genera 32 bytes aleatorios en base64
  openssl rand -base64 32 2>/dev/null || head -c 32 /dev/urandom | base64
}

gen_hex() {
  # Alternativa simple
  head -c 32 /dev/urandom | od -An -tx1 | tr -d ' '
}

# postgres_admin_password
echo "$(gen_base64)" > "$SECRETS_DIR/postgres_admin_password"
# identity_db_password
echo "$(gen_base64)" > "$SECRETS_DIR/identity_db_password"
# community_db_password
echo "$(gen_base64)" > "$SECRETS_DIR/community_db_password"
# internal_shared_secret
echo "$(gen_base64)" > "$SECRETS_DIR/internal_shared_secret"
# auth0_client_secret
echo "$(gen_base64)" > "$SECRETS_DIR/auth0_client_secret"
# join_code_hmac_secret
echo "$(gen_base64)" > "$SECRETS_DIR/join_code_hmac_secret"
# activation_fixed_code (4-5 dígitos fijos para CI)
printf "9999\n" > "$SECRETS_DIR/activation_fixed_code"

chmod 644 "$SECRETS_DIR"/* 2>/dev/null || true

echo "Secrets created in $SECRETS_DIR"
ls -la "$SECRETS_DIR"
