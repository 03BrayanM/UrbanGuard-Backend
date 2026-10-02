#!/bin/sh
set -eu

ROLE_INPUT="${1:-norole}"

case "$ROLE_INPUT" in
  admin|ADMIN)
    CLIENT_ID="zap-admin"
    ROL="admin"
    ;;
  resident|RESIDENT)
    CLIENT_ID="zap-resident"
    ROL="resident"
    ;;
  guard|GUARD)
    CLIENT_ID="zap-guard"
    ROL="guard"
    ;;
  norole|NOROLE)
    CLIENT_ID="zap-norole"
    ROL="norole"
    ;;
  *)
    echo "Usage: $0 [admin|resident|guard|norole]" >&2
    exit 1
    ;;
esac

COMPOSE_FILE_OPTION=""
# Allow override files if needed
# Detect network
NETWORK="${COMPOSE_NETWORK:-}"

if [ -z "$NETWORK" ]; then
  MOCK_CONTAINER=$(docker compose -f docker-compose.yml -f docker-compose.ci.yml ps -q mock-oauth 2>/dev/null || true)
  if [ -n "$MOCK_CONTAINER" ]; then
    NETWORK=$(docker inspect --format '{{range $k,$v := .NetworkSettings.Networks}}{{$k}}{{end}}' "$MOCK_CONTAINER" 2>/dev/null | awk '{print $1}')
  fi
fi

if [ -z "$NETWORK" ]; then
  echo "Failed to detect compose network. Set COMPOSE_NETWORK env var or ensure compose is running." >&2
  exit 1
fi

ISSUER_URL="http://mock-oauth:8080/default/token"

docker pull -q curlimages/curl:8.10.0 >/dev/null 2>&1 || true
ERR_TMP=$(mktemp)
RESPONSE=$(docker run --rm --network "$NETWORK" curlimages/curl:8.10.0 -s \
  -d "grant_type=client_credentials" \
  -d "client_id=${CLIENT_ID}" \
  -d "client_secret=x" \
  "${ISSUER_URL}" 2>"$ERR_TMP") || {
  echo "curl failed" >&2
  rm -f "$ERR_TMP"
  exit 1
}
rm -f "$ERR_TMP"


ACCESS_TOKEN=$(printf '%s' "$RESPONSE" | python3 -c "
import sys, json

try:
    data = json.load(sys.stdin)
    token = data.get('access_token')
    if token:
        print(token)
        sys.exit(0)
    else:
        # try alternative keys
        print('', end='')
        sys.exit(1)
except Exception as e:
    pass
" 2>/dev/null || true)

if [ -z "$ACCESS_TOKEN" ]; then
  echo "Failed to extract access_token" >&2
  exit 1
fi

# Verify format has 3 segments
SEG_COUNT=$(printf '%s' "$ACCESS_TOKEN" | tr -cd '.' | wc -c)
if [ "$SEG_COUNT" -lt 2 ]; then
  echo "Token format unexpected (segments=$SEG_COUNT): $ACCESS_TOKEN" >&2
  exit 1
fi

printf '%s\n' "$ACCESS_TOKEN"
