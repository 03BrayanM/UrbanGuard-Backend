# community-service

> Contexto técnico por inspección estática del código. No se modificó ningún archivo del
> proyecto. Base analizada: rama `crear_vigilante`, commit `c7196b9`, `git status` limpio.

---

## 1. Propósito

Dominio de **comunidad residencial** del backend UrbanGuard: conjuntos, unidades,
membresías y vinculación de usuarios a un conjunto.

Responsabilidades: alta de conjuntos (con activación por código y creación de su Auth0
Organization), emisión/rotación de join codes, búsqueda de conjunto por join code,
solicitud de vinculación y su resolución administrativa, listado de conjuntos del usuario
y estado de vinculación (`/api/community/me`, que reintenta sincronizaciones pendientes
con Auth0).

**No es responsabilidad de este servicio** (verificable en el código):

- Autenticación, usuarios, roles en Auth0 y Management API → `identity-service`
  (aquí solo se es cliente HTTP suyo).
- Enrutamiento, CORS, rate limiting, circuit breaker, retry → `api-gateway`.
- Datos de usuario: aquí solo se persiste el `public_id` UUID que devuelve identity
  en `GET /api/users/me`.

---

## 2. Información general

| Elemento | Valor |
|---|---|
| Lenguaje / Java | Java 21 (`java.version`, CI con Temurin 21) |
| Framework | Spring Boot **4.1.1** (`spring-boot-starter-parent`) |
| Build tool | Maven, wrapper **3.9.16** (`mvnw`) |
| Coordenadas | `co.edu.unicauca:community-service:0.0.1-SNAPSHOT` |
| Base de datos | PostgreSQL 17, base `urbanguard_community`, usuario `community` (aislada, creada por `infra/postgres/init/01-create-databases.sh`) |
| ORM | Spring Data JPA / Hibernate 7 (`ddl-auto=validate`, `open-in-view=false`) |
| Migraciones | Flyway, `classpath:db/migration`, V1 → V8 |
| API | REST/JSON (`spring-boot-starter-webmvc`) |
| Salida HTTP | `spring-boot-restclient` (`RestClient` + `JdkClientHttpRequestFactory`) |
| Autenticación | OAuth2 Resource Server JWT (Auth0), `STATELESS`, CSRF off |
| Autorización | `@EnableMethodSecurity` + `@PreAuthorize`; claim `https://urbanguard.com/rol` → `ROLE_<valor>` |
| Puerto | 8082 |
| Mensajería / Redis / caché | **No se usan** |
| Swagger / OpenAPI | **No existe** |
| Observabilidad | Actuator: solo `health`, `show-details: never` |
| Calidad | JaCoCo 0.8.12 (report en fase `test`), SonarCloud (`sonar.organization=03brayanm`) |
| Lombok | Declarado y configurado como annotation processor, pero **no se usa** en ninguna clase |
| Despliegue | Docker multi-stage → Azure Container Apps (ACR `urbanguardacr`) |

Monorepo: `api-gateway` (8080) → `identity-service` (8081) → `community-service` (8082).

---

## 3. Arquitectura

### 3.1 Capas

Arquitectura **por capas** organizada por paquetes técnicos. No es hexagonal ni DDD: no
hay puertos/adaptadores ni casos de uso separados de la capa web. Toda la inyección es por
constructor (el único `@Autowired` explícito está en `IdentityClient`, para el
`@Qualifier("identityRestClient")`).

| Paquete | Responsabilidad |
|---|---|
| `controller` | Mapeo HTTP, `HttpStatus`, parseo del body. Sin lógica de negocio. |
| `service` | Orquestación de negocio (sin `@Transactional`) + beans `*Transaction` que delimitan la frontera de escritura. |
| `service.activation` | Interfaz `ActivationCodeVerifier` + única implementación de prototipo. |
| `repository` | Spring Data JPA; JPQL explícito donde hace falta `join fetch` o filtro de alcance. |
| `entity` | Entidades JPA y enums. Sin setters públicos: el estado cambia por métodos de dominio. |
| `dto.request` / `dto.response` | Records de entrada/salida. |
| `client` | `IdentityClient`: único cliente HTTP saliente. |
| `config` | Bean `RestClient` + `@ConfigurationProperties("app.identity")`. |
| `security` | Cadena de filtros y conversión de claims a authorities. |
| `exception` | `ApiException`, `GlobalExceptionHandler`, `ApiError`, `ApiErrorWriter`. |
| `validation` | `StrictRequestParser`. |

### 3.2 Flujo de una petición

```text
JWT (issuer + audience) → SecurityFilterChain → @PreAuthorize
  → Controller → Service (reglas; resuelve el userId vía IdentityClient)
  → *Transaction (@Transactional) → Repository → PostgreSQL (Flyway gestiona el esquema)
  IdentityClient (RestClient) → identity-service:8081 → Auth0 Management API   [cuando aplica]
```

### 3.3 Patrones

1. **Orquestador + frontera transaccional explícita.** Los servicios de negocio no son
   transaccionales; delegan la escritura a `ComplexCreationTransaction`,
   `JoinCodeRotationTransaction` o `JoinRequestTransaction`. Permite abrir y cerrar
   transacciones independientes y hacer llamadas remotas entre ellas.
2. **Compensación tipo saga.** Si la escritura local de un conjunto falla tras crear la
   Auth0 Organization, se llama a su borrado en identity (best-effort, loguea el fallo;
   `404` en la compensación = éxito).
3. **Idempotencia por clave natural** `UNIQUE(name, address, city)`: si el mismo usuario ya
   creó ese conjunto se devuelve la membresía existente; si es de otro usuario, `409`.
4. **Bloqueo pesimista + retry.** La rotación de join codes usa `PESSIMISTIC_WRITE` sobre
   el conjunto; la generación reintenta hasta 8 veces ante colisión de hash, detectada por
   `PSQLException` SQLState `23505` sobre `uq_join_codes_code_hash`.
5. **Reintento diferido de integración externa, sin cola ni jobs.** `join_requests` guarda
   los flags de sincronización; si la llamada a Auth0 falla, la aprobación no se revierte y
   el reintento ocurre en la siguiente lectura de `/api/community/me`.
6. **Consultas con `join fetch`** en todo repositorio que devuelva `JoinRequest`
   (obligatorio con `open-in-view=false`).
7. **Parseo estricto** de los DTOs de onboarding: `FAIL_ON_UNKNOWN_PROPERTIES` +
   `FAIL_ON_TRAILING_TOKENS` + Bean Validation, todo fallo → `400`.

### 3.4 Convenciones de código

- Español en mensajes, comentarios y nombres de test; inglés en identificadores.
- **Tabs** en casi todo el árbol, salvo `client/`, `config/`, `dto/`, `entity/`,
  `repository/` y `GlobalExceptionHandler` (4 espacios). Sin formatter ni linter en el
  `pom.xml`: al editar, copiar el estilo del archivo destino.
- DTOs como `record`; entidades con constructor `protected` sin setter; IDs generados en el
  constructor con `UUID.randomUUID()` (nunca `@GeneratedValue`).
- Los DTOs de onboarding se validan dentro de `StrictRequestParser`, no con `@Valid`.

---

## 4. Estructura del proyecto

```text
community-service/
├── Dockerfile                      # maven:3.9-temurin-21 → temurin:21-jre-alpine, user spring
├── pom.xml                         # Spring Boot 4.1.1 · Java 21 · JaCoCo · Lombok
├── mvnw, mvnw.cmd, .mvn/          # Maven wrapper 3.9.16
├── PLAN_VINCULACION.md             # plan del flujo de vinculación (parcialmente realizado)
├── .dockerignore, .gitignore, .gitattributes
└── src/
    ├── main/java/co/edu/unicauca/community_service/
    │   ├── CommunityServiceApplication.java
    │   ├── client/IdentityClient.java
    │   ├── config/IdentityClientConfig.java, IdentityClientProperties.java
    │   ├── controller/  ActivationController, CommunityController, ComplexController,
    │   │                JoinCodeController, JoinRequestController
    │   ├── dto/request/   CreateComplexRequest, CreateJoinRequest, RejectJoinRequest,
    │   │                  VerificationRequest
    │   ├── dto/response/  CommunityMeResponse, ComplexLookupResponse, ComplexSummaryResponse,
    │   │                  CreateComplexResponse, JoinCodeResponse, JoinRequestResponse,
    │   │                  UnitLookupResponse
    │   ├── entity/  ResidentialComplex, Unit, Membership, JoinCode, JoinRequest,
    │   │            MembershipRole, JoinCodeStatus, JoinRequestStatus
    │   ├── exception/  ApiException, GlobalExceptionHandler, ApiError, ApiErrorWriter
    │   ├── repository/  ResidentialComplexRepository, UnitRepository, MembershipRepository,
    │   │                JoinCodeRepository, JoinRequestRepository
    │   ├── security/SecurityConfig.java
    │   ├── service/  ComplexOnboardingService, ComplexCreationTransaction, ComplexListingService,
    │   │             JoinCodeService, JoinCodeRotationTransaction, JoinCodeGenerator,
    │   │             JoinCodeHasher, JoinCodeCollisionException, JoinRequestService,
    │   │             JoinRequestTransaction, activation/{ActivationCodeVerifier,
    │   │             FixedActivationCodeVerifier}
    │   └── validation/StrictRequestParser.java
    ├── main/resources/
    │   ├── application.yaml, application-prototype.yaml
    │   └── db/migration/ V1 … V8
    └── test/java/co/edu/unicauca/community_service/
        ├── CommunityServiceApplicationTests, OnboardingPostgresTests,
        │   JoinCodePostgresTests, JoinRequestApprovalPostgresTests, V3MigrationSafetyTests
        ├── client/IdentityClientTests
        ├── config/ActuatorHealthTests
        ├── security/SecurityConfigTests, JwtDecoderValidationTests
        └── service/ComplexOnboardingServiceTest, JoinCodeSecurityTests,
                      JoinRequestServiceTest
```

---

## 5. API

Todas las rutas requieren JWT válido salvo `/actuator/health`. La columna *Authz* recoge la
regla ya aplicada; el mecanismo está en §8.

| Método | Ruta | Authz | Éxito | Reglas de negocio |
|---|---|---|---|---|
| POST | `/api/activations/verification-requests` | autenticado | `202` | No admite cuerpo (si viene, `400`). No persiste nada. |
| POST | `/api/activations/verifications` | autenticado | `204` | Body `{"code"}`; compara con `app.activation.fixed-code`; si no coincide, `422`. |
| POST | `/api/complexes` | autenticado | `201` | Devuelve `(complexId, membershipId, role=ADMIN)`. Genera las unidades `1..numberOfUnits` en la misma transacción. |
| GET | `/api/complexes` | autenticado | `200` | Conjuntos del usuario vía sus membresías. |
| POST | `/api/complexes/{complexId}/join-codes` | autenticado + rol ADMIN **de ese conjunto** (verificado en BD) | `201` | `Cache-Control: no-store`; revoca el ACTIVE previo; código TTL 30 min. |
| GET | `/api/community/conjuntos/codigo/{codigo}` | `isAuthenticated() and !hasAnyRole('RESIDENT','GUARD','ADMIN')` | `200` / `404` | Devuelve conjunto + sus unidades. Solo usuarios **sin rol de negocio**. |
| GET | `/api/community/me` | `isAuthenticated()` | `200` | `CommunityMeResponse(memberships, pendingRequests, tokenRefreshRequired)`; reintenta la sincronización pendiente. |
| POST | `/api/community/solicitudes-vinculacion` | `isAuthenticated() and !hasAnyRole('RESIDENT','GUARD','ADMIN')` | `201` | Body `{complexId, unitId}` (nunca `userId`). `404` conjunto/unidad, `409` ya vinculado o solicitud pendiente. Captura nombre y email del JWT como snapshot. |
| GET | `/api/community/solicitudes-vinculacion?estado=…` | `isAuthenticated()` | `200` | `estado` ∈ {PENDING, APPROVED, REJECTED}; otro valor → `400`. El alcance se filtra **por datos** (`findForAdmin` exige membresía ADMIN del conjunto). |
| PATCH | `/api/community/solicitudes-vinculacion/{id}/aprobar` | `isAuthenticated()` + alcance admin (por datos) | `200` | Crea `Membership(RESIDENT)` y pasa a `APPROVED`; después sincroniza con Auth0 (su fallo no revierte). `404` inexistente, `403` admin ajeno, `409` ya resuelta. |
| PATCH | `/api/community/solicitudes-vinculacion/{id}/rechazar` | `isAuthenticated()` + alcance admin | `204` | Body opcional `{reason}` (máx. 500). No crea membresía. |
| GET | `/actuator/health` | **público** | `200` | Sin `details` ni `components`; las subrutas (`/liveness`) → `401`. |

**Formato de error** (uniforme, también en la capa de seguridad):

```json
{ "timestamp": "...", "status": 409, "error": "Conflict",
  "message": "...", "path": "/api/...", "correlationId": null }
```

| Excepción | Respuesta |
|---|---|
| `ApiException` | El `HttpStatus` que transporta + su mensaje |
| `DataIntegrityViolationException` | `409` (clave natural duplicada o violación de unicidad) |
| `HttpMessageNotReadableException` | `400` |
| `MethodArgumentTypeMismatchException` | `400` |
| `IllegalStateException` (p. ej. solicitud ya resuelta) | `500` genérico |
| Cualquier otra | `500`, o el status si la excepción implementa `ErrorResponse` |

---

## 6. Modelo de datos

### 6.1 Migraciones Flyway

| V | Archivo | Aporte |
|---|---|---|
| V1 | `create_initial_onboarding_domain` | `residential_complexes`, `memberships`, `membership_roles` |
| V2 | `create_join_codes` | `join_codes` + índice único parcial de un `ACTIVE` por conjunto |
| V3 | `single_membership_role_and_unit_fields` | Consolida `memberships.role` (elimina `membership_roles`), añade `memberships.unit` y `number_of_units`; **aborta** si alguna membresía no tiene exactamente un rol |
| V4 | `add_auth0_organization_and_natural_key` | `auth0_organization_id` + `UNIQUE(name, address, city)` |
| V5 | `create_units_and_join_requests` | `units`, `memberships.unit_id`, `join_requests` |
| V6 | `backfill_units_for_existing_complexes` | Genera unidades `1..number_of_units` con `gen_random_uuid()` |
| V7 | `track_organization_sync` | `organization_sync_pending`, `organization_sync_error` |
| V8 | `add_applicant_snapshot_to_join_requests` | `applicant_name`, `applicant_email` |

### 6.2 Tablas

**`residential_complexes`** — `id` UUID PK · `name` VARCHAR(150) · `address` VARCHAR(255) ·
`city` VARCHAR(120) (los tres NOT NULL con CHECK no-blanco) · `number_of_units` INTEGER
NOT NULL CHECK > 0 (V3) · `auth0_organization_id` VARCHAR(255) nullable (V4) ·
`UNIQUE(name, address, city)`.

**`units`** — `id` UUID PK · `complex_id` UUID FK NOT NULL · `identifier` VARCHAR(80) ·
`normalized_identifier` VARCHAR(80) mayúsculas · `UNIQUE(complex_id, normalized_identifier)`
· `UNIQUE(id, complex_id)` (esta última habilita la FK compuesta de `join_requests`).

**`memberships`** — `id` UUID PK · `user_id` UUID NOT NULL · `complex_id` UUID FK NOT NULL ·
`role` VARCHAR(32) NOT NULL ∈ {ADMIN, RESIDENT, GUARD} · `unit` TEXT (identificador legible,
V3) · `unit_id` UUID FK nullable (V5) · `UNIQUE(user_id, complex_id)`
(`uq_membership_user_complex`: una membresía por usuario y conjunto).

**`join_codes`** — `id` UUID PK · `complex_id` UUID FK NOT NULL · `code_hash` CHAR(64)
UNIQUE (HMAC-SHA256 hex; el código nunca se persiste) · `status` ∈ {ACTIVE, REVOKED} con
CHECK de coherencia con `revoked_at` · `created_at` / `expires_at` TIMESTAMPTZ
(`expires_at = created_at + 30 min`, constante en `JoinCode`) · índice único parcial
`uq_join_codes_active_complex (complex_id) WHERE status='ACTIVE'`.

**`join_requests`** — `id` UUID PK · `user_id` UUID NOT NULL · `complex_id` / `unit_id` UUID
NOT NULL con **FK compuesta** `fk_join_request_unit_complex (unit_id, complex_id) →
units(id, complex_id)`, que garantiza que la unidad pertenece al conjunto · `status` ∈
{PENDING, APPROVED, REJECTED}, solo `PENDING` mutable · `created_at` NOT NULL ·
`resolved_at` / `resolved_by` · `rejection_reason` VARCHAR(500) ·
`role_sync_pending`/`role_sync_error` · `organization_sync_pending`/`organization_sync_error`
(V7) · `applicant_name`/`applicant_email` (V8) · índice único parcial
`uq_join_requests_pending_user_complex (user_id, complex_id) WHERE status='PENDING'` ·
índices `ix_join_requests_complex_status` e `ix_join_requests_user_status`.

### 6.3 Semántica que no se deduce del esquema

- `memberships.user_id` y `join_requests.user_id` son el **`public_id` UUID de
  identity-service**, no el `sub` de Auth0. El `sub` solo existe en memoria
  (ver §9.3).
- La fila de `memberships` con `role=RESIDENT` **es** la residencia aprobada: no existe
  tabla `residents` y no debe crearse.
- `membership_roles` fue eliminada en V3; el rol es una sola columna.
- `join_codes.code_hash` es la única huella del código: la búsqueda por join code compara
  hashes, nunca consulta un código en claro.

---

## 7. Configuración

### 7.1 Variables de entorno

| Variable | Obligatoria | Default | Destino |
|---|---|---|---|
| `COMMUNITY_DB_URL` | No | `jdbc:postgresql://localhost:5432/urbanguard_community` | `spring.datasource.url` |
| `COMMUNITY_DB_USER` | No | `community` | `spring.datasource.username` |
| `COMMUNITY_DB_PASSWORD` | **Sí** | — | Sin default: el arranque falla si falta |
| `AUTH0_ISSUER_URI` | **Sí** | — | `issuer-uri` del Resource Server |
| `AUTH0_AUDIENCE` | **Sí** | — | Lista `audiences` validada del JWT |
| `IDENTITY_SERVICE_BASE_URL` | **Sí** | — | `app.identity.base-url` |
| `JOIN_CODE_HMAC_SECRET` | **Sí** | — | `app.join-code.hmac-secret`: Base64, ≥ 32 bytes o falla el arranque |
| `ACTIVATION_FIXED_CODE` | **Sí** en el perfil por defecto | `0000` solo en perfil `prototype` | `app.activation.fixed-code` |
| `INTERNAL_SHARED_SECRET` | No (recomendada) | `""` | `app.identity.internal-key` → header `X-Internal-Key` |
| `IDENTITY_CONNECT_TIMEOUT` | No | `2s` | `app.identity.connect-timeout` |
| `IDENTITY_READ_TIMEOUT` | No | `3s` | `app.identity.read-timeout` |
| `SERVER_PORT` | No | `8082` | `server.port` |

Además `spring.config.import: "optional:file:../../.env[.properties]"` carga el `.env` de
la raíz del monorepo al ejecutar desde el directorio del módulo.

En Docker Compose los secretos llegan como archivos en `/run/secrets/` y se inyectan con
`SPRING_CONFIG_IMPORT=optional:configtree:/run/secrets/`, resolviendo estas claves:
`spring.datasource.password`, `app.identity.internal-key`, `app.join-code.hmac-secret`,
`app.activation.fixed-code`.

### 7.2 Perfiles y propiedades

Solo existen el perfil por defecto y `prototype` (fija el código de activación en `0000`).
No hay perfil de test. Logging: `RequestMappingHandlerMapping` a `DEBUG` para trazar rutas.
El esquema es responsabilidad exclusiva de Flyway: Hibernate solo valida.

---

## 8. Seguridad

- Resource Server JWT: firma vía JWKS del `issuer-uri` + validación de `audience`.
- **Claims → authorities**: authorities de los *scopes* del token **más**
  `ROLE_<valor>` derivada del claim `https://urbanguard.com/rol`. El claim se lee como
  **valor único** (`toString()`), no como lista.
- Filtros: CSRF deshabilitado, `STATELESS`, `/actuator/health` `permitAll()` y
  `anyRequest().authenticated()`.
- Errores de seguridad en el mismo formato JSON de §5: `401` "Autenticación requerida"
  (con `WWW-Authenticate` de `BearerTokenAuthenticationEntryPoint`) y `403` "Acceso denegado".
- **El alcance administrativo no se resuelve por rol global sino consultando `memberships`**
  (o filtrando en el JPQL de `findForAdmin`). Los `@PreAuthorize` por rol de los endpoints
  de solicitante de §5 solo comprueban la *ausencia* de rol de negocio.
- S2S: `X-Internal-Key` compartido con identity para operaciones internas. Este servicio
  **solo lo envía**; no lo valida en ningún endpoint propio.
- CORS no se configura aquí (se centraliza en el gateway).
- `FixedActivationCodeVerifier` es un secreto fijo compartido; el propio código y
  `application.yaml` lo marcan como no apto para producción. `ActivationController`
  loguea el código recibido en `log.info`.

---

## 9. Integraciones

### 9.1 Operaciones contra `identity-service` (llamada directa, sin gateway)

| Método `IdentityClient` | Ruta en identity | Autorización | Cuerpo / retorno |
|---|---|---|---|
| `currentUserId(jwt)` | `GET /api/users/me` | `Bearer` del usuario final | Lee `id` (UUID público) y **reenvía el JWT del usuario**. Es el mecanismo con el que el servicio obtiene su propia identidad para consultar la BD. |
| `getUser(publicId)` | `GET /api/users/internal/{publicId}` | `X-Internal-Key` | `userId` (= `sub` de Auth0), `email`, `nombres`, `apellidos`, `telefono`, `activo`, timestamps. |
| `promoteRole(sub, role)` | `PUT /api/users/{userId}/rol` | `X-Internal-Key` | `{"rol": "RESIDENT"}` → `204`. El `userId` de la ruta es el **`sub`**, no el UUID público. |
| `addOrganizationMember(orgId, sub)` | `POST /api/auth0/organizations/{organizationId}/members` | `X-Internal-Key` | `{"userId": "<sub>"}` → `204`. Alta en la Auth0 Organization del conjunto. |
| `createAuth0Organization(complexId, name, jwt)` | `POST /api/auth0/organizations` | `Bearer` del usuario + `X-Internal-Key` | `{"name": "c_<complexId>", "displayName": …}` → `{auth0OrganizationId}`. **Nunca envía `userId` ni rol**: identity los deduce del `sub` del JWT. |
| `deleteAuth0Organization(orgId, jwt)` | `DELETE /api/auth0/organizations/{organizationId}` | `Bearer` + `X-Internal-Key` | Compensación; `404` se trata como éxito. |

Mapeo de errores del cliente: `401 → 401`, `403 → 403`, cualquier otro status → `502`;
timeout (`HttpTimeoutException`/`SocketTimeoutException`) → `504`; fallo de conexión → `503`.
No se reenvía el cuerpo ni los tokens de identity.

### 9.2 Entrada desde `api-gateway`

Rutas de gateway que alcanzan este servicio:

| Ruta de gateway | Método | Filtros |
|---|---|---|
| `/api/activations/verification-requests`, `/api/activations/verifications`, `/api/complexes`, `/api/complexes/{complexId}/join-codes` | `POST` | RL + CB + Retry (solo `GET`) |
| `/api/complexes` | `GET` (ruta exacta) | RL + CB + Retry |
| `/api/community/conjuntos/codigo/{codigo}` | `GET` | RL + CB |
| `/api/community/solicitudes-vinculacion/**`, `/api/community/me` | todos | RL + CB |

RL = `RequestRateLimiter` con token bucket en Redis (`replenishRate: 10`,
`burstCapacity: 20`, clave por usuario vía `userKeyResolver`);
CB = `CircuitBreaker` `communityServiceCB` con fallback `forward:/fallback/community`.
Retry se limita a métodos `GET` (`BAD_GATEWAY`/`SERVICE_UNAVAILABLE`/`GATEWAY_TIMEOUT`).

El gateway **no** expone `/api/users/{userId}/rol` (endpoint interno de identity).

### 9.3 Dos identificadores que no deben confundirse

`memberships.user_id` / `join_requests.user_id` = **UUID público** de identity, persistido.
`sub` de Auth0 (p. ej. `auth0|abc123`) = solo en memoria, se obtiene vía
`identity.getUser(publicId).userId()` y se reenvía a identity para actuar sobre Auth0.

### 9.4 Resto de dependencias

PostgreSQL 5432 (base aislada: `REVOKE CONNECT ... FROM PUBLIC`). Redis no lo usa este
servicio. Auth0 no se llama directamente.

---

## 10. Pruebas

12 clases. `mvn verify` (ejecuta JaCoCo) es lo que corre la CI; las de Testcontainers
requieren Docker.

| Clases | Tipo | Qué cubren |
|---|---|---|
| `JoinRequestServiceTest`, `ComplexOnboardingServiceTest` | Unitarias (Mockito) | Aprobación con sincronización OK / fallida / conjunto sin org, `403` por falta de alcance, snapshot de nombre y email desde claims, enriquecimiento desde identity, nombre nunca = UUID, compensación de la Organization. |
| `JoinCodeSecurityTests` | Unitarias (sin framework) | Alfabeto del generador, HMAC (case-insensitive, ≥32 bytes, Base64 inválido), colisión de hash, rotación. |
| `IdentityClientTests` | Cliente HTTP (`com.sun.net.httpserver.HttpServer` real) | Timeouts, mapeo de status, headers `Authorization`/`X-Internal-Key`, método y cuerpo. |
| `SecurityConfigTests` (`@WebMvcTest`), `JwtDecoderValidationTests` (claves RSA + `NimbusJwtEncoder`) | Seguridad MVC | `401` sin token, `401` con token inválido, `200` con token válido, rechazo de `audience` incorrecta. |
| `ActuatorHealthTests` | Contexto sin DataSource/JPA/Flyway | Health público sin detalles; subrutas no públicas. |
| `OnboardingPostgresTests`, `JoinRequestApprovalPostgresTests`, `JoinCodePostgresTests` | Integración (Testcontainers `postgres:17` + Flyway + JPA reales) | Endpoints vía MockMvc, idempotencia, **carrera de creación concurrente** (`CyclicBarrier`), cascadas lazy, reintento de sincronización en `/me`, join codes. |
| `V3MigrationSafetyTests` | Migraciones (Flyway sobre esquemas aislados) | V3 aborta con 0 o >1 roles por membresía; no inventa `number_of_units`. |
| `CommunityServiceApplicationTests` | Contexto + BD real | `@EnabledIfEnvironmentVariable(COMMUNITY_DB_PASSWORD)`: verifica la BD real y que no hay migraciones pendientes. **Se salta sin BD local.** |

Convenciones: `@MockitoBean` (no `@MockBean`), `@DynamicPropertySource` para las variables
de entorno, `@ActiveProfiles("prototype")` para no depender del secreto de activación, y
secreto de test `MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=` (Base64 de 32 bytes).

No hay `@WebMvcTest` de los controladores de negocio: el flujo de vinculación se cubre a
nivel de servicio y de persistencia real.

---

## 11. Despliegue

- **Dockerfile**: build con `maven:3.9-eclipse-temurin-21` (`dependency:go-offline`, luego
  `package -DskipTests`); runtime `eclipse-temurin:21-jre-alpine`, usuario no root `spring`,
  `EXPOSE 8082`, `ENTRYPOINT java -XX:MaxRAMPercentage=75.0 -jar app.jar`.
- **Compose** (raíz del monorepo): depende de `postgres` y de `identity-service`, ambos con
  `condition: service_healthy`; healthcheck `GET /actuator/health`.
- **CI** (`.github/workflows/community-service-ci.yml`): se dispara en push a
  `main`/`feature/*` y en PR a `main`, filtrando por `services/community-service/**`.
  1. `mvn -B verify` + `sonar-maven-plugin:sonar`
     (proyecto `03BrayanM_urbanguard-community-service`).
  2. Solo en push a `main`: build y push de `urbanguardacr.azurecr.io/community-service:<sha>`
     y `:latest`.
  3. `az containerapp update` sobre la app `community-service` del resource group `urbanguard-rg`.
- No hay manifiestos Kubernetes para este servicio (solo `services/api-gateway/k8s`).

---

## 12. No determinado

- **Rol `GUARD` (vigilante)**: existe en `MembershipRole` y aparece en las reglas de
  `@PreAuthorize`, pero **no hay ningún endpoint, servicio ni flujo de vigilante** en este
  servicio. La rama actual se llama `crear_vigilante`; el alcance previsto **no es
  determinable** desde el código.
- **Estado `USER`**: `PLAN_VINCULACION.md` lo describe como estado de UI cuando el token no
  trae rol. No está persistido ni representado por ningún enum de este servicio.
- **Documentación**: no hay `README.md` ni `ARCHITECTURE.md` de community-service (sí los hay
  de `api-gateway`, `identity-service` y de la raíz). `PLAN_VINCULACION.md` es el único
  documento propio: describe un plan **parcialmente realizado** (búsqueda, creación de
  solicitud y resolución administrativa existen; el job de reintento, M2M en lugar de
  `X-Internal-Key` y el `tokenRefreshRequired` refinado, no).
- **Mensajería, caché, métricas propias, tracing**: no existen (sin cliente Redis, sin
  Prometheus, sin OpenTelemetry).
- **Rate limiting propio**: no hay; depende del gateway.
- **Paginación**: `GET /api/community/solicitudes-vinculacion` y `/me` devuelven listas
  completas.
- **Versionado de API**: las rutas no llevan prefijo de versión.

---

## 13. Hechos observables en el código

Contexto para trabajar encima sin asumir correcciones:

1. `JoinRequestService.lookup` resuelve el join code con `joinCodes.findAll()` y filtrado en
   memoria (`ACTIVE` + vigencia + comparación de hash), sin query por hash.
2. `JoinRequestService.approve` calcula `alreadyResident` y no lo usa (líneas 136-137).
3. `approve` está anotado `@Transactional` y hace llamadas HTTP a identity dentro de la
   transacción; por eso delega la escritura a `JoinRequestTransaction`.
   `reject` no está anotado y delega el cambio de estado a `JoinRequestTransaction.reject`,
   que sí lo está.
4. `ApiError.correlationId` es siempre `null` aquí: no existe `CorrelationIdFilter` en este
   servicio (sí en `api-gateway` e `identity-service`), aunque el gateway propaga
   `X-Correlation-ID`.
5. `IdentityClient.mapStatus` y `mapAccess` reciben un parámetro `resource` que no se usa en
   el mensaje de error.
6. `api-gateway` declara en CORS `allowed-methods: GET, POST, PUT, DELETE, OPTIONS`:
   **`PATCH` no está incluido** y este servicio expone dos endpoints `PATCH`. Si el cliente
   fuera navegador, el preflight fallaría; con un cliente Android nativo no aplica. No está
   determinado si algún consumidor web usa estos endpoints.
