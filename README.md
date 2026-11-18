# UrbanGuard

UrbanGuard is organized as a filesystem-rooted monorepo:

- `services/api-gateway` — public gateway (`8080`)
- `services/identity-service` — identity API (`8081` inside Compose)
- `services/community-service` — community API (`8082` inside Compose)
- `frontend/android` — Android client
- `infra/postgres/init` — database-per-service initialization
- `legacy/UrbanGuard-Apigateway` — incomplete duplicate skeleton, not composed

## Local Compose

1. Copy non-secret settings and edit the Auth0 values:

   ```powershell
   Copy-Item .env.example .env
   ```

   For password recovery, set `AUTH0_PASSWORD_RESET_CLIENT_ID` to the public
   Client ID of the Android application associated with the existing Database
   connection. Keep it aligned with `AUTH0_DOMAIN` and `AUTH0_CONNECTION`.
   This is not the Management API client secret; do not add administrative
   credentials to Android.

2. Generate ignored local secret files (or copy the `.example` templates and
   replace every placeholder):

   ```powershell
   New-Item -ItemType Directory -Force .secrets | Out-Null
   function New-RandomSecretFile($path) {
     $bytes = New-Object byte[] 32
     [System.Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
     [Convert]::ToBase64String($bytes) | Set-Content $path
   }
   New-RandomSecretFile .secrets/postgres_admin_password
   New-RandomSecretFile .secrets/identity_db_password
   New-RandomSecretFile .secrets/community_db_password
   New-RandomSecretFile .secrets/internal_shared_secret
   New-RandomSecretFile .secrets/join_code_hmac_secret
   Get-Random -Minimum 1000 -Maximum 10000 | Set-Content .secrets/activation_fixed_code
   Set-Content .secrets/auth0_client_secret
   ```

   Put the Auth0 Management API client secret in
   `.secrets/auth0_client_secret` locally. Secret files are ignored and are
   never required in Git.

3. Validate and start the stack:

   ```powershell
   docker compose config
   docker compose up -d --build
   docker compose ps
   ```

4. Stop the stack (preserve database and Redis volumes):

   ```powershell
   docker compose down
   ```

   To remove persisted local data as well, use
   `docker compose down -v`.

Only the gateway publishes a host port by default. Compose-internal calls use
`identity-service:8081`, `community-service:8082`, `postgres:5432`, and
`redis:6379`; no Eureka server or discovery configuration is required. The stack
uses PostgreSQL 17, matching the integration tests.

For local debugging only, add `docker-compose.dev-ports.yml` to publish Postgres,
RabbitMQ, `identity-service`, and `community-service` on `127.0.0.1`:

```powershell
docker compose -f docker-compose.yml -f docker-compose.dev-ports.yml up -d --build
```

Do not use that override in shared environments.

## CI/CD (GitHub Actions + Azure)

Cada servicio tiene un workflow en `.github/workflows/<service>-ci.yml` con el
mismo flujo: compilar y probar (`mvn verify`), analizar con SonarCloud, subir el
reporte de cobertura y, solo en `main`, publicar la imagen en Azure Container
Registry y actualizar su Container App.

- `.github/workflows/infra-validate.yml` valida `docker-compose.yml`,
  `shellcheck` y los `Dockerfile` en cada cambio de infraestructura.
- Los recursos de Azure y los secretos/variables necesarios están documentados
  en [`infra/azure/README.md`](infra/azure/README.md).

### Variables y secretos del repositorio

Variables (Settings > Variables > Actions):

- `ACR_NAME` (por defecto `urbanguardacr`)
- `AZURE_RESOURCE_GROUP` (por defecto `urbanguard-rg`)

Secretos (Settings > Secrets > Actions):

- `AZURE_CLIENT_ID`, `AZURE_TENANT_ID`, `AZURE_SUBSCRIPTION_ID` (login OIDC)
- `SONAR_TOKEN_ENTITY` (análisis de SonarCloud)

## Android URL notes

The Android app should call the gateway, not the individual services:

- Android Studio emulator: `http://10.0.2.2:8080`
- Physical device: `http://<development-machine-LAN-IP>:8080`

For a physical device, bind the development machine and device to the same
network, use the machine's LAN IP in `frontend/android/local.properties`, and
allow inbound TCP 8080 through the local firewall.
