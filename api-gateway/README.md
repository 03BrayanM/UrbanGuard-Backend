# UrbanGuard API Gateway

## Descripción

API Gateway centralizado para la arquitectura de microservicios UrbanGuard. Es el **único punto de entrada** para todos los clientes y gestiona: routing, load balancing, seguridad JWT, rate limiting distribuido, resiliencia, CORS, correlation IDs y observabilidad.

## Pila Tecnológica

| Componente | Versión | Papel |
|---|---|---|
| Java | 21 (LTS) | Lenguaje de ejecución |
| Spring Boot | 3.4.3 | Runtime, auto-configuración, lifecycle |
| Spring Cloud | 2024.0.0 (Moorgate) | BOM de compatibilidad global |
| Spring Cloud Gateway | vía BOM | Enrutamiento reactivo (WebFlux + Netty) |
| Spring Cloud LoadBalancer | vía BOM | Balanceo client-side (`lb://`) |
| Spring Cloud Circuit Breaker | vía BOM | Resiliencia con Resilience4j |
| Maven | 3.9.x (wrapper) | Build y dependencias |

> **Matriz de compatibilidad:** Spring Boot 3.4.x es compatible con Spring Cloud 2024.0.x. El BOM `spring-cloud-dependencies` fija las versiones exactas de todos los artefactos para evitar incompatibilidades.

## Arquitectura General

```
                    ┌──────────────────────┐
                    │       CLIENTES       │
                    └──────────┬───────────┘
                               ▼
              ┌────────────────────────────┐
              │  API GATEWAY (Puerto 8080) │
              └──────────┬─────────────────┘
                         │
       ┌─────────────────┴─────────────────┐
       │                                   │
       ▼                                   ▼
 ┌──────────────┐                 ┌─────────────────┐
 │ identity-    │                 │ community-      │
 │ service      │                 │ service         │
 │ (:8081)      │                 │ (:8082)         │
 └──────────────┘                 └─────────────────┘
       │                                   │
       └───────────────┬───────────────────┘
                       ▼
              ┌──────────────────┐
              │  Redis (:6379)   │
              │  Rate Limiting   │
              └──────────────────┘
```

## Flujo de una Petición

```
Cliente → Netty (reactor)
  → WebFilters: CorrelationIdWebFilter, RequestLoggingWebFilter
  → Spring Security (valida JWT en todas las rutas salvo health)
  → RoutePredicateHandlerMapping (selecciona ruta)
  → Filtros de ruta: RequestRateLimiter → CircuitBreaker → Retry
  → NettyRoutingFilter (forward al microservicio)
  → Respuesta → Post-filtros → Cliente
```

## Requisitos

- **JDK 21** (verificar con `java -version`)
- **Redis 7+** para el rate limiting heredado:
  - `docker-compose up -d redis`, o
  - una instancia local en `localhost:6379`
- **JWT_ISSUER_URI** y **JWT_AUDIENCE**: se cargan desde `../.env` (o el `.env` de la raíz del repo) vía `spring.config.import`. `application.yaml` incluye valores por defecto de desarrollo, así que el Gateway arranca aunque las variables no estén definidas.

## Instalación y Ejecución

```bash
# 1. Iniciar Redis (requerido por el rate limiter)
docker-compose up -d redis

# 2. Ejecutar tests
./mvnw test

# 3. Iniciar el Gateway (perfil dev)
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

> **Importante (Windows):** ejecuta los pasos anteriores desde el directorio `api-gateway/`. La ruta `../.env` del `spring.config.import` resuelve solo si el working directory es `api-gateway/` (o la raíz del repo). Si prefieres no depender de los defaults, exporta las variables antes de iniciar en PowerShell:
>
> ```powershell
> $env:JWT_ISSUER_URI = "https://dev-5fpoxdyk0iffzgs3.us.auth0.com/"
> $env:JWT_AUDIENCE   = "https://urbanguard.com"
> .\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
> ```
>
> Error frecuente: `IllegalStateException: Error processing condition on ... jwtDecoderByIssuerUri` indica que `JWT_ISSUER_URI` no se resolvió (el `.env` no se importó por working directory incorrecto).

El Gateway escucha en `http://localhost:8080`.

> Nota sobre `JAVA_HOME`: en Windows, asegurar `JAVA_HOME=C:\Program Files\Java\jdk-21` y `%JAVA_HOME%\bin` en el PATH.

## Rutas Configuradas

| Route ID | Predicado | URI (dev) | URI (prod) |
|---|---|---|---|
| `identity-service` | `/api/users/**` | `http://localhost:8081` | `lb://identity-service` |
| `community-service` | `POST /api/activations/verification-requests`, `POST /api/activations/verifications`, `POST /api/complexes`, `POST /api/complexes/{complexId}/join-codes` | `http://localhost:8082` | `lb://community-service` |
| `community-service-complex-listing` | `GET /api/complexes` | `http://localhost:8082` | `lb://community-service` |

El Gateway conserva método, path y Bearer originales. Los destinos se configuran mediante variables de entorno; los valores `lb://` de los manifiestos heredados dependen de Eureka/LoadBalancer y requieren una revisión separada.

Las URIs se controlan con variables de entorno sin recompilar:

| Variable | Default (dev) | Producción |
|---|---|---|
| `IDENTITY_SERVICE_URI` | `http://localhost:8081` | `lb://identity-service` |
| `COMMUNITY_SERVICE_URI` | `http://localhost:8082` | `lb://community-service` |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` | IP del cluster Redis |
| `JWT_ISSUER_URI` | Obligatoria | Issuer exacto del access token Auth0 |
| `JWT_AUDIENCE` | Obligatoria | Audiencia de la API UrbanGuard; no la Management API de Auth0 |
| `CORS_ORIGINS` | `http://localhost:3000` | Dominio del frontend |
| `EUREKA_ENABLED` | `false` | `true` |

## Ejemplos de Peticiones

```bash
# Ruta a identity-service (GET)
curl -i http://localhost:8080/api/users/me -H "Authorization: Bearer <access-token>"

# Ruta a community-service (POST)
curl -X POST http://localhost:8080/api/activations/verification-requests \
  -H "Authorization: Bearer <access-token>"

# Listado autenticado de conjuntos (GET)
curl -i http://localhost:8080/api/complexes \
  -H "Authorization: Bearer <access-token>"

# Con Correlation ID explícito
curl -i http://localhost:8080/api/users/me -H "Authorization: Bearer <access-token>" -H "X-Correlation-ID: abc-123"

# Ruta no existente (404)
curl -i http://localhost:8080/api/nonexistent -H "Authorization: Bearer <access-token>"

# Health check
curl -i http://localhost:8080/actuator/health

# Rutas activas del Gateway
curl -i http://localhost:8080/actuator/gateway/routes -H "Authorization: Bearer <access-token>"

# Métricas Prometheus
curl -i http://localhost:8080/actuator/prometheus -H "Authorization: Bearer <access-token>"
```

## Seguridad (JWT)

El Gateway actúa como **OAuth2 Resource Server** en todos los perfiles:

- Valida firma, expiración, issuer y audiencia con `JWT_ISSUER_URI` y `JWT_AUDIENCE`.
- Exige un Bearer JWT válido para las APIs y endpoints técnicos salvo `/actuator/health` y sus subrutas. El preflight CORS de un origen permitido se procesa sin Bearer; las solicitudes reales, incluido `GET /api/complexes`, siguen protegidas.
- No crea sesiones de autenticación; no emite tokens ni interpreta roles residenciales.
- Los demás endpoints Actuator, fallbacks y rutas inexistentes no tienen excepción pública.

El Gateway debe validar *autenticación* (¿quién eres?). Los microservicios deben validar *autorización* de negocio (¿puedes hacer esto?).

## Rate Limiting (Token Bucket + Redis)

Cada ruta aplica `RequestRateLimiter` con:

| Parámetro | Valor | Significado |
|---|---|---|
| `replenishRate` | 10 | Tokens añadidos por segundo |
| `burstCapacity` | 20 | Capacidad máxima del bucket |
| `requestedTokens` | 1 | Costo por petición |

**¿Por qué Redis?** Con múltiples instancias del Gateway, un contador en memoria no es consistente: un cliente podría exceder el límite repartiendo sus peticiones entre instancias. Redis centraliza el estado de tokens con operaciones atómicas (scripts Lua).

## Circuit Breaker + Retry (Resilience4j)

Configurado por servicio (`identityServiceCB`, `communityServiceCB`):

| Parámetro | Valor |
|---|---|
| `sliding-window-size` | 10 |
| `minimum-number-of-calls` | 5 |
| `failure-rate-threshold` | 50% |
| `wait-duration-in-open-state` | 10s |

Al abrirse el circuito, las peticiones se redirigen a `/fallback/identity` o `/fallback/community` con un `503` consistente.

**Retry:** configurado **solo para `GET`** (idempotente) con `backoff` exponencial (`100ms → 1000ms`, factor 2). Nunca reintentar `POST`/`PUT`/`PATCH` automáticamente sin analizar idempotencia: una petición procesada cuya respuesta se perdió se duplicaría.

## Timeouts

| Tipo | Valor | Variable |
|---|---|---|
| `connect-timeout` | 2s | `spring.cloud.gateway.httpclient.connect-timeout` |
| `response-timeout` | 5s | `spring.cloud.gateway.httpclient.response-timeout` |

## CORS

Centralizado en el Gateway (`globalcors`). Orígenes permitidos controlados por `CORS_ORIGINS`. El navegador ejecuta *preflight* `OPTIONS` que el Gateway responde con los headers `Access-Control-*` correctos.

## Observabilidad

| Endpoint | Información |
|---|---|
| `/actuator/health` | Health checks (liveness/readiness) |
| `/actuator/gateway/routes` | Rutas registradas |
| `/actuator/prometheus` | Métricas en formato Prometheus |
| `/actuator/metrics` | Métricas por nombre |

Métricas clave: latency, error rate (4xx/5xx), requests rechazados por rate limiting (`429`), estado de circuit breakers.

## Testing

```bash
./mvnw test
```

El perfil `test` conserva rutas y seguridad de la configuración principal. Las pruebas usan JWT/JWKS firmados y un downstream HTTP local; sustituyen solo el acceso a Redis para no necesitar infraestructura externa. Cubren los cuatro POST, `GET /api/complexes`, la ruta de identidad, path y respuesta transparentes, preservación del Bearer, rechazos JWT, CORS, fallback, health público y métodos/rutas no expuestos.

## Docker

```bash
# Build la imagen
docker build -t urbanguard/api-gateway:dev .

# Levantar Gateway + Redis con docker-compose
docker-compose up --build
```

## Kubernetes

Manifiestos en `k8s/`:

| Manifiesto | Recurso |
|---|---|
| `gateway-deployment.yaml` | Deployment (3 réplicas, probes, recursos) |
| `gateway-service.yaml` | Service ClusterIP |
| `gateway-configmap.yaml` | ConfigMap (env vars no sensibles) |
| `gateway-secret.yaml` | Secret (Redis password) |
| `gateway-hpa.yaml` | HPA (CPU 70%, 3-10 réplicas) |

```bash
kubectl apply -f k8s/
```

**API Gateway vs. Kubernetes Ingress:** el Ingress es el *edge* L7 (SSL, host-based routing) del clúster; Spring Cloud Gateway es la capa de aplicación (JWT, rate limiting, circuit breaking). En producción coexisten: Ingress → Spring Cloud Gateway → microservicios.

## Arquitectura Futura

```
Gateway stateless (k8s Deployment, 3-10 réplicas, HPA)
  ├── Redis cluster (rate limit + estado compartido)
  ├── Eureka / Kubernetes DNS (service discovery)
  └── OpenTelemetry Collector (tracing distribuido)
```

## Estructura del Proyecto

```
api-gateway/
├── pom.xml
├── Dockerfile
├── docker-compose.yml
├── k8s/
│   ├── gateway-deployment.yaml
│   ├── gateway-service.yaml
│   ├── gateway-configmap.yaml
│   ├── gateway-secret.yaml
│   └── gateway-hpa.yaml
├── README.md
└── src/
    ├── main/
    │   ├── java/co/edu/unicauca/api_gateway/
    │   │   ├── ApiGatewayApplication.java
    │   │   ├── config/
    │   │   │   ├── SecurityConfig.java
    │   │   │   └── RateLimiterConfig.java
    │   │   ├── controller/
    │   │   │   └── FallbackController.java
    │   │   └── filter/
    │   │       ├── CorrelationIdWebFilter.java
    │   │       └── RequestLoggingWebFilter.java
    │   └── resources/
    │       ├── application.yaml
    │       ├── application-dev.yaml
    │       └── application-prod.yaml
    └── test/
        ├── java/co/edu/unicauca/api_gateway/
        │   └── ApiGatewayApplicationTests.java
        └── resources/
            └── application-test.yaml
```
