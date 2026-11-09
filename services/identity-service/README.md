# UrbanGuard — Identity Service (User Service)

> Estado del baseline (2026-09-13): `GET /api/users/me` resuelve JIT por el
> subject de un JWT válido y devuelve solo `{ "id": "<UUID>" }`; una cuenta
> inactiva recibe 403. Las secciones heredadas de este README sobre roles y
> provisión administrativa no describen la arquitectura objetivo. Consulte
> `../../docs/CURRENT_STATE.md` y `../../docs/DECISIONS.md` para el estado y
> decisiones vigentes. **PENDIENTE antes de producción:** validar en Auth0 real
> cómo distinguir access tokens de usuario y M2M; `/me` aún no lo distingue.

Microservicio de identidad y usuarios de UrbanGuard. En el repo se llama
`identity-service`; el API Gateway lo expone en `/api/users/**`.

## Membresías Auth0 por conjunto

Community Service administra el ciclo de vida de una membresía de vigilante
mediante los endpoints internos de `/api/auth0/organizations`. Para desactivar
un registro se elimina al usuario de la Organization Auth0 del conjunto; para
reactivarlo se vuelve a agregar esa membresía y se exige el rol `GUARD`. Ninguna
de estas operaciones bloquea la cuenta Auth0 global ni modifica la membresía
del usuario en otras Organizations. Los endpoints internos requieren la clave
S2S configurada y no deben invocarse desde Android o el navegador.

> Pertenece al EPIC-001. Implementa **HU-006** (desactivación de usuarios) y el
> lado receptor de **HU-039** (provisión de usuarios tras aprobar una solicitud de
> vinculación).
>
> **Usuario puro**: guarda solo la cuenta (userId de Auth0), email y datos
> personales (nombres, apellidos, teléfono). NO guarda `rol` ni `conjunto_id`:
> esos conceptos viven en Auth0 (emisión de claims del JWT) y en los servicios de
> dominio que los consumen.
>
> No implementa login/registro/recuperación (HU-001/002/003): eso ocurre 100% en Auth0.

---
## 1. Qué es y qué no es

- **Auth0** es la única fuente de identidad: autentica, emite y firma los JWT y
  administra las cuentas. Este servicio **nunca guarda passwords** ni implementa login.
- **`Usuario` ≠ `Persona`**: `Usuario` aquí es la cuenta/login (userId, email y datos
  personales); `Persona` (Resident Service) es el registro censal. Son dominios de
  servicios distintos, jamás compartidos.
- **Usuario puro**: este servicio **no persiste `rol` ni `conjunto_id`**. El rol y el
  conjunto del JWT los emite Auth0 y los consumen los servicios de dominio; aquí no se
  administran ni se aíslan datos por conjunto.
- **Database-per-service**: este servicio solo toca su **User Database** (PostgreSQL);
  cualquier otro servicio le pide datos vía REST, nunca por SQL directo.
- Este servicio es el **único** autorizado a llamar la Auth0 Management API.

---


## 2. Rol del servicio en la arquitectura

```
                     ┌─────────────────────────────┐
  App web / móvil ──►│        API Gateway          │
                     │   /api/users/** → :8081     │
                     └───────────────┬─────────────┘
                                     │ HTTPS + JWT (Authorization: Bearer)
                     ┌───────────────▼─────────────┐
                     │      identity-service       │  (stateless, :8081)
                     │  co.edu.unicauca.identity_  │
                     │           service           │
                     └───────┬─────────────────┬───┘
                             │                 │  (backend-to-backend,
                             │                 │   client_credentials)
                     ┌───────▼─────┐    ┌───────▼──────────────┐
                     │ PostgreSQL  │    │      Auth0 (IdP)     │
                     │ User DB     │    │  • emite/valida JWT  │
                     │ (privada)   │    │  • Management API v2 │
                     └─────────────┘    └──────────────────────┘

  Resident Service ──► [email, nombres, apellidos, telefono] ──► identity-service ──► Auth0 + DB
```

Principios:

- **Seguridad distribuida (Zero Trust)**: el JWT se valida **localmente** (firma vía
  JWKS, `exp`, `iss`, `aud`); no se llama a Auth0 por cada request.
- **Auth0 primero, DB después** (§19.2): la identidad real está en Auth0; la DB local
  es una proyección operativa del perfil de la cuenta (`email`, datos personales,
  `activo`).
- **Usuario puro**: `rol`/`conjunto_id` NO se escriben aquí. Auth0 los emite como
  claims del JWT y cada servicio de dominio los interpreta.
- **Stateless**: sin sesiones ni estado en memoria; escala horizontalmente.

---

## 3. Flujo de registro (de punta a punta)

El alta de una cuenta no ocurre "dentro" de este servicio: el usuario se registra en
**Auth0**, luego atraviesa la **solicitud de vinculación** (Resident Service) y el
identity-service solo interviene en el paso final de **provisión** (HU-039).

```
 1. Registro en Auth0 (Self-Service Sign-Up)
    Web/App → pantalla de login de Auth0 → el usuario crea su cuenta
    (email + password). Nace la cuenta "auth0|<id>".

 2. Solicitud de vinculación (Resident Service)
    El usuario pide "unirme al conjunto X". El registro censal (Persona) valida;
    el admin del conjunto aprueba. El rol/conjunto los gestiona el flujo de
    dominio (y Auth0 emite los claims); este servicio no participa.

 3. Provisión → identity-service (HU-039)
    Resident Service llama POST /api/users
      { "email": "...", "nombres": "...", "apellidos": "...", "telefono": "..." }
    (solo SUPERADMIN o M2M con scope write:users; nunca un usuario final ni un ADMIN de conjunto)

 4. Dentro de identity-service (UserService.provision)
    a. ¿Ya existe localmente?  → responde el existente (idempotente)
    b. ¿Ya existe en Auth0?    → no duplica; reutiliza el userId existente
    c. No existe en Auth0      → Auth0Client.createUser (solo email; password
                                 temporal descartada, email_verified=true)
    d. Guarda en User DB       → users (user_id, email, nombres, apellidos,
                                 telefono, activo)
    e. Carrera B0001 o UNIQUE  → recupera y devuelve al ganador (idempotencia)

 5. Login siguiente
    Auth0 emite el JWT con los custom claims (rol, conjunto_id, etc.) que haya
    configurado el equipo (Actions/Rules o un flujo de dominio externo).
    Cualquier servicio valida la firma localmente (Zero Trust).
```

Reglas clave:

- El identity service se limita a la cuenta: nunca decide rol ni conjunto del usuario.
- Si la cuenta **ya existía** en Auth0 (p. ej. el usuario se registró solo antes de ser
  aprobado), el paso 4b reutiliza ese `userId`; no se crea una segunda cuenta.
- La contraseña temporal del paso 4c se genera y descarta: al llegar
  `email_verified=true`, la activación del password queda en manos de Auth0/emails.

### Personal (GUARD / ADMIN)

El identity service provisiona **cuentas**; el rol (GUARD, ADMIN, RESIDENT) lo asigna
el flujo de dominio (Resident/Community Service → Auth0 Actions/Rules), no este
servicio. Cualquier cuenta se crea con el mismo `POST /api/users`:

```
Admin → POST /api/users { "email": "guard@example.com", "nombres": "...", "apellidos": "..." }
                              │  (SUPERADMIN o M2M write:users)
         identity-service → ¿existe en Auth0? (findUserByEmail)
              ├─ Sí  → reutiliza el userId existente y guarda/actualiza local
              └─ No  → crea en Auth0 (password temporal descartada) y guarda local
```

Es el mismo flujo idempotente de la provisión: `UserService.provision` no conoce roles.

### ¿Y una Persona sin correo (solo censo)?

El identity-service **no sabe ni necesita saber** si el usuario "es de censo". Su única
pregunta es: **¿el request trae un email válido?**

```
Persona (community, censal)      → solo un dato (nombre, documento, conjunto)
                                   puede NO tener correo → nunca se provisiona
Usuario (auth0 + identity)       → es una cuenta → requiere email
```

- Así un admin registra a un residente censado **sin correo** en community: no se llama
  al identity-service ni se crea nada en Auth0.
- Si se intentara igualmente provisionarlo, `CreateUserRequest` exige `@NotBlank @Email`
  → el API responde **400**, nunca llega a Auth0.
- Cuando esa Persona obtenga correo (o quiera entrar), se **auto-registra en Auth0**, y la
  provisión posterior la encuentra por email y la **enlaza** con la cuenta (sin duplicar).

Frontera del dominio: *una cuenta sin login no se crea; un censado sin correo no se
provisiona.*

---

## 4. Arquitectura interna (capas)

```
src/main/java/co/edu/unicauca/identity_service/
├── IdentityServiceApplication.java   → @SpringBootApplication (entrada)
├── controller/                       → capa HTTP (endpoints REST)
├── service/                          → capa de negocio (reglas + orquestación)
├── repository/ + entity/          → capa de datos (JPA / Spring Data)
├── client/auth0/                     → único cliente de la Management API
├── dto/ + mapper/                    → contratos de entrada/salida + conversión
├── exception/                        → manejo central de errores (ApiError)
├── config/ + security/ + filter/     → infraestructura (Security, claims, logging)
└── resources/db/migration/           → migraciones Flyway (versionado del esquema)
```

| Capa | Clases | Responsabilidad |
|---|---|---|
| **Web** | `controller/UserController` | Recibir HTTP, validar DTOs, `@PreAuthorize`, delegar. Sin lógica. |
| **Negocio** | `service/UserService` | Reglas de negocio, idempotencia, consistencia Auth0↔DB. |
| **Datos** | `entity/Usuario`, `repository/UserRepository` | Persistencia JPA. |
| **Externo** | `client/auth0/Auth0Client` | Única puerta a la Auth0 Management API (token cache, timeouts). |
| **Contratos** | `dto/CreateUserRequest`, `UserResponse`, `mapper/UserMapper` | JSON de entrada/salida (nunca la entidad). |
| **Errores** | `exception/*` + `GlobalExceptionHandler` | `ApiError` uniforme con `correlationId`. |
| **Infra** | `config/SecurityConfig`, `Auth0Properties`, `ClaimsProperties`, `security/Claims`, `filter/CorrelationIdFilter`, `RequestLoggingFilter` | Seguridad OAuth2/JWT, claims, correlación, logs. |

### Flujo de una petición (ej. `POST /api/users`, HU-039)

```
1. CorrelationIdFilter          → genera/hereda X-Correlation-ID (MDC)
2. RequestLoggingFilter         → log de entrada
3. Spring Security              → valida JWT localmente (firma/exp/iss/aud)
4. @PreAuthorize("hasRole('SUPERADMIN') or hasAuthority('SCOPE_write:users')")
5. (el claim `rol` NO participa: no autoriza endpoints de plataforma)
6. UserController.create        → delegar en el service
7. UserService.provision        → 1) Auth0Client.findUserByEmail / createUser (Auth0 primero)
                                    2) repository.saveAndFlush           (DB después)
8. GlobalExceptionHandler       → si algo falla: ApiError JSON con correlationId
9. RequestLoggingFilter         → log de salida con duración
```

### RBAC de plataforma (`https://urbanguard.com/staff`) y scopes M2M

> **El claim `https://urbanguard.com/rol` ya no autoriza ningún endpoint de este
> servicio.** Los roles `ADMIN`/`GUARD`/`RESIDENT` son contextuales por conjunto y
> viven en las membresías de community-service; un `ADMIN` de conjunto no es
> administrador de plataforma y recibe `403` en todo `/api/users` salvo `/me`.

| Autoridad | Origen | Permisos en `/api/users` |
|---|---|---|
| `ROLE_SUPERADMIN` | claim `https://urbanguard.com/staff` = `true` | Crear, listar, consultar por id, desactivar |
| `SCOPE_write:users` | token M2M (`scope`) | Crear y desactivar |
| `SCOPE_read:users` | token M2M (`scope`) | Listar y consultar por id |
| `ADMIN` / `GUARD` / `RESIDENT` | claim `rol` | Ninguno (solo `isAuthenticated()` en `/me` y `/me/password-change`) |

#### Superadmin de Plataforma (Capa 2.3)
- **Claim:** `https://urbanguard.com/staff` (booleano, independiente del claim `rol`).
- **Configuración en Auth0:** manual vía dashboard en metadata del usuario:
  ```json
  "app_metadata": { "platform": "superadmin" }
  ```
- **Action Post-Login de Auth0:** emite el claim en `idToken` y `accessToken`:
  ```javascript
  if (event.user?.app_metadata?.platform === 'superadmin') {
    api.idToken.setCustomClaim('https://urbanguard.com/staff', true);
    api.accessToken.setCustomClaim('https://urbanguard.com/staff', true);
  }
  ```

#### Nombre de usuario (`https://urbanguard.com/name`)
- Al registrarse la app envía el nombre de dos formas (ver `Auth0Manager.signUpDirect`):
  - `user_metadata.name`: lo usa este espejo JIT y la Action Post-Login como fallback.
  - Parámetro root `name`: `/dbconnections/signup` fija con él el atributo `name`
    del perfil Auth0 (si no se envía, Auth0 lo deja = email). Al hacer login, el
    claim `name` del ID token ya lleva el nombre capturado.
- Para usuarios creados antes de este cambio (perfil `name` = email) una **Action
  Post-Login** copia `user_metadata.name` a un claim namespaced que la app lee con
  prioridad sobre `name`/`nickname`:
  ```javascript
  const name = event.user?.user_metadata?.name;
  if (name && String(name).trim()) {
    api.idToken.setCustomClaim('https://urbanguard.com/name', name);
    api.accessToken.setCustomClaim('https://urbanguard.com/name', name);
  }
  ```
- Para las **solicitudes de vinculación** (community-service) el nombre se espeja
  automáticamente en la BD local: en el JIT (`resolveAuthenticatedSubject`),
  `Auth0Client.findUserBySubject` lee el perfil y rellena `nombres`/`email`
  cuando están vacíos.
- **Authority en Spring Security:** `ROLE_SUPERADMIN` (inyectada por `SecurityConfig` cuando `Claims.superadmin(jwt, claimsProperties)` es `true`). Coexiste con cualquier rol de negocio.
- **Permisos:** acceso administrativo global a `/api/users` (crear, listar, consultar por id, desactivar).

No existe admin de conjunto local: sin `conjunto_id` persistido, el aislamiento por
conjunto se resuelve en los servicios de dominio, no aquí.

---

## 5. Endpoints

Base: `http://localhost:8081` · Ruta controlador: `/api/users`

| Método | Ruta | Rol | HU | Comportamiento |
|---|---|---|---|---|
| `POST` | `/api/users` | `SUPERADMIN` o scope `write:users` (M2M) | HU-039 | Provisión idempotente |
| `GET` | `/api/users/me` | JWT válido para la API | HU-001 | JIT y UUID interno; 403 si el usuario local está inactivo |
| `GET` | `/api/users/{userId}` | `SUPERADMIN` o scope `read:users` (M2M) | — | Detalle de usuario |
| `GET` | `/api/users` | `SUPERADMIN` o scope `read:users` (M2M) | — | Listado de usuarios activos |
| `DELETE` | `/api/users/{userId}` | `SUPERADMIN` o scope `write:users` (M2M) | HU-006 | Soft delete / desactivación |
| `DELETE` | `/api/users/internal/{publicId}` | `X-Internal-Key` (S2S) | — | Compensación de altas de personal |

### Ejemplos

### Sincronización interna de rol

`community-service` puede sincronizar el rol de una cuenta después de aprobar
una vinculación. Es una llamada S2S sin JWT, protegida por `X-Internal-Key`:

```bash
curl -X PUT http://localhost:8081/api/users/auth0%7Cabc123/rol \
  -H "X-Internal-Key: ******" -H "Content-Type: application/json" \
  -d '{"rol":"RESIDENT"}'
```

Los únicos valores aceptados son `RESIDENT`, `GUARD` y `ADMIN`; `USER` es
únicamente un estado de la UI y responde `400`. Identity traduce el valor al
ID configurado del rol y lo asigna mediante Auth0 Management API. Configure
`AUTH0_RESIDENT_ROLE_ID`, `AUTH0_GUARD_ROLE_ID` y `AUTH0_ADMIN_ROLE_ID`.

```bash
# Provisión (HU-039) — tras aprobar una vinculación
curl -X POST http://localhost:8081/api/users \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer <JWT>" \
  -d '{"email":"residente@example.com","nombres":"Ana Lucía","apellidos":"Gómez Pérez","telefono":"+57 300 1234567"}'
```
```json
// 201 Created
{
  "userId": "auth0|abc123",
  "email": "residente@example.com",
  "nombres": "Ana Lucía",
  "apellidos": "Gómez Pérez",
  "telefono": "+57 300 1234567",
  "activo": true,
  "createdAt": "2026-09-09T10:00:00Z",
  "updatedAt": "2026-09-09T10:00:00Z"
}
```

```bash
# Detalle
curl http://localhost:8081/api/users/auth0|abc123 \
  -H "Authorization: Bearer <JWT>"        # → 200, UserResponse

# Listado de activos
curl "http://localhost:8081/api/users" \
  -H "Authorization: Bearer <JWT>"        # → 200, array de UserResponse

# Desactivación HU-006
curl -X DELETE http://localhost:8081/api/users/auth0|abc123 \
  -H "Authorization: Bearer <JWT>"        # → 204 No Content
```

> Errores: estructura **`ApiError`** uniforme
> `{ "timestamp": "...", "status": 422, "error": "UNPROCESSABLE_CONTENT",
>   "message": "...", "path": "/api/users/...", "correlationId": "..." }`.
> Códigos típicos: 400 validación, 401 sin JWT, 403 rol no autorizado,
> 404 no existe, 409 ya existe/duplicado,
> 502 fallo local tras Auth0 ok (reintentable), 503 Auth0 caído.

---

## 6. Consistencia Auth0 ↔ User Database (§19.2)

Orden: **Auth0 primero, base después**.

1. Validar request (sin tocar Auth0).
2. Llamar la Management API (crear cuenta / `blocked`). Ya no se escribe
   `app_metadata`: el identity service es usuario puro.
3. Si **falla** → no se toca la DB (nada que compensar).
4. Si **Ok** → escribir la DB local.
5. Si la escritura local falla → endpoint **idempotente** + `502` "reintenta la misma
   petición": en Auth0 el estado ya quedó correcto (reintentar es no-op para Auth0) y
   las fallas locales suelen ser transitorias.

No hay transacción distribuida (una transacción JDBC no cubre una llamada HTTP); no se
usa saga/outbox en el Sprint 1. Limitación no-MVP conocida: si el cliente nunca
reintenta tras un fallo del paso 4 queda una inconsistencia **silenciosa**; la solución
completa es un job de reconciliación periódico contra la Management API.

### Idempotencia de provisión (§20)

- `UNIQUE(email)` + `UNIQUE(user_id)` en el esquema.
- Antes de crear en Auth0 se consulta `GET /api/v2/users-by-email`.
- Si Auth0 responde duplicado (`errorCode=B0001`), se recupera re-buscando por email
  (nunca se crea duplicado).
- Carrera local (violación de UNIQUE) → se devuelve el usuario ganador.

---

## 7. Perfiles de Spring Boot: cuál se ejecuta y cómo

`application.yaml` es el **base y siempre se carga**. Los `application-{perfil}.yaml`
son capas que solo se cargan si activas ese perfil (y ganan ante conflictos).

| Modo | Archivo | Qué hace |
|---|---|---|
| **default** (sin perfil) | `src/main/resources/application.yaml` | PostgreSQL local (`localhost:5432/urbanguard_identity`, usuario `identity`, contraseña desde `IDENTITY_DB_PASSWORD`), Flyway on, `ddl-auto=validate`, JWT/Auth0 con defaults + placeholders, puerto 8081, actuator. |
| **dev** | `src/main/resources/application-dev.yaml` | Igual que default + log **DEBUG** del paquete del servicio. Para trabajar con Docker + Auth0 real vía env vars. |
| **prod** | `src/main/resources/application-prod.yaml` | **Sin defaults: fail fast.** Si falta alguna variable obligatoria no arranca. Log INFO; exposición health/info/prometheus. |
| **test** | `src/test/resources/application-test.yaml` | Lo activa `@ActiveProfiles("test")` solo en tests: H2 en modo PostgreSQL, Flyway off, `ddl-auto=create-drop`. |

> No hay mapeo configurable entre perfil y archivo: es **por convención**
> `application-{perfil}.yaml`. El único valor que decides es a qué perfil activas.

### Variables de entorno

| Variable | Oblig. en prod | Uso |
|---|---|---|
| `IDENTITY_DB_URL`, `IDENTITY_DB_USER`, `IDENTITY_DB_PASSWORD` | Sí | Base exclusiva `urbanguard_identity` |
| `JWT_ISSUER_URI`, `JWT_AUDIENCE` | Sí | Validación del JWT |
| `AUTH0_DOMAIN`, `AUTH0_CLIENT_ID`, `AUTH0_CLIENT_SECRET`, `AUTH0_MANAGEMENT_AUDIENCE` | Sí | Management API |
| `AUTH0_CONNECTION` | No | Conexión Database usada al crear usuarios y solicitar recuperación |
| `AUTH0_PASSWORD_RESET_CLIENT_ID` | Sí | Client ID público de la app asociada a la conexión Database; requerido para `POST /api/auth/password-reset` |
| `SERVER_PORT` | No | Puerto (default 8081) |
| `SPRING_PROFILES_ACTIVE` | — | Activa un perfil (`dev`, `prod`) |

---

## 8. Cómo correrlo

Requisitos: JDK 21+ (`JAVA_HOME` debe apuntar a un JDK que soporte `release 21`),
Docker (para una base Postgres local opcional), y variables de Auth0 para crear cuentas.

### Modo default (solo local, sin perfil)

```powershell
# 1) Desde UrbanGuard-Backend/, levantar PostgreSQL con docker compose.
docker compose up -d postgres
# 2) Configurar IDENTITY_DB_PASSWORD en el entorno local, sin versionarla.

$env:JAVA_HOME = "C:\Program Files\Java\jdk-23"
.\mvnw.cmd spring-boot:run
```

### Modo dev

```powershell
$env:SPRING_PROFILES_ACTIVE = "dev"     # o argumento: --spring.profiles.active=dev
.\mvnw.cmd spring-boot:run
```

Para probar creación/edición contra un tenant real:

```powershell
$env:AUTH0_DOMAIN     = "dev-xxx.us.auth0.com"
$env:AUTH0_CLIENT_ID  = "..."           # M2M app con permiso sobre Management API
$env:AUTH0_CLIENT_SECRET = "..."
$env:AUTH0_PASSWORD_RESET_CLIENT_ID = "..." # Client ID público de la app Android; no es un secreto
.\mvnw.cmd spring-boot:run
```

### Modo prod (local, con fail-fast)

Deben existir **todas** las variables obligatorias o la app no arranca:

```powershell
$env:SPRING_PROFILES_ACTIVE = "prod"
$env:IDENTITY_DB_URL = "jdbc:postgresql://localhost:5432/urbanguard_identity"
$env:IDENTITY_DB_USER = "identity"
# IDENTITY_DB_PASSWORD debe provenir del entorno seguro del despliegue.
$env:JWT_ISSUER_URI = "https://dev-xxx.us.auth0.com/"
$env:JWT_AUDIENCE = "https://urbanguard.com"
$env:AUTH0_DOMAIN = "dev-xxx.us.auth0.com"
$env:AUTH0_CLIENT_ID = "..."; $env:AUTH0_CLIENT_SECRET = "..."
$env:AUTH0_MANAGEMENT_AUDIENCE = "https://dev-xxx.us.auth0.com/api/v2/"
.\mvnw.cmd spring-boot:run
```

### Modo test

```powershell
.\mvnw.cmd test        # Incluye tests PostgreSQL desechables con Testcontainers; requiere Docker.
```

### En IntelliJ IDEA

- **Project SDK**: JDK 21 o 23 (`File → Project Structure → Project SDK`) y en
  `Settings → Build Tools → Maven → Runner → JRE` el mismo JDK. (Tu `JAVA_HOME` del
  sistema apunta a jdk-20 y no soporta `release 21`.)
- **Run Configuration** `IdentityServiceApplication`:
  - Modo dev: `Modify options → Environment variables` → `SPRING_PROFILES_ACTIVE=dev`
    o, con el plugin de Spring Boot, el campo **Active profiles** = `dev`.
  - Modo prod: las variables del bloque anterior en el mismo formulario.
  - Modo default: no configures nada (usa `application.yaml`).
- **Tests**: botón derecho sobre el paquete `src/test/java` → Run. La clase de
  integración termina en `IT` (surefire la incluye por configuración del pom).

### Verificación

```powershell
Invoke-RestMethod http://localhost:8081/actuator/health
# {"status":"UP",...}
Invoke-RestMethod http://localhost:8081/api/users -Method Get
# 401 sin token ⇒ la cadena de seguridad está viva (esperado)
```

---

## 9. Tecnologías

| Componente | Versión | Nota |
|---|---|---|
| Java | 21 | |
| Spring Boot | 4.1.1 | parent del pom |
| Spring Framework | 7.0.9 | BOM 4.1.1 |
| Spring Security | 7.1.1 | OAuth2 Resource Server + JWT |
| Spring Data | 2026.0.1 | JPA |
| Hibernate | 7.4.5.Final | BOM 4.1.1 |
| PostgreSQL driver | 42.7.13 | compatible con PostgreSQL 17 |
| Flyway | 12.4.0 | + `flyway-database-postgresql` |
| Jackson | 3.1.5 | paquete `tools.jackson` |
| H2 | 2.4.240 | solo test |

> En Spring Boot 4 los starters se llaman `spring-boot-starter-webmvc`,
> `spring-boot-starter-data-jpa-test`, etc. (verificado contra el BOM 4.1.1 publicado
> en Maven Central). Además, la auto-configuración de `RestClient.Builder` vive en el
> módulo `spring-boot-restclient`, que no viene transitivamente con webmvc y se declara
> explícito en el pom.

---

## 10. Migraciones (Flyway)

- Las migraciones viven en `db/migration/` (ej. `V1__create_users_table.sql`).
- Se ejecutan **al arrancar** en orden de versión; un registro (`schema_history`) evita
  re-aplicar.
- `ddl-auto: validate` (Hibernate) + Flyway `validate` en dev/prod → el esquema y las
  entidades siempre cuadrados; **nunca** `ddl-auto=create` fuera de test.
- Test: Flyway off + H2 `create-drop` (cada test parte de cero).

---

## 11. Observabilidad

- `X-Correlation-ID` (Gateway o generado) → MDC + header de respuesta.
- Logs SLF4J/Logback con patrón que incluye `correlationId`; nunca secrets/passwords/tokens.
- `/actuator/health` (probes liveness/readiness), `/actuator/metrics`, `/actuator/prometheus`.

---

## 12. Tests

```bash
.\mvnw.cmd test
```

| Suite | Tipo | Cubre |
|---|---|---|
| `UserServiceTest` | Unit (Mockito) | Reglas de negocio, orden Auth0→DB, idempotencia, carreras, 502 |
| `UserRepositoryTest` | `@DataJpaTest` + H2 | Unicidades `email`/`user_id`, consultas de activos |
| `UserControllerSecurityIT` | `@SpringBootTest` + MockMvc + JWT RSA firmado | 401/403, RBAC, M2M `write:users`, pipeline completo |
| `IdentityServiceApplicationTests` | Smoke | El contexto de Spring carga |

Auth0 **siempre** se mockea (`@MockitoBean`) en tests; jamás se llama a Auth0 real.

---

## 13. Docker / dev

El servicio se contenedoriza con su `Dockerfile` (build multi-etapa: Maven → JRE 21).
La User Database es externa al contenedor.

```bash
docker build -t urbanguard/identity-service .        # build de la imagen
docker run -p 8081:8081 --rm \
  -e IDENTITY_DB_URL=jdbc:postgresql://host.docker.internal:5432/urbanguard_identity \
  -e IDENTITY_DB_USER=identity -e IDENTITY_DB_PASSWORD=<desde-entorno-seguro> \
  urbanguard/identity-service
```

En producción la imagen se despliega como Deployment stateless junto a la User
Database; el API Gateway (raíz del repo `/api-gateway`) ya rutea
`/api/users/**` a este servicio (puerto 8081).
