#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
TOKENS_DIR="$ROOT_DIR/infra/ci/.generated/tokens"
REPORTS_DIR="$ROOT_DIR/infra/ci/.generated/zap-reports"
PLAN="$ROOT_DIR/.zap/automation.yaml"
IMAGE="${ZAP_IMAGE:-ghcr.io/zaproxy/zaproxy:stable}"
rendered_plan=""

cleanup_rendered_plan() {
  if [[ -n "${rendered_plan:-}" ]]; then
    rm -f "$rendered_plan"
  fi
}
trap cleanup_rendered_plan EXIT

if [[ ! -f "$PLAN" ]]; then
  echo "ERROR: falta .zap/automation.yaml" >&2
  exit 1
fi

if [[ "$#" -gt 0 ]]; then
  roles=("$@")
else
  roles=(admin guard resident)
fi

mkdir -p "$REPORTS_DIR"
chmod 777 "$REPORTS_DIR"

scan_minutes_for() {
  case "$1" in
    admin) printf '8' ;;
    guard) printf '6' ;;
    resident) printf '6' ;;
    *) return 1 ;;
  esac
}

report_names() {
  local report="$1"
  if command -v jq >/dev/null 2>&1; then
    jq -r '[.site[]?.alerts[]? | select(.riskcode == "3") | .name] | unique | .[]' "$report"
  else
    python3 - "$report" <<'PY'
import json
import sys

with open(sys.argv[1], encoding="utf-8") as handle:
    data = json.load(handle)
names = sorted({alert.get("name", "sin nombre") for site in data.get("site", []) for alert in site.get("alerts", []) if str(alert.get("riskcode")) == "3"})
for name in names:
    print(name)
PY
  fi
}

expect_http() {
  local expected="$1"
  local description="$2"
  local url="$3"
  local token="$4"
  local code
  code="$(curl -s -o /dev/null -w "%{http_code}" -H "Authorization: Bearer $token" "$url")" || code="000"
  if [[ "$code" != "$expected" ]]; then
    echo "ERROR: $description: esperado HTTP $expected, recibido $code" >&2
    exit 1
  fi
}

for role in admin guard resident; do
  if [[ ! -s "$TOKENS_DIR/$role.jwt" ]]; then
    echo "ERROR: falta token para rol $role" >&2
    exit 1
  fi
done

admin_token="$(cat "$TOKENS_DIR/admin.jwt")"
guard_token="$(cat "$TOKENS_DIR/guard.jwt")"
resident_token="$(cat "$TOKENS_DIR/resident.jwt")"

expect_http 200 "GET /api/users/me (admin)" "http://localhost:8080/api/users/me" "$admin_token"
expect_http 200 "GET /api/users/me (guard)" "http://localhost:8080/api/users/me" "$guard_token"
expect_http 200 "GET /api/users/me (resident)" "http://localhost:8080/api/users/me" "$resident_token"
expect_http 200 "GET checkpoints (admin)" "http://localhost:8080/api/complexes/11111111-1111-4111-8111-111111111111/checkpoints" "$admin_token"
expect_http 403 "GET checkpoints (resident)" "http://localhost:8080/api/complexes/11111111-1111-4111-8111-111111111111/checkpoints" "$resident_token"

overall_status=0
for role in "${roles[@]}"; do
  token_file="$TOKENS_DIR/$role.jwt"
  if [[ ! -s "$token_file" ]]; then
    echo "ERROR: falta token para rol $role" >&2
    exit 1
  fi
  scan_minutes="$(scan_minutes_for "$role")" || {
    echo "ERROR: rol no soportado: $role" >&2
    exit 1
  }

  report="$REPORTS_DIR/zap-$role.json"
  rendered_plan="$ROOT_DIR/infra/ci/.generated/zap-plan-$role.yaml"
  ZAP_TOKEN="$(cat "$token_file")"
  ZAP_ROLE="$role"
  export ZAP_TOKEN ZAP_ROLE
  rm -f "$report"
  sed -e "s/maxScanDurationInMins: 8/maxScanDurationInMins: $scan_minutes/" \
    -e "s|\${ZAP_TOKEN}|$ZAP_TOKEN|g" \
    -e "s|\${ZAP_ROLE}|$ZAP_ROLE|g" "$PLAN" > "$rendered_plan"
  chmod 644 "$rendered_plan"

  echo "Ejecutando ZAP para rol $role (${scan_minutes} minutos)"
  set +e
  docker run --rm --network host \
    -v "$rendered_plan:/zap/wrk/automation.yaml:ro" \
    -v "$REPORTS_DIR:/zap/wrk/reports:rw" \
    -e ZAP_TOKEN \
    -e ZAP_ROLE \
    "$IMAGE" \
    zap.sh -cmd -port 8090 -autorun /zap/wrk/automation.yaml
  status=$?
  set -e

  if [[ "$status" -ne 0 && "$status" -ne 1 && "$status" -ne 2 ]]; then
    echo "ERROR: ZAP terminó con código $status para rol $role" >&2
    exit 1
  fi
  if [[ ! -s "$report" ]]; then
    echo "ERROR: no se generó $report" >&2
    exit 1
  fi

  high_alerts="$(report_names "$report")"
  if [[ -n "$high_alerts" ]]; then
    echo "Hallazgos de riesgo alto para rol $role:" >&2
    printf '%s\n' "$high_alerts" >&2
    overall_status=1
  else
    echo "Sin hallazgos de riesgo alto para rol $role"
  fi
  rm -f "$rendered_plan"
  rendered_plan=""
done

exit "$overall_status"
