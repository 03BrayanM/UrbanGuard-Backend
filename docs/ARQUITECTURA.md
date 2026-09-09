# UrbanGuard — Microservices Architecture (Contexto para agentes)

> Contexto auto-contenido de la arquitectura existente, estado real del código y problemas conocidos. **Este documento NO impone decisiones de diseño**; solo describe hechos verificables para que el lector decida. Última actualización: 2026-09-09.

## 1. ¿Qué es UrbanGuard?

Backend de un sistema de seguridad residencial multi-conjunto: gestión de usuarios (residentes, guardias, administradores), solicitudes de vinculación, censo y (futuro) publicaciones/alertas/comentarios. Roles: `RESIDENT`, `GUARD`, `ADMIN` (enum en `identity-service/.../enums/Rol.java`). Arquitectura de microservicios, pero **solo uno de los tres servicios está implementado**.

Prioridades declaradas por el equipo (para ponderar en cualquier propuesta): **simplicidad > complejidad empresarial**; luego separación de responsabilidades → eficiencia → seguridad → escalabilidad progresiva. No hay intención de compartir bases de datos entre servicios ni de adoptar tecnología sin necesidad.

## 2. Repositorio — estructura

```
UrbanGuard-Backend/
├── api-gateway/          Spring Cloud Gateway (Spring Boot 3.4.3) — IMPLEMENTADO
├── identity-service/     Auth/Users Service (Spring Boot 4.1.1) — IMPLEMENTADO (31 tests verdes)
├── community-service/    Community Service (Spring Boot 4.1.1) — VACÍO (bootstrap)
├── prompt_user_service_ajustado.md   Especificación funcional del identity-service (50 secciones)
├── README.md (raíz)
└── (NO existe ARCHITECTURE.md ni contratos de API versionados en el repo)
```

## 3. Servicios — estado real

### 3.1 API Gateway (`api-gateway`)
- Spring Boot **3.4.3**, Spring Cloud **2024.0.0**, Java 21, reactivo (WebFlux + Reactor Netty). Puerto `8080`.
- Valida JWT como Resource Server (issuer/JWKS autoconfigurado).
- Rutas (`src/main/resources/application.yaml`):
  - `/api/users/**`, `/api/auth/**` → `http://localhost:8081` (identity-service)
  - `/api/community/**` → `http://localhost:8082` (community-service, **no existe**)
- Filtros por ruta: cabeceras `X-Gateway-Source`/`X-Gateway-Version`, `RequestRateLimiter` (Token Bucket en Redis, key-resolver `@userKeyResolver`), `CircuitBreaker` + fallback (`/fallback/identity`, `/fallback/community`), `Retry` solo `GET` con backoff.
- Componentes: `SecurityConfig`, `RateLimiterConfig`, `FallbackController`, `CorrelationIdWebFilter`, `RequestLoggingWebFilter`.
- Redis requerido para rate limiting (`docker-compose up -d redis`); Eureka deshabilitado por defecto (preparado para prod). `app.security.enabled` = `false` por defecto.

### 3.2 Identity Service / "Auth Service" (`identity-service`)
Spring Boot **4.1.1**, Java 21 target, PostgreSQL `user_database`, Flyway, OAuth2 Resource Server, integra **Auth0 Management API**.

- Puerto `8081`. Es el servicio de identidad: crea/actualiza cuentas en Auth0, persiste usuarios localmente, expone CRUD admin.
- Endpoints (`/api/users`):
  - `POST /api/users` → **provisión**. `@PreAuthorize("hasRole('ADMIN') or hasAuthority('SCOPE_write:users')")`. Cuerpo `CreateUserRequest {email, rol, conjuntoId}` → 201 Created.
  - `GET|PUT|PATCH|DELETE /api/users/{userId}` — rol ADMIN, siempre acotado al `conjuntoId` del actor tomado del **claim JWT** (patrón `UserController.actorConjunto`, líneas 105-111; sin claim → 403).
  - `GET /api/users?rol=...`.
- **Validación de entrada** (`CreateUserRequest.java:16-25`): `email` → `@NotBlank` + `@Email`; `rol` y `conjuntoId` → `@NotNull`. Si fallan → `MethodArgumentNotValidException` → **400** (`GlobalExceptionHandler.java:34-40`).
- **Provisión idempotente** (`UserService.provision:79-103`): si el email ya existe localmente → devuelve el existente; en Auth0 busca por email antes de crear; carreras (`AUTH0_DUPLICATE_CODE`, `DataIntegrityViolationException`) → 409 → recupera devolviendo el ganador.
- Persistencia local: `users` con `UNIQUE(email)`, `UNIQUE(user_id)` (FK lógica a Auth0). No almacena contraseñas (en Auth0 la de creación es temporal: `Auth0Client`).
- Claims personalizados (namespace): `https://urbanguard.com/rol`, `https://urbanguard.com/conjunto_id` (escritos por Auth Service en `app_metadata`). Ver `Claims.java`, `ClaimsProperties`, `SecurityConfig`.
- `GlobalExceptionHandler` (74 líneas): `MethodArgumentNotValid`→400, `HttpMessageNotReadable`→400, `DataIntegrityViolation`→409, `AccessDenied`/`InsufficientAuthentication`→403, genérico→500; nunca expone internos de Auth0/stack traces.
- Config por env vars: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `AUTH0_DOMAIN`, `AUTH0_CLIENT_ID`, `AUTH0_CLIENT_SECRET`, `JWT_ISSUER_URI`, `JWT_AUDIENCE`. Perfiles base/dev/prod/test.
- Tests: **31 verdes** (`DataJpaTest`, `AutoConfigureMockMvc`, `SecurityTestConfig` con JWKSource, surefire incluye `**/*IT.java`). WARNs Hibernate 23505 (tests de unicidad) y warnings Mockito/JDK23: intencionales, no bloqueantes.

### 3.3 Community Service (`community-service`) — VACÍO
- Contenido: `CommunityServiceApplication.java`, test de arranque, `application.yaml` (**solo** `spring.application.name: community-service`), `pom.xml`.
- **No hay** clientes HTTP (RestClient/WebClient/Feign/RestTemplate), entidades, endpoints ni contratos. Sin historial relevante en `git log`.
- Ruta gateway ya configurada: `/api/community/**` → `http://localhost:8082`.

## 4. Stack y versiones

| Componente | Versión | Notas |
|---|---|---|
| Java | 21 (target) | build requiere JDK 23 (ver 5) |
| Spring Boot | Gateway 3.4.3 / identity+community 4.1.1 | Boot 4 movió paquetes de tests (`org.springframework.boot.data.jpa.test...`) |
| Spring Cloud | 2024.0.0 (gateway) | |
| PostgreSQL | local | db-per-service: `user_database` |
| Flyway | identity-service | `validate`, `baseline-on-migrate` |
| Auth0 | Management API v2 | consumido solo por identity-service |
| Redis | gateway rate limiting | `docker-compose up -d redis` |
| Eureka | opcional/prod | deshabilitado en dev |

## 5. Construir / correr (hechos de entorno)

- **`JAVA_HOME` debe apuntar a `C:\Program Files\Java\jdk-23`**; con el JDK 20 del sistema falla la compilación de `release 21`.
- identity: `./mvnw clean test` → BUILD SUCCESS (31 tests). Correr con `./mvnw spring-boot:run` y env vars de DB/Auth0 por perfil.
- Gateway: requiere Redis para rate limiting.
- Maven Wrapper 3.9.16.

## 6. Modelo de seguridad / identidad existente (hechos)

- Gateway valida el JWT en cada request entrante; los servicios destino re-validan (`@PreAuthorize`/resource server).
- El `conjuntoId` del actor se lee del claim JWT, nunca de inputs del cliente.
- Auth Service es el único que crea/edita cuentas en Auth0; escribe rol y conjunto en `app_metadata`.
- Credenciales de usuarios finales viven en Auth0; el backend nunca las ve.

## 7. Problemas / gaps conocidos (hechos, sin propuesta)

- **P1 — Flujo Community→Auth propenso a 400:** en el diseño previsto, tras aprobar una `SolicitudVinculacion`, Community llamará `POST /api/users`. `CreateUserRequest` exige `email` no nulo y con formato (`@NotBlank`/`@Email`, líneas 16-25); sin eso, Auth responde **400** (`GlobalExceptionHandler:34-40`) **antes** de llegar a Auth0. Un `email` inválido (persona censal sin correo o typo) alcanza ese 400.
- **P2 — El problema es de diseño, no de código:** community-service está vacío; no existe llamada real que corregir. La decisión (si acotar, omitir, o rediseñar el flujo) recae en quien implemente community-service.
- **P3 — Sin contrato versionado:** no hay OpenAPI/ARCHITECTURE.md/contrato que documente request/response y semántica de códigos de provisión; vive implícito en DTOs + `GlobalExceptionHandler`.
- **P4 — Community sin capa censal:** no hay Persona/SolicitudVinculacion/conjunto implementados; no hay uso del `conjuntoId` del JWT en community.
- **P5 — Sin integración de datos entre services:** la pregunta "¿la persona tiene correo?" vive (en el futuro) en el censo de Community; la pregunta "¿existe la cuenta?" vive en Auth Service (Auth0 + DB). Ningún servicio tiene la vista del otro (db-per-service).

## 8. Datos contextuales útiles para decidir

- `POST /api/users` solo acepta `ADMIN` o scope `SCOPE_write:users` (M2M) — un servicio interno puede invocarlo con credenciales M2M.
- La provisión es **idempotente del lado receptor**: llamadas duplicadas/reenvíos devuelven el usuario existente (200/201 o 409 recuperado).
- El Gateway añade en cada request cabeceras `X-Gateway-Source`/`X-Gateway-Version`; los filtros de correlation ID existen en gateway e identity (logging MDC `correlationId`).
- Los claims `rol`/`conjunto_id` del JWT son legibles por cualquier consumidor del token (los escribe Auth Service en `app_metadata`).

## 9. Referencias externas (opcionales, contexto)

- Fowler — Microservices: https://martinfowler.com/articles/microservices.html
- Fowler — Microservice Trade-Offs: https://martinfowler.com/articles/microservice-trade-offs.html
- ScaleMind — Data ownership & cross-service query strategies: https://scalemind.dev/java/microservices/architecture/microservices-data-ownership-query-models-part-1/
- NILUS — Cross-Service Validation in Microservices: https://www.nilus.be/blog/cross-service_validation_in_microservices_architecture/
- Auth0 — RBAC / custom claims: https://auth0.com/docs/customize/extensions/authorization-extension/use-rules-with-the-authorization-extension