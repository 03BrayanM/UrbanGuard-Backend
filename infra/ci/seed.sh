#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
CI_DIR="$ROOT_DIR/infra/ci"
COMPOSE="$CI_DIR/compose.sh"

for attempt in $(seq 1 60); do
  if "$COMPOSE" exec -T postgres sh -c 'pg_isready -U "$POSTGRES_USER" -d "$POSTGRES_DB"' >/dev/null 2>&1; then
    break
  fi
  if [[ "$attempt" -eq 60 ]]; then
    echo "ERROR: PostgreSQL no está listo" >&2
    exit 1
  fi
  sleep 2
done

seed_db() {
  local db_var="$1"
  local file="$2"
  "$COMPOSE" exec -T postgres sh -c "psql -v ON_ERROR_STOP=1 -U \"\$POSTGRES_USER\" -d \"\$$db_var\"" < "$file"
}

query_db() {
  local db_var="$1"
  local sql="$2"
  "$COMPOSE" exec -T postgres sh -c "psql -v ON_ERROR_STOP=1 -tA -U \"\$POSTGRES_USER\" -d \"\$$db_var\" -c \"$sql\""
}

seed_db IDENTITY_DB_NAME "$CI_DIR/seed-identity.sql"
seed_db COMMUNITY_DB_NAME "$CI_DIR/seed-community.sql"
seed_db SECURITY_DB_NAME "$CI_DIR/seed-security.sql"

[[ "$(query_db IDENTITY_DB_NAME "SELECT count(*) FROM users WHERE user_id LIKE 'auth0|zap-%'")" == "3" ]]
[[ "$(query_db COMMUNITY_DB_NAME "SELECT count(*) FROM residential_complexes WHERE id = '11111111-1111-4111-8111-111111111111'")" == "1" ]]
[[ "$(query_db COMMUNITY_DB_NAME "SELECT count(*) FROM units WHERE complex_id = '11111111-1111-4111-8111-111111111111'")" == "2" ]]
[[ "$(query_db COMMUNITY_DB_NAME "SELECT count(*) FROM memberships WHERE complex_id = '11111111-1111-4111-8111-111111111111'")" == "3" ]]
[[ "$(query_db SECURITY_DB_NAME "SELECT count(*) FROM checkpoints WHERE id = '55555555-5555-4555-8555-555555555555'")" == "1" ]]
[[ "$(query_db SECURITY_DB_NAME "SELECT count(*) FROM checkpoint_tag_assignments WHERE id = '77777777-7777-4777-8777-777777777777'")" == "1" ]]
[[ "$(query_db SECURITY_DB_NAME "SELECT count(*) FROM patrol_routes WHERE id = '66666666-6666-4666-8666-666666666666'")" == "1" ]]
[[ "$(query_db SECURITY_DB_NAME "SELECT count(*) FROM route_checkpoints WHERE route_id = '66666666-6666-4666-8666-666666666666'")" == "1" ]]

echo "Seeds CI verificados"
