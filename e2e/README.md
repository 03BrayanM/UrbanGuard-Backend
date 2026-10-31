# E2E · notificación al residente cuando su PQRS se cierra

Comprueba la cadena completa de la historia «recibir una notificación cuando mi PQRS cambie de
estado», con la infraestructura real (PostgreSQL + RabbitMQ + los dos servicios) y sin depender
de Auth0 ni de identity-service.

```
PATCH /api/complexes/{id}/pqrs/{pqrsId}/status
   └─ community-service  PqrsStatusUpdateService → PqrsStatusChangedPublisher
        └─ exch. urbanguard.events  rk community.pqrs.status_changed
             └─ notifications.queue → notification-service
                  ├─ inbox_notifications  (bandeja in-app, canal `pqrs`)
                  ├─ notification_deliveries (SENT)
                  └─ push (perfil prototype: se registra en el log)
```

## Qué sustituye al entorno real

| Pieza real | En el E2E |
|---|---|
| Auth0 | `stubs/oidc_identity_stub.py` sirve `/.well-known/openid-configuration` y `/jwks.json`; el JWT se firma con una clave RSA generada en cada ejecución |
| identity-service | El mismo stub responde `GET /api/users/me` (public_id del admin) y `GET /api/users/internal/{id}` (nombres) |
| Firebase | `SPRING_PROFILES_ACTIVE=prototype` → `LoggingPushSender` (registra y responde `SENT`) |
| Datos | `seed/community.sql` y `seed/notification.sql`, con UUID fijos |

## Requisitos

- Docker Desktop en marcha.
- Python 3 en el `PATH` (solo librería estándar) para el stub.
- PowerShell 5.1 o 7 (probado en 5.1, el que trae Windows por defecto).

El runner es ASCII puro y llama a `docker` con `System.Diagnostics.Process`: en
Windows PowerShell 5.1 una línea de stderr de un proceso hijo se convierte en
`NativeCommandError` y, con `$ErrorActionPreference = 'Stop'`, en excepción — y
`docker compose` escribe su progreso por stderr. Los caracteres decorativos (flechas,
guiones largos) también se descartan porque 5.1 lee los `.ps1` sin BOM como ANSI y los
decodifica como comillas tipográficas.

## Ejecución

```powershell
# desde UrbanGuard-Backend/
pwsh -File e2e/run-e2e.ps1
```

El script construye las dos imágenes (`docker build`, compilación limpia con JDK 21), levanta el
stack, siembra los datos, ejecuta los cinco casos y derriba todo al terminar. Opciones:

| Flag | Efecto |
|---|---|
| `-SkipBuild` | Reutiliza las imágenes `*:e2e` ya construidas |
| `-Keep` | Deja el stack arriba para inspeccionarlo (`58082` community, `58084` notification) |

Código de salida `0` si todas las comprobaciones pasan, `1` si alguna falla.

## Probar a mano (stack vivo)

```powershell
cd UrbanGuard-Backend
pwsh -File e2e/run-e2e.ps1 -Keep
```

`-Keep` deja los dos servicios, Postgres, RabbitMQ y el stub en marcha, y escribe en
`%TEMP%\urbanguard-e2e\manual-env.json` el token, los UUID de prueba y las URLs. El stub
debe seguir vivo: sin él, el PATCH no puede resolver el usuario de identity.

```powershell
$env:E2E = Get-Content "$env:TEMP\urbanguard-e2e\manual-env.json" -Raw | ConvertFrom-Json

# Token nuevo si el del run caduca (la clave privada queda en e2e-key.json)
$token = pwsh -File e2e/new-token.ps1 -KeyFile $env:E2E.keyFile

# Radicar una PQRS a mano y cerrarla
"INSERT INTO pqrs (id, complex_id, author_id, type, subject, description, status, created_at, updated_at)
 VALUES ('44444444-4444-4444-8444-444444444448', '$($env:E2E.complexId)', '$($env:E2E.residentId)',
 'SUGGESTION', 'Prueba manual', 'Radicada a mano', 'SUBMITTED', now(), now());" |
  docker compose -f e2e/docker-compose.e2e.yml -p urbanguard-e2e exec -T postgres psql -U postgres -d urbanguard_community -q

Invoke-WebRequest -Method Patch -UseBasicParsing `
  -Uri "$($env:E2E.communityBase)/api/complexes/$($env:E2E.complexId)/pqrs/44444444-4444-4444-8444-444444444448/status" `
  -Headers @{ Authorization = "Bearer $token" } -ContentType 'application/json' `
  -Body '{"status":"RESOLVED","response":"Cerrada desde la prueba manual"}'
```

Qué mirar:

| Dónde | Comando |
|---|---|
| Bandeja in-app | `psql -U postgres -d urbanguard_notification -c "SELECT deep_link,title,priority FROM inbox_notifications WHERE channel='pqrs'"` |
| Push simulado | `docker compose -f e2e/docker-compose.e2e.yml -p urbanguard-e2e logs notification-service \| findstr "push simulado"` |
| Historial | `psql -U postgres -d urbanguard_community -c "SELECT from_status,to_status FROM pqrs_status_history"` |

Para parar: `docker compose -f e2e/docker-compose.e2e.yml -p urbanguard-e2e down -v` y
`Stop-Process -Id <stubPid>` (el pid está en `manual-env.json`).

## Casos cubiertos

1. `SUBMITTED → RESOLVED`: un aviso (`title`, `body` con el asunto, `channel=pqrs`,
   `priority=HIGH`, `deepLink=urbanguard://pqrs/{id}`), una entrega `SENT` y la línea
   `push simulado ... canal=pqrs` en el log.
2. `SUBMITTED → REJECTED`: aviso con su propio título.
3. `SUBMITTED → IN_PROGRESS`: **no** genera evento ni aviso.
4. Reabrir una PQRS `RESOLVED` → `409` y sin aviso nuevo.
5. Un administrador que cierra su propia PQRS no se auto-notifica.

## Notas

- Puertos en el host: `55432` (Postgres), `55672/55673` (RabbitMQ), `58082`, `58084`; el stub usa
  `9099`. Están desplazados para convivir con un stack local en los puertos por defecto.
- Las credenciales del compose son fijas y de juguete (`e2e-postgres`, `e2e-rabbit`); el script
  lee `JOIN_CODE_HMAC_SECRET`, `VISITOR_TOKEN_ENCRYPTION_KEY` e `INTERNAL_SHARED_SECRET` de
  `.secrets/` porque community-service los valida al arrancar.
- `docker compose down -v` borra el volumen: cada ejecución parte de cero, con Flyway aplicando
  V1–V12 en community y V1–V4 en notification (V4 es la que habilita el canal `pqrs`).
