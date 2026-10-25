#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
ENV_FILE="$ROOT_DIR/infra/ci/.generated/ci.env"
PROJECT_NAME="${COMPOSE_PROJECT_NAME:-urbanguard-ci}"

if [[ ! -f "$ENV_FILE" ]]; then
  echo "ERROR: ejecuta infra/ci/prepare.sh antes de compose.sh" >&2
  exit 1
fi

exec docker compose \
  -p "$PROJECT_NAME" \
  --env-file "$ENV_FILE" \
  -f "$ROOT_DIR/docker-compose.yml" \
  -f "$ROOT_DIR/infra/ci/docker-compose.ci.yml" \
  "$@"
