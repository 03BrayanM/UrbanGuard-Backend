"""Stub OIDC + identity para el E2E de la notificación de PQRS.

Un único servidor HTTP hace los tres papeles que necesitan los servicios en este
flujo, sin Auth0 ni identity-service reales:

- `GET /.well-known/openid-configuration` y `GET /jwks.json` para que Spring
  Security resuelva el `issuer-uri` y valide la firma del JWT.
- `GET /api/users/me` → identity (`IdentityClient.currentUserId`): devuelve el
  UUID público del administrador que firma la petición.
- `GET /api/users/internal/{publicId}` → identity (`IdentityClient.getUser`):
  nombres visibles para el detalle administrativo.

Variables de entorno: E2E_STUB_PORT, E2E_ISSUER, E2E_JWKS_PATH, E2E_ADMIN_ID,
E2E_STUB_LOG (opcional). Solo usa la librería estándar.
"""

import json
import os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(os.environ.get("E2E_STUB_PORT", "9099"))
ISSUER = os.environ.get("E2E_ISSUER", f"http://host.docker.internal:{PORT}")
JWKS_PATH = os.environ["E2E_JWKS_PATH"]
ADMIN_ID = os.environ["E2E_ADMIN_ID"]
LOG_PATH = os.environ.get("E2E_STUB_LOG", "")


def log(message):
    print(message, flush=True)
    if LOG_PATH:
        with open(LOG_PATH, "a", encoding="utf-8") as handle:
            handle.write(message + "\n")


def openid_configuration():
    return {
        "issuer": ISSUER,
        "jwks_uri": f"{ISSUER}/jwks.json",
        "authorization_endpoint": f"{ISSUER}/authorize",
        "token_endpoint": f"{ISSUER}/token",
        "userinfo_endpoint": f"{ISSUER}/userinfo",
        "end_session_endpoint": f"{ISSUER}/logout",
        "response_types_supported": ["code"],
        "response_modes_supported": ["query"],
        "grant_types_supported": ["authorization_code", "client_credentials"],
        "subject_types_supported": ["public"],
        "id_token_signing_alg_values_supported": ["RS256"],
        "scopes_supported": ["openid", "profile", "email"],
        "token_endpoint_auth_methods_supported": ["client_secret_post", "client_secret_basic"],
        "claims_supported": ["sub", "iss", "aud", "exp", "iat"],
        "code_challenge_methods_supported": ["S256"],
    }


def user_details(public_id):
    return {
        "userId": public_id,
        "email": "e2e@urbanguard.local",
        "nombres": "Ada",
        "apellidos": "Lovelace",
        "telefono": "+570000000000",
        "activo": True,
        "createdAt": "2026-01-01T00:00:00Z",
        "updatedAt": "2026-01-01T00:00:00Z",
    }


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def _send(self, status, payload):
        body = payload if isinstance(payload, bytes) else json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):  # noqa: N802 (API de BaseHTTPRequestHandler)
        path = self.path.split("?", 1)[0]
        log(f"GET {path}")
        if path == "/.well-known/openid-configuration":
            self._send(200, openid_configuration())
        elif path == "/jwks.json":
            with open(JWKS_PATH, "rb") as handle:
                self._send(200, handle.read())
        elif path == "/api/users/me":
            # Identity devuelve el public_id que se persiste en memberships.
            self._send(200, {"id": ADMIN_ID})
        elif path.startswith("/api/users/internal/"):
            self._send(200, user_details(path.rsplit("/", 1)[-1]))
        elif path == "/health":
            self._send(200, {"status": "UP"})
        else:
            self._send(404, {"error": "not found", "path": path})

    def do_POST(self):  # noqa: N802
        self._send(404, {"error": "not found"})

    def log_message(self, fmt, *args):  # silencia el log por defecto
        pass


if __name__ == "__main__":
    log(f"stub escuchando en 0.0.0.0:{PORT} issuer={ISSUER}")
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
