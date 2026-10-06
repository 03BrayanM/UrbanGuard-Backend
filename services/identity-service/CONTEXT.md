# CONTEXT.md — identity-service (Identity / User Service)

> Contexto técnico verificado en el código, generado el 2026-09-27. Cada afirmación cita
> `archivo:línea`. Lo no comprobable está marcado como **No determinado** / **No existe**.
> Describe el estado actual; no prescribe cambios.

## 1. Propósito

Mantiene la **cuenta de usuario** de UrbanGuard: correlación con Auth0, email, datos personales y
estado activo. Es el **único servicio autorizado a llamar la Auth0 Management API**
(`Auth0Client.java:31-38`, `README.md:38`).

Funcionalidades: provisión idempotente de cuentas (HU-039) con espejo JIT de identidad y perfil
(`UserService.resolveAuthenticatedSubject`); desactivación/soft delete (HU-006); consulta y listado
administrativo; sincronización de rol global en Auth0; y autoridad sobre **Auth0 Organizations**
de conjuntos residenciales (crear/eliminar/miembros/rol `ADMIN`).

Es un **usuario puro**: `rol` y `conjunto_id` no se persisten aquí (`UserService.java:30-35`).
`Usuario` ≠ `Persona` — el censo de conjuntos vive en community-service, en otra base de datos.

**No es responsabilidad de este servicio**: login, registro, recuperación y emisión de JWT
(100% Auth0, `README.md:23`); almacenar contraseñas (el campo no existe; la temporal de Auth0 se
genera y descarta, `Auth0Client.java:424-431`); roles residenciales y membresías de conjuntos.

## 2. Información general

| Elemento | Valor | Fuente |
|---|---|---|
| Java | 21 | `pom.xml:19` |
| Spring Boot | **4.1.1** (parent) | `pom.xml:5-10` |
| Build | Maven, wrapper 3.9.16, `co.edu.unicauca:identity-service:0.0.1-SNAPSHOT` | `pom.xml:12-15` |
| Base de datos | PostgreSQL 17, base `urbanguard_identity` (database-per-service) | `application.yaml:10` |
| ORM | Spring Data JPA + Hibernate 7.4.5.Final; Flyway para el esquema | `pom.xml:44-63` |
| API | REST (Spring MVC, `spring-boot-starter-webmvc`) | `pom.xml:29-32` |
| Cliente HTTP | Spring `RestClient` + `JdkClientHttpRequestFactory` (sin SDK de Auth0) | `Auth0Client.java:79-85` |
| Mensajería | **Ninguna** | — |
| Autenticación | OAuth2 Resource Server (JWT validado localmente) + secreto compartido S2S | `SecurityConfig.java:47-63` |
| Puerto | 8081 | `application.yaml:67` |
| Sesión | Stateless, CSRF deshabilitado | `SecurityConfig.java:49-50` |
| Observabilidad | Actuator (health/info/metrics/prometheus) + Micrometer Prometheus | `pom.xml:90-101` |
| Cobertura | JaCoCo 0.8.12 | `pom.xml:153-172` |
| OpenAPI / Swagger | **No existe** | — |
| Cache | **No existe** (solo caché en memoria del token de Auth0) | `Auth0Client.java:56-59` |

**Versiones declaradas en `README.md:466-483`**: Spring Framework 7.0.9, Spring Security 7.1.1,
Spring Data 2026.0.1, Jackson 3.1.5 (paquete `tools.jackson`), H2 2.4.240 (solo test),
PostgreSQL driver 42.7.13, Flyway 12.4.0.

**Renombres de Spring Boot 4 a respetar en código nuevo**: `spring-boot-starter-web` →
`spring-boot-starter-webmvc`; `spring-boot-starter-oauth2-resource-server` →
`spring-boot-starter-security-oauth2-resource-server`; starters de test → `*-test`;
Jackson 3 bajo `tools.jackson.databind`; `@MockitoBean` bajo
`org.springframework.test.context.bean.override.mockito`; `@DataJpaTest` bajo
`org.springframework.boot.data.jpa.test.autoconfigure`.

## 3. Arquitectura

### Capas

| Capa | Responsabilidad |
|---|---|
| `controller/` | Recibir HTTP, delegar. Sin lógica de negocio (`UserController.java:41`) |
| `service/` | Reglas, idempotencia, consistencia Auth0↔DB, compensación |
| `repository/` + `entity/` | Persistencia JPA declarativa. Sin DAO manual |
| `client/auth0/` | Única puerta a Auth0: token, timeouts, parseo de errores |
| `dto/` + `mapper/` | Contratos JSON. La entidad JPA nunca sale |
| `exception/` | Traducción uniforme a `ApiError` |
| `config/`, `security/`, `filter/` | Security, `@ConfigurationProperties`, correlación, logging |

Organización **por capa técnica**, no por feature. Detalle de clases en el árbol (§4).

### Flujo de una petición

```text
CorrelationIdFilter    @Order(HIGHEST_PRECEDENCE): X-Correlation-ID → MDC + header de respuesta
RequestLoggingFilter  log method/path/status/durationMs/user
SecurityFilterChain    csrf off, STATELESS; permitAll (§7); resto authenticated
                      oauth2ResourceServer.jwt → validación local (JWKS, exp, iss, aud)
                      + JwtAuthenticationConverter (claims → ROLE_*)
@PreAuthorize          hasRole('ADMIN') / hasAuthority('SCOPE_write:users') / isAuthenticated()
*Controller            @Valid @RequestBody; delega
*Service               reglas + orquestación
  ├→ UserRepository    Spring Data JPA (cada operación, transaccional por sí sola)
  └→ Auth0Client       Management API v2 (HTTP, fuera de transacción JDBC)
UserMapper             entidad → DTO
GlobalExceptionHandler ApiError + correlationId
```

### Patrones

**Anti-corruption layer** — `Auth0Client` aísla el contrato de Auth0; el dominio habla en `Auth0User`
(`Auth0Client.java:67-72`).
**JIT provisioning** — `UserService.resolveAuthenticatedSubject` crea la fila local bajo demanda y
absorbe la carrera de `UNIQUE`.
**Soft delete** — `Usuario.activo`; las lecturas filtran por `activo=true` y responden 404.
**Compensación manual** — si falla la asignación de miembro/rol de una organización, se elimina la
organización y se relanza la excepción (`Auth0OrganizationService.java:50-62`). No hay saga/outbox.
**Zero Trust distribuido** — el servicio **no** asume que el Gateway ya validó el JWT
(`SecurityConfig.java:25-30`).

### Consistencia Auth0 ↔ User Database

**"Auth0 primero, DB después"**, sin transacción distribuida (`UserService.java:37-56`, `README.md:330-346`):

1. Validar el request (no toca Auth0). 2. Llamar a la Management API. 3. Si falla → no se toca la DB.
4. Si Ok → escribir la DB local. 5. Si la escritura local falla → **502** + "reintenta la misma
petición": el endpoint es idempotente, el reintento es no-op en Auth0.

Idempotencia de la provisión: `findByEmailIgnoreCase` local → `findUserByEmail` en Auth0 →
`createUser` solo si no existe → carrera Auth0 `B0001` se resuelve re-buscando → carrera local
`UNIQUE` devuelve el usuario ganador (`UserService.java:176-237`).

**No hay `@Transactional` en la capa de servicio, por decisión argumentada**: la llamada HTTP a Auth0
no participa de una transacción JDBC (`UserService.java:51-56`).

## 4. Estructura del proyecto

```text
src/main/java/co/edu/unicauca/identity_service/
├── IdentityServiceApplication.java   @SpringBootApplication (único punto de entrada)
├── client/auth0/Auth0Client.java     11 operaciones Auth0 + caché de token + parseo de errores
├── config/
│   ├── SecurityConfig.java           SecurityFilterChain + JwtAuthenticationConverter
│   ├── Auth0Properties.java          @ConfigurationProperties("app.auth0")
│   ├── ClaimsProperties.java         @ConfigurationProperties("app.claims")
│   └── InternalAuthProperties.java   @ConfigurationProperties("app.internal")
├── controller/
│   ├── UserController.java                 /api/users                    (JWT + RBAC)
│   ├── InternalUserController.java         /api/users  S2S               (X-Internal-Key)
│   └── Auth0OrganizationController.java    /api/auth0/organizations
├── dto/           7 records: CreateUserRequest, UpdateUserRequest*, RolePromotionRequest,
│                 CreateOrganizationRequest/Response, UserResponse, CurrentUserResponse
├── entity/Usuario.java             @Entity tabla "users"
├── exception/     ApiException (base), ApiError, GlobalExceptionHandler (@RestControllerAdvice),
│                 Auth0Exception, ExternalServiceException, InvalidAuthenticatedSubjectException,
│                 ResourceNotFoundException, UserAlreadyExistsException*
├── filter/        CorrelationIdFilter, RequestLoggingFilter
├── mapper/UserMapper.java          entidad → DTO (clase final estática, sin MapStruct)
├── repository/UserRepository.java  extends JpaRepository<Usuario, Long>
├── security/Claims.java            lector estático de custom claims
└── service/       UserService (CRUD, JIT, idempotencia, deactivate, promoteRole),
                  Auth0OrganizationService (organizaciones + compensación)

src/main/resources/  application.yaml (base) · application-dev.yaml · application-prod.yaml
                     db/migration/V1__create_users_table.sql · V2__add_internal_user_uuid.sql

src/test/java/…/     20 clases, 120 @Test  →  §13
src/test/resources/  application-test.yaml (H2 MODE=PostgreSQL, Flyway off)

Raíz del servicio:  Dockerfile · .dockerignore · pom.xml · mvnw(.cmd) · README.md
```

`*` = declarado pero sin uso en `main` (§15).

## 5. Datos

PostgreSQL 17, base `urbanguard_identity`. **Flyway gobierna el esquema**: `classpath:db/migration`,
`baseline-on-migrate: false`; Hibernate `ddl-auto: validate` en base/dev/prod, nunca `create`
(`application.yaml:14-31`). `open-in-view: false`, timezone JDBC `UTC`.
**Jackson `default-property-inclusion: non_null`**: los campos `null` no se serializan
(`application.yaml:41-42`) — por eso varios 403/404 devuelven cuerpo vacío (§11).

| Columna | Tipo JPA | SQL (V1/V2) | Notas |
|---|---|---|---|
| `id` | `Long` | `BIGSERIAL PK` | PK técnica local |
| `public_id` | `UUID` | `UUID NOT NULL` + `uk_users_public_id` (V2) | **Identidad entre servicios** |
| `user_id` | `String` | `VARCHAR(255) NOT NULL UNIQUE` | `sub` de Auth0; nombre legacy (`Usuario.java:33-34`) |
| `email` | `String` | `VARCHAR(255)`; `NOT NULL` en V1, **nullable desde V2** | `+ UNIQUE` + índice `idx_users_email_lower` |
| `nombres` / `apellidos` | `String` | `VARCHAR(100)` | opcionales en BD, obligatorios en el DTO HTTP |
| `telefono` | `String` | `VARCHAR(30)` | |
| `activo` | `boolean` | `BOOLEAN NOT NULL DEFAULT TRUE` | soft delete |
| `created_at` / `updated_at` | `Instant` | `TIMESTAMP NOT NULL` | `@CreationTimestamp` / `@UpdateTimestamp` |

**Tres identificadores distintos, no confundir** (`Usuario.java:30-34`): `id` (PK local),
`publicId` (UUID que consume community-service, lo devuelve `GET /api/users/me`) y
`auth0Subject` (columna `user_id`).

> **`{userId}` en los paths de `GET`/`DELETE /api/users/{userId}` y `PUT /api/users/{userId}/rol`
> es el `auth0Subject`, no el UUID.** El `publicId` solo se expone por `GET /api/users/internal/{publicId}`.

Consultas del repositorio, todas por derivación de nombre: `findByAuth0Subject`, `findByPublicId`,
`findByEmailIgnoreCase`, `existsByEmailIgnoreCase` (sin uso), `findAllByActivoTrue`.
Los `UNIQUE` del esquema son el candado real de concurrencia.

Ciclo de vida de la entidad: `@PrePersist`/`@PreUpdate` normalizan (`email` a minúsculas, `trim` en
todos los textos, `Usuario.java:156-179`); fábricas estáticas `Usuario.of(...)` y
`Usuario.ofAuthenticatedSubject(subject)`; constructor `protected` reservado a JPA; sin setters para
`id`, `publicId`, `auth0Subject` ni timestamps.

## 6. API REST

Base `http://localhost:8081`. Sin versión en la ruta ni prefijo global.

**Endpoints de usuario** (`UserController.java`, base `/api/users`)

| Método | Ruta | Autorización | Respuesta |
|---|---|---|---|
| `POST` | `/api/users` | `ADMIN` \| `SUPERADMIN` \| `SCOPE_write:users` (M2M) | `201` `UserResponse` (HU-039) |
| `GET` | `/api/users/me` | `isAuthenticated()` | `200` `CurrentUserResponse` `{id: UUID}` |
| `POST` | `/api/users/me/password-change` | `isAuthenticated()` | `200` `{"url": "..."}` (`Cache-Control: no-store`) |
| `GET` | `/{userId}` | `ADMIN` \| `SUPERADMIN` | `200` `UserResponse` (404 si inactivo) |
| `GET` | (raíz) | `ADMIN` \| `SUPERADMIN` | `200` `UserResponse[]` (solo activos) |
| `DELETE` | `/{userId}` | `ADMIN` \| `SUPERADMIN` | `204` sin cuerpo (HU-006) |

`GET /api/users/me` no acepta selector de usuario: el id sale siempre de `sub` del JWT
(`UserController.java:61-66`); cuenta local inactiva → **403** (`UserService.java:90-92`).

`POST /api/users/me/password-change` genera un ticket de Auth0 para el usuario interactivo
(exige cuenta activa, no M2M, prefijo `auth0|` y `auth_time` fresco $\le$ 300 s).
**No modifica la entidad local `Usuario` ni la base de datos**. Responde con `Cache-Control: no-store`.

**Endpoints S2S** (`X-Internal-Key` obligatorio; `permitAll` salvo donde se indica)

| Método | Ruta | Requiere JWT | Cuerpo | Respuesta |
|---|---|---|---|---|
| `PUT` | `/api/users/{userId}/rol` | No | `RolePromotionRequest{rol}` | `204` |
| `GET` | `/api/users/internal/{publicId}` | No | — | `200` `UserResponse` |
| `POST` | `/api/auth0/organizations` | **Sí** | `CreateOrganizationRequest{name,displayName}` | `201` `{auth0OrganizationId}` |
| `DELETE` | `/api/auth0/organizations/{organizationId}` | **Sí** | — | `204` (compensación) |
| `POST` | `/api/auth0/organizations/{organizationId}/members` | No | `{userId}` | `204` |

`rol` acepta solo `RESIDENT`, `GUARD`, `ADMIN`: validado por `@Pattern` en el DTO **y** por lista
blanca `AUTH0_ROLES` (`UserService.java:63,273-275`); el servicio lo traduce al ID de Auth0 configurado.
`DELETE` de organización exige que el portador **sea miembro** de ella (`Auth0OrganizationService.java:68-74`).

**DTOs** (todos `record` inmutables con Bean Validation)

| Record | Validación |
|---|---|
| `CreateUserRequest` | `email` `@NotBlank @Email`; `nombres`/`apellidos` `@NotBlank @Size(max=100)`; `telefono` `@Pattern("^[+0-9()\\- ]*$")`. **Sin campo `password`** a propósito |
| `UpdateUserRequest` | `Size`/`Pattern`, todos opcionales. **Sin endpoint que lo use** (§15) |
| `RolePromotionRequest` | `@NotBlank @Pattern("RESIDENT|GUARD|ADMIN")` |
| `CreateOrganizationRequest` | `name` `@Pattern("^[a-z0-9_-]{3,64}$")` (slug `c_<uuid>`); `displayName` `@NotBlank @Size(max=150)` |
| `UserResponse` | `userId, email, nombres, apellidos, telefono, activo, createdAt, updatedAt` — **no incluye `publicId`** |
| `CurrentUserResponse` | `id` (UUID) |
| `CreateOrganizationResponse` | `auth0OrganizationId` |

`Auth0OrganizationController` declara además un record privado en línea
`AddOrganizationMemberRequest(String userId)` **sin** bean validation (`Auth0OrganizationController.java:73-74`).

## 7. Seguridad

**Filter chain** (`SecurityConfig.java:47-63`): `csrf.disable()`, `STATELESS`, y
`permitAll` para `/actuator/health|info|metrics|prometheus` (+`/**`), `/error`,
`/api/users/*/rol`, `/api/users/internal/**`, `/api/auth0/organizations/*/members`;
`anyRequest().authenticated()`. Validadores del Resource Server por defecto (firma vía JWKS del
`issuer-uri`, `exp`, `iss`, `aud`) — **sin llamada a Auth0 por request**.

**Claims → authorities** (`SecurityConfig.java:65-83`)

| Claim (nombre configurable) | Authority |
|---|---|
| `https://urbanguard.com/rol` (`app.claims.rol`) | `ROLE_<valor>` |
| `https://urbanguard.com/staff` booleano (`app.claims.staff`) | `ROLE_SUPERADMIN` (coexiste con el rol de negocio) |
| `scope` / `scp` | `SCOPE_<valor>` (converter estándar) |

Los claims se leen **solo** del token, nunca de parámetros del cliente (`Claims.java:7-12`).

**Invariantes**
- El actor de una organización es siempre el `sub` del JWT portador, nunca un parámetro
  (`Auth0OrganizationController.java:27-29`).
- `X-Internal-Key` se compara contra `app.internal.shared-secret`; si el secreto configurado está
  vacío/en blanco, **toda** llamada S2S se rechaza (`InternalUserController.java:49-54`).
  La comparación está **duplicada** en `Auth0OrganizationController.java:76-81`.
- Contraseñas, tokens, `client_secret` y cuerpos de error de Auth0 nunca se registran ni se devuelven
  (`Auth0Client.java:39-41`, `GlobalExceptionHandler.java:22-25`).
- `server.error.include-message` y `include-stacktrace`: `never` (`application.yaml:68-70`).
- El `code` de Auth0 se conserva **solo en logs** (`Auth0Exception.java:8-10`).

## 8. Integración externa: Auth0

`Auth0Client` es el único componente que habla con Auth0. Se usa `RestClient` y no el SDK porque el
alcance son unas pocas llamadas y el SDK sería dependencia innecesaria (`Auth0Client.java:33-37`).

Dos clientes `RestClient` independientes (`managementClient`, `tokenClient`), ambos con timeouts de
`app.auth0.timeout` = **3 s fijos en el YAML, sin variable de entorno** (`Auth0Client.java:55,74-86`).
Token M2M vía `POST /oauth/token` con `client_credentials`, cacheado en un campo `volatile` con doble
check + `synchronized` y **30 s de margen** antes de expirar; `expires_in` por defecto 3600 s
(`Auth0Client.java:331-362`).

| Operación | Endpoint |
|---|---|
| `findUserByEmail` | `GET /api/v2/users-by-email?email&fields=user_id,email` |
| `createUser` | `POST /api/v2/users` |
| `findUserBySubject` | `GET /api/v2/users/{id}?fields=user_id,email,user_metadata` |
| `setBlocked` | `PATCH /api/v2/users/{userId}` `{blocked}` |
| `assignUserRole` | `POST /api/v2/users/{userId}/roles` |
| `createOrganization` | `POST /api/v2/organizations` |
| `findOrganizationIdByName` | `GET /api/v2/organizations` paginado, filtro en memoria |
| `deleteOrganization` | `DELETE /api/v2/organizations/{organizationId}` |
| `isOrganizationMember` | `GET /api/v2/organizations/{orgId}/members?per_page=100` |
| `addOrganizationMember` | `POST /api/v2/organizations/{orgId}/members` |
| `assignOrganizationRole` | `POST /api/v2/organizations/{orgId}/members/{userId}/roles` |

Comportamientos a respetar:
- **No se envía `app_metadata`**: es usuario puro (`Auth0Client.java:105-108`).
- `createUser` genera una contraseña temporal de 20 chars con `SecureRandom` y la **descarta**
  (`:424-431`); `email_verified: true`.
- El nombre se resuelve con prioridad `user_metadata.name` → atributo raíz `name` (`:306-325`).
- Organizaciones: `per_page=100` y **máximo 10 páginas** (el endpoint del tenant no admite
  `q`/`fields`); se crean con `metadata={source:"urbanguard"}` para identificar huérfanas.
- Roles: `RESIDENT`/`GUARD`/`ADMIN` → `app.auth0.{resident,guard,admin}-role-id`; si falta el ID →
  `Auth0Exception` `MISSING_ROLE_ID`.
- Errores: `RestClientException` → **503**; status no-2xx → **502**, salvo `errorCode=B0001`
  (duplicado) → **409** (`:365-418`).
- `addMember` asigna además el rol de organización `RESIDENT` si `resident-role-id` está configurado;
  si **esa** asignación falla solo se registra un `warn` y no se propaga
  (`Auth0OrganizationService.java:100-108`).

El `rol`/`conjunto_id` se emiten en Auth0 (Actions/Rules) y los consumen los servicios de dominio;
este servicio solo los lee para autorizar. **Excepción**: `promoteRole` sí escribe el rol global en
Auth0, invocado por community-service al aprobar una vinculación (`UserService.java:269-285`).

## 9. Integraciones con otros servicios

Monorepo: `api-gateway` :8080, `identity-service` :8081, `community-service` :8082, `postgres:17`,
`redis:7-alpine`. Inicialización por servicio en `infra/postgres/init/01-create-databases.sh`
(`REVOKE CONNECT ... FROM PUBLIC`). **Sin Eureka ni registro de servicios**: resolución por DNS de
Compose (`identity-service:8081`) — `README.md:60-62`. Este servicio **no usa Redis** y no tiene
manifiestos `k8s/` (los tiene `api-gateway`).

**API Gateway** (`api-gateway/src/main/resources/application.yaml:71-111`): ruta única
`Path=/api/users, /api/users/me, /api/users/{userId}` → `${IDENTITY_SERVICE_URI:http://localhost:8081}`.
Los endpoints S2S **no se publican** por el Gateway. Filtros: header `X-Gateway-Source` /
`X-Gateway-Version`, `RequestRateLimiter` (token bucket Redis, replenish 10 / burst 20, clave por
usuario), `CircuitBreaker` (`identityServiceCB` → `forward:/fallback/identity`) y `Retry`
(3 reintentos en 502/503/504, **solo GET**). CORS expone `X-Correlation-ID`, `X-User-Id`, `X-User-Roles`.

**community-service** (`client/IdentityClient.java`, `RestClient` `identityRestClient`, timeouts
`app.identity.connect-timeout` 2s / `read-timeout` 3s, base `IDENTITY_SERVICE_BASE_URL`):

| Método | Endpoint de identity | Uso |
|---|---|---|
| `currentUserId(jwt)` | `GET /api/users/me` | Resuelve el `publicId`; lo consumen 4 servicios de community |
| `promoteRole(subject, role)` | `PUT /api/users/{userId}/rol` | Al aprobar una vinculación |
| `getUser(publicId)` | `GET /api/users/internal/{publicId}` | Enriquecer solicitudes |
| `addOrganizationMember(orgId, subject)` | `POST /api/auth0/organizations/{orgId}/members` | Al aprobar |
| `createAuth0Organization(complexId, displayName, jwt)` | `POST /api/auth0/organizations` | Nombre enviado: `"c_" + complexId` |
| `deleteAuth0Organization(orgId, jwt)` | `DELETE /api/auth0/organizations/{orgId}` | Compensación; 404 se trata como éxito |

Orquestación de onboarding: identity crea la organización → community persiste el conjunto → si
falla, community la elimina (`ComplexOnboardingService.java:52,78`). Los fallos de identity se mapean
a 502/503/504 en community (`IdentityClient.java:171-190`).

**Resumen de dependencias**: 1 cliente HTTP saliente (Auth0); llamadas entrantes de api-gateway y
community-service; **sin mensajería, sin cache distribuida, sin descubrimiento de servicios**.

## 10. Configuración y variables de entorno

`application.yaml` es la capa base y **siempre** se carga; los `application-{perfil}.yaml` solo se
aplican con el perfil activo y ganan en conflicto (`README.md:358-371`).
`spring.config.import: "optional:file:../../.env[.properties]"` lee el `.env` de la raíz del monorepo
en local; en Compose se sustituye por `SPRING_CONFIG_IMPORT=optional:configtree:/run/secrets/`, que
monta los Docker secrets como propiedades (`docker-compose.yml:55`).

| Variable | Default (base) | Uso |
|---|---|---|
| `IDENTITY_DB_URL` | `jdbc:postgresql://localhost:5432/urbanguard_identity` | DataSource |
| `IDENTITY_DB_USER` | `identity` | DataSource |
| `IDENTITY_DB_PASSWORD` | **sin default** | DataSource (Compose: secret → `spring.datasource.password`) |
| `JWT_ISSUER_URI` | `http://localhost:8484/` | Issuer de validación JWT |
| `JWT_AUDIENCE` | `https://urbanguard.com` | Audience de validación JWT |
| `AUTH0_DOMAIN` | `dev-urbanguard.us.auth0.com` | Host Management API |
| `AUTH0_CLIENT_ID` / `AUTH0_CLIENT_SECRET` | vacío | M2M (secret → `app.auth0.client-secret`) |
| `AUTH0_MANAGEMENT_AUDIENCE` | `https://dev-urbanguard.us.auth0.com/api/v2/` | `audience` del token M2M |
| `AUTH0_CONNECTION` | `Username-Password-Authentication` | Conexión de `createUser` |
| `AUTH0_ADMIN_ROLE_ID` / `_RESIDENT_` / `_GUARD_` | vacío | IDs de roles de Auth0 |
| `INTERNAL_SHARED_SECRET` | vacío | `X-Internal-Key` (Compose: secret → `app.internal.shared-secret`) |
| `SERVER_PORT` | `8081` | Puerto |
| `SPRING_PROFILES_ACTIVE` / `SPRING_CONFIG_IMPORT` | — | Perfil / carga de secretos |

`app.auth0.timeout: 3s` está fijado en el YAML, sin variable de entorno.
**`AUTH0_ISSUER_URI`** aparece en `.env.example` y `docker-compose.yml` pero identity-service
**no lo lee** (solo `JWT_ISSUER_URI`); está para otros servicios del monorepo.

| Perfil | Efecto |
|---|---|
| (ninguno) | PostgreSQL local, Flyway on, `validate`, puerto 8081, log `INFO` |
| `dev` | Igual + log `DEBUG` del paquete del servicio |
| `prod` | **Sin defaults, fail fast.** Sin `metrics` en actuator, log `INFO` |
| `test` | H2 `MODE=PostgreSQL`, **Flyway off**, `ddl-auto: create-drop`, secretos de prueba |

Logging: `"%5p [${spring.application.name:}, %X{correlationId:-}]"`; el MDC lo inyecta
`CorrelationIdFilter` (§12).

## 11. Manejo de errores

Contrato único `ApiError`: `{timestamp, status, error, message, path, correlationId}`.

| Excepción | Status | Message |
|---|---|---|
| `ApiException` (cualquier subclase) | el de la excepción | el de la excepción |
| `MethodArgumentNotValidException` | 400 | `"Validación fallida. " + campo: mensaje; …` |
| `HttpMessageNotReadableException` | 400 | cuerpo inválido o mal formado |
| `MethodArgumentTypeMismatchException` | 400 | `"Parámetro '<n>' inválido"` |
| `DataIntegrityViolationException` | **409** | usuario ya existe o viola unicidad (el `getMostSpecificCause` va solo al log) |
| `AccessDeniedException`, `InsufficientAuthenticationException` | 403 | acceso denegado |
| `Exception` (catch-all) | 500 | `"Error interno del servicio"` (el detalle solo al log) |

Jerarquía: `ApiException` (abstracta, con `HttpStatus`) → `Auth0Exception` (502/503, campo `code`),
`ExternalServiceException` (fallo local tras mutación en Auth0), `InvalidAuthenticatedSubjectException`
(401), `ResourceNotFoundException` (404), `UserAlreadyExistsException` (409, sin uso en `main`).

Nunca se exponen stack traces, tokens, secretos ni el cuerpo de error de Auth0; el `correlationId`
se lee del MDC en cada respuesta (`GlobalExceptionHandler.java:97-101`).
Los errores del filter chain de Spring Security **no** pasan por este handler: con `include-message:
never` y Jackson `non_null`, su cuerpo puede quedar vacío.

## 12. Observabilidad

- **Correlación** — `CorrelationIdFilter`: toma `X-Correlation-ID` o genera un UUID, lo pone en el
  MDC (`correlationId`), lo devuelve en la respuesta y lo limpia en `finally` (el hilo servlet se
  reutiliza). `@Order(HIGHEST_PRECEDENCE)` corre antes que Security.
- **Logging de acceso** — `RequestLoggingFilter`: `method`, `path`, `status`, `durationMs`, `user`
  (subject del JWT o `anon`), en `finally` para registrar también los errores. Nunca tokens ni contraseñas.
- **Health** — `/actuator/health`, `show-details: when_authorized`, probes `liveness`/`readiness`.
  Compose lo usa como healthcheck del contenedor.
- **Métricas** — `/actuator/metrics` y `/actuator/prometheus` vía `micrometer-registry-prometheus`;
  en `prod` quedan `health,info,prometheus`.
- **Trazas** — **No hay OpenTelemetry ni Zipkin.** No determinado si existe en la infraestructura de Azure.
- **Auditoría** — no hay tabla de auditoría; solo logs, con prefijo en algunos flujos
  (`[PROMOTE-ROLE]`, `[AUTH0-ORG]`).

## 13. Tests

**20 clases, 120 métodos `@Test`.** Auth0 **siempre** se mockea (`@MockitoBean`); nunca hay llamadas
de red a Auth0 real. Docker es requisito para la suite completa (Testcontainers).

| Suite | Tipo | Cubre |
|---|---|---|
| `UserServiceTest` (23) | Mockito | reglas, orden Auth0→DB, idempotencia, carreras, 502, espejo de perfil |
| `Auth0ClientTest` (21) | `MockRestServiceServer` | URL/método/body de cada llamada, caché de token, parseo de errores, timeouts, 409 `B0001` |
| `UserControllerSecurityIT` (23) | `@SpringBootTest` + MockMvc + JWT | 401/403, RBAC, M2M `SCOPE_write:users`, pipeline completo |
| `Auth0OrganizationServiceTest` (6) + `…CoverageTest` (12) | `MockitoExtension` | creación/reuso/compensación, membresía, roles |
| `UserRepositoryTest` (6) | `@DataJpaTest` + H2 | unicidades `email`/`user_id`, consultas de activos |
| `Auth0OrganizationControllerIT` (7) + `…CoverageIT` (2) | MockMvc | creación/eliminación/membresía, validación de `X-Internal-Key` |
| `InternalUserControllerIT` (3) + `…CoverageTest` (3) | Mixto | `promoteRole`, `getByPublicId`, secreto compartido ausente/incorrecto |
| `UserCurrentUserConfiguredJwtIT` (1) | Integración | `GET /api/users/me` con el decoder configurado |
| `UserJitPostgresIT` (1) | Testcontainers `postgres:17` | JIT concurrente real (`CyclicBarrier` + pool), Flyway + `validate` |
| `UserMigrationPostgresIT` (1) | Testcontainers `postgres:17` | migra a target `1`, inserta fila legacy, migra a `2`, valida restricciones |
| `GlobalExceptionHandlerTest` (4) + excepciones (4) | Unitario | mapeo excepción→status, no-filtrado de datos sensibles |
| `IdentityServiceApplicationTests` (1) | Smoke | el contexto de Spring carga |

`support/SecurityTestConfig.java`: par de claves RSA fijo por JVM, `NimbusJwtEncoder`/`NimbusJwtDecoder`
con validadores de `iss` y `aud`, y helpers `token(subject, rol, scopes[, staff])`,
`tokenWithIssuerAndAudience(...)`, `tokenFirmaInvalida()`, `publicJwksJson()`. Sustituye al decoder real
sin tocar la lógica de autorización.

Límites asumidos del perfil `test`: el dialecto H2 no es PostgreSQL real, por eso las migraciones se
validan aparte contra `postgres:17`. Surefire incluye `Test*`, `*Test`, `*Tests`, `*TestCase` **y
`*IT`** (`pom.xml:177-189`) — los `IT` corren en `mvn test`, no en `verify`.
**No hay lint ni formateador automático** (sin Checkstyle, Spotless ni PMD): el estilo se sostiene por
convención.

## 14. Build, Docker y CI

**Maven**: parent `spring-boot-starter-parent:4.1.1`; plugins `spring-boot-maven-plugin`,
`jacoco-maven-plugin:0.8.12` (report en fase `test`), `maven-surefire-plugin`.
`sonar.organization: 03brayanm`. Dependencias de test: starters `-test` de Boot 4, `h2`,
`testcontainers-junit-jupiter` + `testcontainers-postgresql`. Wrapper 3.9.16 (`only-script`).

**Dockerfile** multi-etapa: `maven:3.9-eclipse-temurin-21` (build, con cache de dependencias vía
`dependency:go-offline` copiando solo `pom.xml`) → `eclipse-temurin:21-jre-alpine`. Usuario no-root
`spring`, `EXPOSE 8081`, `-XX:MaxRAMPercentage=75.0`. La User Database es **externa** al contenedor.
`.dockerignore` excluye `target/`, `.git/`, `.idea/`, `.mvn/`, `*.iml`, `README.md`.

**CI** (`.github/workflows/identity-service-ci.yml`, triggers por path `services/identity-service/**`):
`mvn -B verify` + SonarCloud (`sonar.projectKey=03BrayanM_urbanguard-identity-service`); solo en push a
`main`: login Azure → `az acr login` (`urbanguardacr`) → build/push de `identity-service:${{ github.sha }}`
y `:latest` → `az containerapp update --name identity-service --resource-group urbanguard-rg`.
**Destino de producción: Azure Container Apps**, no Kubernetes.

```powershell
.\mvnw.cmd test                                              # requiere Docker (Testcontainers)
$env:SPRING_PROFILES_ACTIVE = "dev"; .\mvnw.cmd spring-boot:run
docker compose up -d --build                                # desde la raíz del monorepo
```

## 15. Convenciones, deuda y puntos abiertos

**Convenciones observadas**
- Javadoc y comentarios en **español**, muy densos, con referencias a secciones de `ARCHITECTURE.md`
  (§6, §16–§32, §41, §48).
- Nombres de dominio en español con tildes en camelCase (`crearParaUsuario`, `findAllByActivoTrue`);
  la capa técnica (controller/service/repository) en inglés.
- DTOs `record` inmutables; mapper como clase final con métodos estáticos, **sin MapStruct**
  (decisión de simplicidad, `UserMapper.java:5-8`).
- `saveAndFlush` explícito antes de leer o devolver.
- Excepciones de negocio con `HttpStatus` embebido + un único `@RestControllerAdvice`.

**Deuda y puntos abiertos** (verificados en el código)
1. **`docs/` no existe.** El README remite a `docs/CURRENT_STATE.md`, `docs/DECISIONS.md` y cita
   `ARCHITECTURE.md` por secciones, pero no hay tal directorio. El propio README califica de
   "líneas heredadas" su sección 4 y remite a esos documentos: **No determinable** desde el código.
2. **`UpdateUserRequest` está definido y testeado pero ningún endpoint lo usa**, y el javadoc de
   `UserController` documenta un `PUT /api/users/me` (`UserController.java:36-39`) que **no está
   implementado** (solo queda el import del DTO).
3. **`UserAlreadyExistsException` (409) nunca se lanza en `main`**; el 409 real lo produce el handler
   de `DataIntegrityViolationException`. `UserRepository.existsByEmailIgnoreCase` tampoco se usa.
4. **`POST /api/auth0/organizations/{id}/members` es `permitAll`** y acepta el `userId` del cuerpo sin
   usar el JWT: su única defensa es `X-Internal-Key`.
5. **Idempotencia parcial del JIT**: `isAuth0SubjectUniqueConflict` solo reconoce la constraint
   `users_user_id_key` (`UserService.java:153-162`); un conflicto por `email` durante el JIT se
   traduce a 409 en vez de resolverse idempotentemente.
6. **`GET /api/users/me` no distingue token de usuario de token M2M** — pendiente declarado por el
   propio README (`README.md:8-9`).
7. **Sin job de reconciliación** Auth0↔DB: si el cliente nunca reintenta tras el paso 4 queda una
   inconsistencia silenciosa (`README.md:344-346`).
8. **Organizaciones huérfanas** si la compensación falla: deben limpiarse manualmente filtrando por
   `metadata.source=urbanguard` (`Auth0OrganizationService.java:57-60`).
9. **Límite de `findOrganizationIdByName`**: 10 páginas × 100 = 1000 organizaciones.
10. `frontend/android` y `legacy/UrbanGuard-Apigateway` se mencionan en el README raíz pero
    **no existen** en el repositorio.
