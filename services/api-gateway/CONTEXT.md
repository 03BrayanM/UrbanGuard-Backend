# api-gateway

> Contexto técnico por inspección estática del código, verificado el 2026-09-27. No se modificó
> ningún archivo del proyecto. Base analizada: rama `crear_vigilante`, commit `c7196b9`.
> Cada afirmación cita `archivo:línea`. Lo no comprobable está marcado como **No determinado** /
> **No existe**. Describe el estado actual; no prescribe cambios.
>
> Documentos hermanos: `services/identity-service/CONTEXT.md`, `services/community-service/CONTEXT.md`,
> `README.md` de este servicio (286 líneas, en español y **parcialmente desalineado** del código: §11).

---

## 1. Propósito

Único punto de entrada HTTP del backend UrbanGuard. No contiene lógica de negocio: enruta peticiones
a `identity-service` y `community-service` y aplica, de forma transversal, **autenticación JWT**,
**rate limiting distribuido**, **circuit breaker con fallback**, **retry**, **CORS**, **correlation
ID**, **timeouts** y **observabilidad** (`README.md:5`, `pom.xml:26-84`).

Funcionalidades: 5 rutas declaradas hacia 2 destinos (§5), 2 endpoints de fallback propios,
exposición de Actuator y métricas Prometheus.

**No es responsabilidad de este servicio** (verificable en el código):

- **Autenticación de usuarios / emisión de tokens**: no hay `Authorization Server`, ni
  `spring-boot-starter-oauth2-client`, ni controller de login. El `issuer-uri` apunta a Auth0 y solo
  se valida el token (`application.yaml:26-31`).
- **Autorización de negocio**: no hay `@PreAuthorize`, ni claims → authorities, ni consulta de roles.
  Valida *autenticación* (¿quién eres?); la *autorización* (¿puedes hacer esto?) es de los
  microservicios (`README.md:155`).
- **Lógica de dominio, persistencia, base de datos**: no hay `repository/`, `entity/`, `service/`,
  `dto/`, `mapper/`, `exception/` ni driver JDBC. No toca PostgreSQL.
- **Descubrimiento de servicios**: no hay Eureka/Consul ni `spring-cloud-starter-loadbalancer`. Los
  destinos se resuelven por variables de entorno o DNS de Compose (`application.yaml:77,116`).
- **Mensajería**: no hay AMQP/Kafka ni ningún broker.

---

## 2. Información general

| Elemento | Valor | Fuente |
|---|---|---|
| Lenguaje | Java **21** | `pom.xml:20` |
| Framework | Spring Boot **3.4.3** (`spring-boot-starter-parent`) | `pom.xml:6-11` |
| Build tool | Maven, wrapper **3.9.16** (`only-script`) | `.mvn/wrapper/maven-wrapper.properties:1-3` |
| Coordenadas | `co.edu.unicauca:api-gateway:0.0.1-SNAPSHOT` | `pom.xml:13-15` |
| Spring Cloud | BOM **2024.0.0** ("Moorgate"), importado en `dependencyManagement` | `pom.xml:21,101-111` |
| Tipo de aplicación | **Reactiva** (WebFlux + Reactor Netty). Sin Tomcat/servlet | `pom.xml:26-36` |
| Base de datos | **Ninguna** | — |
| ORM | **Ninguno** | — |
| Redis | `spring-boot-starter-data-redis-reactive`, solo para el token bucket del rate limiter | `pom.xml:57-60` |
| API | REST/JSON como **proxy inverso**; el 100 % del contrato de negocio vive en los microservicios | `application.yaml:71-218` |
| Mensajería | **Ninguna** | — |
| Autenticación | OAuth2 **Resource Server** (JWT) validado localmente contra el JWKS del issuer | `pom.xml:43-51`, `SecurityConfig.java:49` |
| Puerto | **8080** (`${SERVER_PORT:8080}`; el perfil `dev` lo fija otra vez) | `application.yaml:1-2`, `application-dev.yaml:6-7` |
| Sesión | Stateless: `NoOpServerSecurityContextRepository`, sin login/formulario/basic, CSRF off | `SecurityConfig.java:38-42` |
| Resiliencia | Resilience4j 2.2.0 (circuit breaker + time limiter) vía `spring-cloud-starter-circuitbreaker-reactor-resilience4j` 3.2.0 | `pom.xml:67-70`, `application.yaml:224-257` |
| Observabilidad | Actuator + `micrometer-registry-prometheus` 1.14.4; `health, info, metrics, prometheus, gateway, circuitbreakers` | `pom.xml:77-84`, `application.yaml:262-275` |
| Logging | SLF4J/Logback, sin `logback.xml`; niveles por paquete | `application.yaml:280-285` |
| Swagger / OpenAPI | **No existe** (ni dependencia, ni configuración) | — |
| Calidad | **Sin** JaCoCo, Checkstyle, Spotless, PMD ni Lombok | `pom.xml:113-120` |
| SonarCloud | No se reporta este servicio (la CI no lo invoca, a diferencia de los otros dos) | `.github/workflows/api-gateway-ci.yml` |

**Versiones realmente resueltas** (leídas de `target/api-gateway-0.0.1-SNAPSHOT.jar` → `BOOT-INF/lib`):
Spring Framework 6.2.3 · Spring Security 6.4.3 · spring-cloud-gateway-server **4.2.0** ·
spring-cloud-commons 4.2.0 · Resilience4j 2.2.0 · Micrometer 1.14.4 · Reactor Netty 1.2.3 ·
nimbus-jose-jwt 9.37.3 · spring-data-redis 3.4.3.

**Discrepancia de versión con el resto del monorepo:** los otros dos servicios usan Spring Boot
**4.1.1**; el gateway sigue en **3.4.3**. No comparten BOM ni convenciones de arranque.

---

## 3. Arquitectura

### 3.1 Piezas y capas

No hay arquitectura por capas clásica (nada de `controller → service → repository`). El servicio es
un **pipeline de filtros reactivos** con 6 clases de código propio. Lo que la documentación y el
propio código llaman "capas" son, en realidad, tres Mechanisms independientes:

| Pieza | Tipo | Responsabilidad |
|---|---|---|
| `ApiGatewayApplication` | entrypoint | `@SpringBootApplication`, sin más lógica | 
| `filter/CorrelationIdWebFilter` | `WebFilter` `HIGHEST_PRECEDENCE` | Toma o genera `X-Correlation-ID`, lo propaga a downstream y lo devuelve en la respuesta, **también en 404** |
| `filter/RequestLoggingWebFilter` | `WebFilter` `HIGHEST_PRECEDENCE + 1` | Log `method path status latencyMs` por petición, en pre y post. Nunca cuerpos, tokens ni cabeceras sensibles |
| `config/SecurityConfig` | `@Configuration` reactiva | `CorsWebFilter` + `SecurityWebFilterChain` (Resource Server JWT) |
| `config/RateLimiterConfig` | `@Configuration` | Bean `KeyResolver` `userKeyResolver`, invocado por SpEL desde el YAML de rutas |
| `controller/FallbackController` | `@RestController` | 2 endpoints `503` para los fallbacks del circuit breaker |

Los **filtros de ruta** (`RequestRateLimiter`, `CircuitBreaker`, `Retry`, `AddRequestHeader`,
`AddResponseHeader`) **no son código Java**: se declaran en `application.yaml:71-218` y los
instancia Spring Cloud Gateway.

`/actuator/**` lo aporta el starter de Actuator, no el código propio.

### 3.2 Flujo de una petición

```text
Cliente
  │  Netty (reactor-netty 1.2.3)
  ├─ CorrelationIdWebFilter      (HIGHEST_PRECEDENCE)   → X-Correlation-ID en request y response
  ├─ RequestLoggingWebFilter    (HIGHEST_PRECEDENCE+1) → log REQUEST
  ├─ CorsWebFilter              (SecurityConfig:28-33) → corta aquí el preflight OPTIONS
  ├─ SecurityWebFilterChain     (SecurityConfig:35-51)
  │    ├─ JwtAuthenticationFilter → valida firma (JWKS), exp, iss, aud
  │    └─ authorizeExchange      → /actuator/health/** y preflight: permitAll; resto: authenticated
  ├─ RoutePredicateHandlerMapping → selecciona UNA de las 5 rutas (§5); si ninguna, 404
  ├─ AddRequestHeader  X-Gateway-Source: UrbanGuard-Gateway
  ├─ AddResponseHeader X-Gateway-Version: 1.0.0
  ├─ RequestRateLimiter  → Redis Lua, 10 tok/s, burst 20, clave = Principal
  ├─ CircuitBreaker      → identityServiceCB | communityServiceCB
  ├─ Retry               → solo GET, 3 reintentos con backoff 100ms→1000ms
  ├─ NettyRoutingFilter  → HTTP al microservicio (path y método sin transformar)
  │     └─ si el circuito está abierto: forward:/fallback/identity | /fallback/community → 503
  └─ RequestLoggingWebFilter (post) → log RESPONSE + latencia
```

Puntos que condicionan el resto del diseño:

- **El gateway es transparente en el path**: no hay `StripPrefix`, `RewritePath` ni
  `PreserveHostHeader`; `/api/users/me` llega a identity como `/api/users/me`
  (verificado por `ApiGatewayApplicationTests.java:153`).
- **Los filtros se ejecutan en el orden declarado**, de fuera hacia dentro: por eso `Retry` queda
  **dentro** del `CircuitBreaker`. Consecuencia: una llamada lógica al circuito puede generar hasta
  4 intentos hacia downstream (`retries: 3`) y el breaker evalúa el resultado final de esa cadena.
- `spring.cloud.gateway.x-forwarded.enabled` no se configura: el default del framework (**activo**)
  hace que downstream reciba `X-Forwarded-For/Proto/Host`.
- El correlation ID se añade a la response con `getHeaders().add(...)` **antes** de invocar la
  cadena (`CorrelationIdWebFilter.java:46`), y por eso aparece también en respuestas de error y 404
  (`ApiGatewayApplicationTests.java:268-276`).

### 3.3 Patrones

1. **API Gateway / reverse proxy declarativo.** Cero lógica de negocio; el YAML de rutas es el
   "contrato" del sistema.
2. **Allow-list explícita de rutas.** No hay ruta comodín: todo lo no declarado devuelve 404
   (probado en `ApiGatewayApplicationTests.java:242-266`). Los endpoints internos S2S de los
   microservicios (`/api/users/{id}/rol`, `/api/users/internal/**`, `/api/auth0/organizations/**`)
   quedan **inalcanzables** por el gateway (comentario en `application.yaml:79-80`).
3. **Defense in depth de la seguridad**: el gateway valida el JWT, pero los microservicios también
   lo validan por su cuenta (`identity-service/CONTEXT.md`, patrón "Zero Trust distribuido").
4. **Token bucket distribuido** en Redis en vez de contador en memoria: con varias réplicas del
   gateway un contador local sería inconsistente (`README.md:167`).
5. **Retry restringido a idempotentes**: nunca `POST/PUT/PATCH` automáticos
   (`application.yaml:105`, `README.md:182`).
6. **Fail-fast de configuración en `prod`**: `JWT_ISSUER_URI` y `CORS_ORIGINS` se declaran sin
   default en `application-prod.yaml:17,27`, de modo que el arranque falla si no llegan por entorno.
7. **CORS centralizado**: los microservicios no configuran CORS.

### 3.4 Convenciones de código

- Comentarios y Javadoc en **español**, muy densos, con referencias a "FASE 1…11"
  (`pom.xml:26-96`, `application.yaml:11-285`, `Dockerfile:2-5`).
- Nombres de clase en inglés; el bean de Spring es `api_gateway` (subrayado) mientras el
  artefacto es `api-gateway` (guion) y la variable de entorno `SPRING_APPLICATION_NAME` no se usa.
- **Tabs** en los 6 archivos Java de `main` y en el test; los YAML usan espacios.
- Sin formatter, linter ni plugin de calidad: al editar, copiar el estilo del archivo destino.

---

## 4. Estructura del proyecto

```text
api-gateway/
├── pom.xml                        # Boot 3.4.3 · Java 21 · BOM Spring Cloud 2024.0.0
├── Dockerfile                     # maven:3.9-eclipse-temurin-21 → temurin:21-jre-alpine, user spring
├── docker-compose.yml             # SOLO gateway + redis (stack parcial, perfil dev)
├── .dockerignore                  # excluye target/ .git/ .idea/ .mvn/ *.iml README.md docker-compose.yml
├── .gitattributes, .gitignore
├── mvnw, mvnw.cmd, .mvn/wrapper/  # Maven wrapper 3.9.16
├── README.md                      # 286 líneas; describe 3 de las 5 rutas (§11)
├── k8s/                           # namespace urbanguard (NO lo usa la CI, §10)
│   ├── gateway-deployment.yaml    # Deployment 3 réplicas, probes liveness/readiness, 512Mi-1Gi
│   ├── gateway-service.yaml       # Service ClusterIP :8080
│   ├── gateway-configmap.yaml     # CORS/JWT/Redis/URIs de producción
│   ├── gateway-secret.yaml        # Opaque: REDIS_PASSWORD = "change-me-in-production" (placeholder)
│   └── gateway-hpa.yaml           # HPA 3-10 réplicas, CPU 70 %
└── src/
    ├── main/java/co/edu/unicauca/api_gateway/
    │   ├── ApiGatewayApplication.java      # @SpringBootApplication
    │   ├── config/SecurityConfig.java      # CorsWebFilter + SecurityWebFilterChain
    │   ├── config/RateLimiterConfig.java   # @Bean KeyResolver userKeyResolver
    │   ├── controller/FallbackController.java  # /fallback/identity (GET) · /fallback/community (GET,POST)
    │   └── filter/CorrelationIdWebFilter.java  # HIGHEST_PRECEDENCE
    │   └── filter/RequestLoggingWebFilter.java # HIGHEST_PRECEDENCE + 1
    ├── main/resources/
    │   ├── application.yaml         # 285 líneas: TODA la configuración efectiva
    │   ├── application-dev.yaml     # puerto, Redis local, logs DEBUG, health de Redis off
    │   └── application-prod.yaml    # Redis con password, JWT sin default, CORS sin default, logs WARN
    ├── test/java/co/edu/unicauca/api_gateway/
    │   └── ApiGatewayApplicationTests.java  # 363 líneas, 12 @Test, todo el servicio en 1 clase
    └── test/resources/application-test.yaml  # solo management.health.redis.enabled=false
```

**Volumen de código**: 6 clases de producción (250 líneas en total) y 1 clase de test. El
comportamiento del servicio está ~90 % en `application.yaml`.

---

## 5. API

### 5.1 Endpoints propios del gateway

Todos requieren JWT salvo `/actuator/health` y sus subrutas (`SecurityConfig.java:44-48`).

| Método | Ruta | Origen | Respuesta |
|---|---|---|---|
| `GET`,`POST` | `/fallback/identity` | `forward:` del `CircuitBreaker` `identityServiceCB` | `503` `{timestamp, status, error, message}` |
| `GET`,`POST` | `/fallback/community` | `forward:` del `CircuitBreaker` `communityServiceCB` | `503` idem |

Fuente: `FallbackController.java:20-42`. No exponen stack traces ni nombres de clase; el `message`
es texto fijo en español. Los 403/401 los produce Spring Security, **no** este controller.

### 5.2 Rutas reenviadas (las 6 reales, verificadas por binding del YAML)

| # | Route ID | Predicados | Destino | Filtros |
|---|---|---|---|---|
| 0 | `identity-service-password-change` | `Path=/api/users/me/password-change` + `Method=POST` | `${IDENTITY_SERVICE_URI:http://localhost:8081}` | `AddRequestHeader`, `AddResponseHeader`, `RequestRateLimiter(1/min, burst 180, requested 60)`, `CircuitBreaker identityServiceCB` — **sin `Retry`** |
| 1 | `identity-service` | `Path=/api/users`, `/api/users/me`, `/api/users/{userId}` (sin restricción de método) | `${IDENTITY_SERVICE_URI:http://localhost:8081}` | `AddRequestHeader`, `AddResponseHeader`, `RequestRateLimiter`, `CircuitBreaker identityServiceCB`, `Retry(GET)` |
| 2 | `community-service` | `Path=/api/activations/verification-requests`, `/api/activations/verifications`, `/api/complexes`, `/api/complexes/{complexId}/join-codes` + `Method=POST` | `${COMMUNITY_SERVICE_URI:http://localhost:8082}` | ídem con `communityServiceCB` |
| 3 | `community-service-complex-listing` | `Path=/api/complexes` (exacto) + `Method=GET` | idem | ídem con `Retry` |
| 4 | `community-service-link-code` | `Path=/api/community/conjuntos/codigo/{codigo}` + `Method=GET` | idem | `AddRequestHeader`, `AddResponseHeader`, `RequestRateLimiter`, `CircuitBreaker` — **sin `Retry`** |
| 5 | `community-service-linking` | `Path=/api/community/solicitudes-vinculacion/**`, `/api/community/me` (sin restricción de método) | idem | ídem que #4, **sin `Retry`** |

Fuente: `application.yaml:76-218` (verificado además por binding real del YAML con
`GlobalCorsProperties` y `spring.cloud.gateway.routes`).

Notas de contrato:

- El gateway **no** enruta `/api/auth0/organizations`, `/api/users/internal/{publicId}` ni
  `/api/users/{userId}/rol` (endpoints S2S de identity). No es un descuido: hay un comentario que lo
  justifica (`application.yaml:79-80`).
- Cualquier otra ruta → **404**, incluso con JWT válido
  (`ApiGatewayApplicationTests.java:242-266`).
- `POST /api/complexes` y `GET /api/complexes` son **rutas distintas** (listas 1 y 2) porque la
  primera acepta cualquier método y la segunda solo `GET`.
- Los 3 `Retry` declarados en las rutas 0, 1 y 2 solo afectan a métodos `GET`: en la ruta 1 son
  inertes (exige `Method=POST`) y en la ruta 0 únicamente se aplican a `GET /api/users/me` y
  `GET /api/users/{userId}`. Las rutas 3 y 4 no declaran `Retry` (ver §12).
- No hay versionado de API ni prefijo global más allá de `/api/...`.
- El gateway no reescribe cuerpos ni añade `X-User-Id`/`X-User-Roles` (§12).

### 5.3 Actuator

Expuestos `health, info, metrics, prometheus, gateway, circuitbreakers` (`application.yaml:266`).
`health` con `show-details: never` y `show-components: never` (`application.yaml:267-270`): la
respuesta es `{"status":"UP"}` sin componentes. `management.endpoint.gateway.enabled: true`
(`application.yaml:271-272`).

Contraseña: los probes de k8s usan `/actuator/health/liveness` y `/actuator/health/readiness`
(`k8s/gateway-deployment.yaml:43-58`), que **no** están en el `permitAll` de
`SecurityConfig.java:44` (solo `/actuator/health` y `/actuator/health/**`; el comodín sí cubre las
subrutas, luego funcionan).

---

## 6. Configuración

### 6.1 Variables de entorno

| Variable | Default base (`application.yaml`) | Default `prod` | Destino |
|---|---|---|---|
| `SERVER_PORT` | `8080` | heredado | `server.port` |
| `REDIS_HOST` | `localhost` | `redis` | host de Redis |
| `REDIS_PORT` | `6379` | `6379` | puerto de Redis |
| `REDIS_PASSWORD` | **no declarada** | `${REDIS_PASSWORD:}` (vacío) | solo en `prod` |
| `JWT_ISSUER_URI` | `https://dev-5fpoxdyk0iffzgs3.us.auth0.com/` | **sin default** (fail fast) | `issuer-uri` del Resource Server |
| `JWT_AUDIENCE` | `https://urbanguard.com` | heredado (sigue leyendo la env) | lista `audiences` |
| `CORS_ORIGINS` | `http://localhost:3000` | **sin default** (fail fast) | `allowed-origins` de `[/**]` |
| `IDENTITY_SERVICE_URI` | `http://localhost:8081` | heredado | `uri` de la ruta 0 |
| `COMMUNITY_SERVICE_URI` | `http://localhost:8082` | heredado | `uri` de las rutas 1-4 |
| `SPRING_PROFILES_ACTIVE` | — | — | perfil; `dev` en el compose del servicio, `prod` en k8s y en la CI |
| `SPRING_CONFIG_IMPORT` | — | — | en Compose raíz sustituye el import por `optional:configtree:/run/secrets/` |

`application.yaml:7-8` carga además `optional:file:../../.env[.properties]`, es decir el `.env` de
la **raíz del monorepo** (relativo al directorio de trabajo `services/api-gateway/`). Es
`optional:`: si no existe, el arranque continúa con los defaults.

Composición en el `docker-compose.yml` de la raíz: `api-gateway` recibe
`SPRING_CONFIG_IMPORT=optional:configtree:/run/secrets/`, `SERVER_PORT`, `REDIS_HOST/PORT`,
`IDENTITY_SERVICE_URI`, `COMMUNITY_SERVICE_URI`, `JWT_ISSUER_URI`, `JWT_AUDIENCE`, `CORS_ORIGINS`, y
depende de `redis`, `identity-service` y `community-service` con `condition: service_healthy`
(`docker-compose.yml:125-154`).

**Las URIs de las rutas no se redefinen en `application-prod.yaml`**: en producción el destino
depende íntegramente de `IDENTITY_SERVICE_URI` / `COMMUNITY_SERVICE_URI` (las aporta Compose y
`k8s/gateway-deployment.yaml:32-35`). Si se arranca con `--spring.profiles.active=prod` sin esas
variables, el gateway apunta a `localhost:8081/8082`.

### 6.2 Perfiles

| Perfil | Efecto (fichero:línea) |
|---|---|
| (por defecto) | Base: rutas, CORS, Redis local, JWT con defaults de dev, logs `DEBUG` de gateway y `RoutePredicateHandlerMapping: TRACE` |
| `dev` | Puerto 8080 explícito, Redis `localhost`, `management.health.redis.enabled: false`, `org.springframework.security: DEBUG` (`application-dev.yaml`) |
| `prod` | Redis `redis:6379` con `password`, `JWT_ISSUER_URI` y `CORS_ORIGINS` **sin default**, timeouts repetidos, actuator repetido, logs `INFO`/`WARN` (`application-prod.yaml`) |
| `test` | Solo `management.health.redis.enabled: false`; conserva rutas y seguridad reales (`src/test/resources/application-test.yaml`) |

Sobre la herencia base↔perfil, comprobado por binding real: la entrada `[/**]` de
`globalcors.cors-configurations` **se redefine** en `prod` con un solo campo
(`application-prod.yaml:24-27`) y **el binder de Spring Boot hace merge profundo**: en `prod`
con `CORS_ORIGINS=https://app.urbanguard.com` el resultado es

```text
allowedOrigins=[https://app.urbanguard.com]   allowedMethods=[GET, POST, PUT, DELETE, OPTIONS]
allowedHeaders=[Authorization, Content-Type, X-Correlation-ID, X-User-Id, X-User-Roles]
allowCredentials=false   maxAge=3600
```

Es decir, **`prod` no pierde métodos, cabeceras, credenciales ni `max-age` de la base**.

### 6.3 CORS

Centralizado con `globalcors` sobre el patrón `[/**]` (`application.yaml:48-65`) y materializado
como `CorsWebFilter` propio a partir de `GlobalCorsProperties` (`SecurityConfig.java:28-33`).

- Orígenes: lista única (`CORS_ORIGINS`), **no** comodín.
- Métodos: `GET, POST, PUT, DELETE, OPTIONS` — **`PATCH` no está** (relevante: community-service
  expone dos `PATCH` alcanzables por la ruta 4; §12).
- Cabeceras permitidas: `Authorization`, `Content-Type`, `X-Correlation-ID`, `X-User-Id`,
  `X-User-Roles`.
- `allow-credentials: false` (cambiado a `false` en el commit `d7e7448`) y `max-age: 3600`.
- El preflight `OPTIONS` se atiende **sin** Bearer (matcher propio en `SecurityConfig.java:45-47`),
  pero cualquier petición real sigue exigiendo JWT (`ApiGatewayApplicationTests.java:201-217`).

### 6.4 Rate limiting

`RequestRateLimiter` en las 5 rutas, token bucket en Redis
(`application.yaml:87-92,125-129,160-165,191-196,209-214`):

| Parámetro | Valor |
|---|---|
| `redis-rate-limiter.replenishRate` | 10 tokens/s |
| `redis-rate-limiter.burstCapacity` | 20 |
| `redis-rate-limiter.requestedTokens` | 1 |
| `key-resolver` | `#{@userKeyResolver}` (SpEL) |

`userKeyResolver` (`RateLimiterConfig.java:19-28`) usa el nombre del `Principal` de Spring Security
y, si no hay, cae a la IP remota o `"anonymous"`. Como el filtro de seguridad corre **antes** que
los filtros de ruta, en la práctica la clave es siempre el `sub` del JWT. Rechazo → **429**.

### 6.5 Resiliencia y timeouts

| Parámetro | Valor | Fuente |
|---|---|---|
| `connect-timeout` | `2000` (**milisegundos**: el tipo es `Integer`, no `Duration`, en gateway 4.2.0) | `application.yaml:41` |
| `response-timeout` | `5s` | `application.yaml:42` |
| `sliding-window-type` / `size` | `COUNT_BASED` / 10 | `application.yaml:228-229,235-236` |
| `minimum-number-of-calls` | 5 | `application.yaml:230,237` |
| `failure-rate-threshold` | 50 % | `application.yaml:231,238` |
| `wait-duration-in-open-state` | 10 s | `application.yaml:232,239` |
| `permitted-number-of-calls-in-half-open-state` | 3 | `application.yaml:233,240` |
| `timelimiter.timeout-duration` | 5 s (ambos), `cancel-running-future: true` | `application.yaml:250-257` |

El TimeLimiter existe para que el default de 1 s de Resilience4j no cancele peticiones sanas pero
lentas ni dispare el breaker por debajo del `response-timeout`; el comentario
`application.yaml:242-249` lo explica. Hay **dos instancias** nombradas
(`identityServiceCB`, `communityServiceCB`) y **las cuatro rutas de community comparten la misma
`communityServiceCB`**: el breaker es por destino, no por ruta.

`Retry` (rutas 0, 1 y 2): 3 reintentos sobre `BAD_GATEWAY`, `SERVICE_UNAVAILABLE`, `GATEWAY_TIMEOUT`,
solo `GET`, `firstBackoff 100ms`, `maxBackoff 1000ms`, `factor 2`, `basedOnPreviousValue: true`.

### 6.6 Logging

`application.yaml:280-285` fija `DEBUG` para `co.edu.unicauca.api_gateway` y
`org.springframework.cloud.gateway` (con `RoutePredicateHandlerMapping: TRACE`) e `INFO` para
Spring Security; `prod` los baja a `INFO`/`WARN`/`WARN`. **No hay patrón de log configurado**, así
que se usa el de Spring Boot y **el correlation ID no va en el MDC** (a diferencia de
identity-service): el `RequestLoggingWebFilter` lo imprime como primer campo del mensaje
(`RequestLoggingWebFilter.java:40,49`).

---

## 7. Seguridad

Único archivo: `SecurityConfig.java` (52 líneas). Cadena reactiva
(`@EnableWebFluxSecurity`, `ServerHttpSecurity`):

| Ajuste | Valor | Línea |
|---|---|---|
| `csrf` | deshabilitado | 38 |
| `httpBasic` / `formLogin` / `logout` | deshabilitados | 39-41 |
| `securityContextRepository` | `NoOpServerSecurityContextRepository` (stateless) | 42 |
| `permitAll` | `/actuator/health`, `/actuator/health/**` | 44 |
| `permitAll` | preflight CORS (`CorsUtils.isPreFlightRequest`) | 45-47 |
| resto | `anyExchange().authenticated()` | 48 |
| Resource Server | `oauth2ResourceServer().jwt(Customizer.withDefaults())` | 49 |

- **Valida**: firma (JWKS del `issuer-uri`), expiración, `iss` y `aud`. Propiedades
  `issuer-uri` y `audiences` (`application.yaml:26-31`); `audiences` es una propiedad válida de Spring
  Boot 3.4.3 (verificado por `javap` sobre `spring-boot-autoconfigure-3.4.3.jar`).
- **No valida ni usa** scopes, roles, organizaciones ni claims de negocio. No hay
  `JwtAuthenticationConverter`, no hay `@PreAuthorize`, no hay `@EnableMethodSecurity`.
- **No emite tokens** y no tiene cliente OAuth2.
- Sin `WWW-Authenticate` custom ni handler de errores propio: los `401`/`403` son los de Spring
  Security, con cuerpo vacío o genérico (el test solo comprueba el status).
- El test comprueba explícitamente que **no** se emite `Set-Cookie`
  (`ApiGatewayApplicationTests.java:110`).
- CORS se aplica **antes** de la seguridad: un origen no permitido recibe `403` en el preflight
  (`ApiGatewayApplicationTests.java:219-227`).
- `POST /api/users/{userId}/rol` y `/api/users/internal/**` de identity son S2S: el gateway los
  bloquea (404), pero siguen accesibles **directamente** en `identity-service:8081` para quien
  conozca la red y posea `X-Internal-Key`. La protección de red no es responsabilidad de este
  servicio.

---

## 8. Integraciones

| Destino | Naturaleza | Configuración |
|---|---|---|
| `identity-service:8081` | HTTP saliente (proxy inverso) | `IDENTITY_SERVICE_URI` |
| `community-service:8082` | HTTP saliente (proxy inverso) | `COMMUNITY_SERVICE_URI` |
| Redis 7 | Estado del token bucket (scripts Lua atómicos) | `spring.data.redis.*` |
| Auth0 (issuer del `JWT_ISSUER_URI`) | Descarga del JWKS; **no** hay llamada por petición (se cachea el `JwtDecoder`) | `JWT_ISSUER_URI` |
| PostgreSQL | **Ninguna** | — |
| Cola de mensajes | **Ninguna** | — |

No hay clientes HTTP propios: no existe `RestClient`/`WebClient`/`Feign` en el código. Toda la
comunicación con los microservicios la hace el `NettyRoutingFilter` de Spring Cloud Gateway.

**Downstream transparente**: el `Authorization: Bearer` del cliente **se reenvía tal cual** al
microservicio, que lo revalida por su cuenta
(`ApiGatewayApplicationTests.java:99-154`). El gateway no inyecta identidad ni contexto de
seguridad: `X-Gateway-Source: UrbanGuard-Gateway` y `X-Gateway-Version: 1.0.0` son los únicos
headers añadidos.

Dependencias de los otros servicios: **0** (no hay `dependencyManagement` compartido ni
dependencias entre servicios; el `docker-compose.yml` del servicio es autónomo y su `pom.xml` no
declara los otros módulos).

---

## 9. Pruebas

**Una sola clase**: `ApiGatewayApplicationTests` (363 líneas, **12 métodos `@Test`**, última
ejecución registrada en `target/surefire-reports`: *Tests run: 12, Failures: 0, Errors: 0,
Skipped: 0*, 7,86 s, 2026-09-19). Sin Testcontainers, sin Docker, sin infraestructura externa.

Estrategia (excelente para un gateway: prueba el pipeline real, no mocks del framework):

- `@SpringBootTest(webEnvironment = RANDOM_PORT)` + `@ActiveProfiles("test")` + `WebTestClient`.
- **Downstreams reales** levantados con `com.sun.net.httpserver.HttpServer` en **puertos efímeros**
  (`new InetSocketAddress("127.0.0.1", 0)`, `:300,342`), con contadores `AtomicInteger` para
  afirmar a qué servicio fue cada petición y
  capturar el `Authorization` recibido. Cubren: `/jwks` (community), 204/200/202 según ruta y un
  modo de fallo (`failCommunity` → cierra la conexión) para disparar el circuit breaker.
- **JWT reales** firmados con Nimbus (`RSAKeyGenerator` 2048, RS256) y JWKS servido por el
  downstream, de modo que se ejercita el `JwtDecoder` de producción
  (`:278-298`). Se generan tokens con issuer, audience y expiración parametrizables.
- **Redis es lo único que se mockea**: `@MockBean RedisRateLimiter` con `isAllowed → true`
  (`:71-78`). Consecuencia: **la lógica real de token bucket nunca se prueba**.
- `@DynamicPropertySource` inyecta `JWT_ISSUER_URI`, `JWT_AUDIENCE`, `jwk-set-uri` y las dos URIs de
  servicio (`:80-90`).

| Test | Qué fija |
|---|---|
| `approvedPostRoutesPreserveMethodPathAndOriginalBearer` | Los 3 POST a community: método, path, Bearer intacto, sin `Set-Cookie`, y que **no** van a identity |
| `joinCodePostPreservesExactPathAndOriginalBearer` | `POST /api/complexes/{uuid}/join-codes` con path exacto |
| `complexListingGetPreservesExactPathBearerAndDownstreamResponse` | `GET /api/complexes`: respuesta del downstream (`[]`, `application/json`) intacta |
| `existingUsersRouteStillForwardsToIdentityService` | `GET /api/users/me` → identity (202 del mock) |
| `missingAndInvalidBearerAreRejectedBeforeRouting` | Sin token, token malformado y token firmado con otra clave → 401 y **cero** llamadas downstream |
| `wrongIssuerAudienceAndExpiredBearerAreRejected` | `iss` distinto, `aud` distinto y token expirado → 401 |
| `onlyTechnicalHealthIsPublicAndDoesNotRevealDetails` | `/actuator/health` público y sin `components`; `gateway/routes`, `metrics`, `prometheus`, `info`, `/fallback/community`, `/api/auth/login` → **401** |
| `configuredCorsOriginCanPreflightComplexListingGetWithoutBearer` | Propiedades CORS efectivas (`GlobalCorsProperties` inyectado) + preflight `OPTIONS` 200 con `Access-Control-Allow-Origin` + GET real sin token → 401 |
| `unapprovedCorsOriginCannotPreflight` | Origen no permitido → 403 sin `Access-Control-Allow-Origin` |
| `communityFailureUsesComplexListingGetFallback` | Downstream caído → **503** del fallback |
| `retiredAndUnknownRoutesAreNotForwardedWithValidBearer` | 404 (y sin tocar downstream) para rutas retiradas, métodos no previstos y subpaths extra |
| `correlationIdIsReturnedForAuthenticatedUnknownRoute` | `X-Correlation-ID` del cliente vuelve en un 404 |

Cobertura y límites (ver §12): sin tests de rate limiting real, sin 429, sin CB de identity, sin
rutas 3 y 4, sin `PUT`/`DELETE /api/users/{userId}`, sin probe de k8s, sin test de que los headers
`X-Gateway-*` se añadan.

Convenciones heredadas de Boot 3.4 que conviene refrescar: `@MockBean`
(`org.springframework.boot.test.mock.mockito.MockBean`) está **deprecado** en favor de
`@MockitoBean`; el test usa además `com.sun.net.httpserver` (API del JDK, no soportada en todos los
entornos) y `WebTestClient.bindToServer()` para las peticiones que necesitan un cliente real
distinto del inyectado.

---

## 10. Despliegue

### Docker

`Dockerfile` multi-etapa: `maven:3.9-eclipse-temurin-21` (cachea dependencias con
`dependency:go-offline` copiando solo `pom.xml`, luego `clean package -DskipTests`,
`Dockerfile:6-11`) → `eclipse-temurin:21-jre-alpine` con usuario no-root `spring`, `EXPOSE 8080` y
`ENTRYPOINT java -XX:MaxRAMPercentage=75.0 -jar app.jar` (`Dockerfile:13-20`).

`docker-compose.yml` **de este servicio** es un stack parcial: solo `redis` (7-alpine,
`--appendonly yes`, volumen `redis-data`) y `gateway` (`SPRING_PROFILES_ACTIVE=dev`,
`REDIS_HOST=redis`, JWT con defaults). No incluye identity ni community: para el stack completo
está el `docker-compose.yml` de la raíz. Los defaults de Auth0 de este compose difieren de los de
la raíz (`dev-5fpoxdyk0iffzgs3` vs `your-tenant`).

### Kubernetes (`k8s/`, namespace `urbanguard`)

Deployment 3 réplicas, requests 250m/512Mi y limits 1000m/1Gi, probes HTTP sobre
`/actuator/health/liveness` y `/actuator/health/readiness`; Service ClusterIP; HPA 3-10 réplicas al
70 % de CPU; ConfigMap con `CORS_ORIGINS=https://app.urbanguard.com`,
`JWT_ISSUER_URI=https://auth.urbanguard.com`, `JWT_AUDIENCE=https://urbanguard.com`,
`REDIS_HOST=redis-cluster-service`, `REDIS_PORT=6379`; Secret con
`REDIS_PASSWORD="change-me-in-production"`.

**Ningún workflow de CI aplica estos manifiestos** y el destino real de producción es **Azure
Container Apps** (§10, CI/CD). Los manifiestos k8s parecen una vía de despliegue
alternativa/abandonada:
*No determinado* si están en uso.

### CI/CD (`.github/workflows/api-gateway-ci.yml`)

Triggers: push a `main` o `feature/*` y PR a `main`, filtrando por `services/api-gateway/**`;
`concurrency` sin cancelación. Un solo job en `ubuntu-latest`, `working-directory:
services/api-gateway`:

1. `actions/setup-java` JDK 21 Temurin con `cache: maven`.
2. **`mvn -B test`** (no `verify`; y este `pom.xml` no tiene JaCoCo).
3. Solo en push a `main`: `azure/login` (OIDC, `id-token: write`) → `az acr login --name
   urbanguardacr` → build y push de `urbanguardacr.azurecr.io/api-gateway:<sha>` y `:latest` →
   `az containerapp update --name api-gateway --resource-group urbanguard-rg`.

A diferencia de los otros dos servicios, **esta CI no ejecuta SonarCloud**.

### Comandos

```powershell
docker-compose up -d redis                                  # desde services/api-gateway
.\mvnw.cmd test                                             # no requiere Redis (RedisRateLimiter está mockeado)
$env:SPRING_PROFILES_ACTIVE = "dev"; .\mvnw.cmd spring-boot:run
docker compose up -d --build                                # stack completo, desde la RAÍZ del monorepo
```

Para arrancar en local sin Redis, el arranque es posible (el bean de Redis es perezoso) pero
**toda petición que pase por una ruta con `RequestRateLimiter` fallará**; la salud de Redis está
desactivada en `dev` y `test` (`application-dev.yaml:15-18`, `application-test.yaml:2-5`).

---

## 11. No determinado

- **Estado de los manifiestos `k8s/`**: existen y son coherentes, pero nada en el repositorio los
  aplica. La producción usa Azure Container Apps.
- **Si el Ingress de Kubernetes es real**: el `README.md:240` lo describe como *edge* L7
  coexistente con el gateway, pero **no hay ningún manifiesto de Ingress** en el repositorio.
- **OpenTelemetry / tracing distribuido**: `README.md:248` lo dibuja en la "arquitectura futura".
  **No existe** ninguna dependencia, variable ni configuración de trazado. Solo se propaga
  `X-Correlation-ID` como identificador de correlación manual.
- **Autenticación entre servicios (S2S)**: el gateway **no** valida `X-Internal-Key` ni emite
  credenciales de servicio a servicio. Los microservicios se validan entre sí directamente.
- **Propósito de los headers `X-User-Id` y `X-User-Roles`**: están permitidos en CORS
  (`application.yaml:62-63`) y el `README.md:193` los describe, pero **ningún filtro los
  inyecta**. La intención (propagar claims del JWT como cabeceras) no está implementada ni
  documentada como pendiente.
- **Límite global de peticiones**: no hay rate limiting global, solo por ruta y por usuario. No hay
  límite global por IP ni WAF.
- **Contrato de `/fallback/*`**: el community-service y el README dan por hecho un 503 consistente,
  pero **no hay tests de `/fallback/identity`** ni de la forma de la respuesta en el perfil `prod`.
- **Significado de `X-Gateway-Version: 1.0.0`**: constante literal, no derivada de la versión del
  artefacto (`0.0.1-SNAPSHOT`). No se actualiza con el build.
- **Documentación**: el `README.md` de este servicio es el único documento propio; no hay
  `docs/`, ni `ARCHITECTURE.md`, ni ADR, pese a que los comentarios citan "FASE 1…11".

---

## 12. Hechos observables en el código

Contexto para trabajar encima sin asumir correcciones. Cada punto cita su evidencia.

1. **`README.md:97-103` documenta 3 rutas; hay 5.** Faltan `community-service-link-code`
   (`GET /api/community/conjuntos/codigo/{codigo}`) y `community-service-linking`
   (`/api/community/solicitudes-vinculacion/**`, `/api/community/me`). La tabla de rutas del README
   es la referencia más usada del repo y está desfasada.
2. **`README.md:66,81` habla de `../.env`; el código usa `../../.env`**
   (`application.yaml:8`). Desde `services/api-gateway/` la ruta correcta `../../.env` sí resuelve a
   la raíz del monorepo; el texto del README induce a error.
3. **`application-prod.yaml` no redefine las URIs de ruta** (solo timeouts y actuator). Producción
   depende de `IDENTITY_SERVICE_URI`/`COMMUNITY_SERVICE_URI`; con perfil `prod` y sin esas variables
   el gateway enrutaría a `localhost`.
4. **El `Retry` de la ruta 1 es inerte y el de la ruta 0 es de alcance parcial**: ambos declaran
   `methods: GET` (`:105`, `:143`), pero la ruta 1 exige `Method=POST` (nunca enruta un `GET`) y la
   ruta 0 solo alcanza a `GET /api/users/me` y `GET /api/users/{userId}`. Las rutas 3 y 4 no
   tienen `Retry`.
5. **Los fallbacks no cubren todos los métodos de sus rutas.** `/fallback/identity` solo mapea `GET`
   (`FallbackController.java:24`) pero la ruta 0 no restringe método; `/fallback/community` mapea
   `GET` y `POST` (`:29`) pero la ruta 4 no restringe método. Con el circuito abierto, un
   `PUT`/`PATCH`/`DELETE` (p. ej. `PATCH /api/community/solicitudes-vinculacion/{id}/aprobar` o
   `DELETE /api/users/{userId}`) se reenvía con `forward:` conservando el método original y
   respondería **405**, no el 503 que el resto de métodos sí devuelven. Inferencia a partir del
   código y del comportamiento estándar de `forward:`; **no hay test que lo cubra**.
6. **`PATCH` falta en `allowed-methods` de CORS** (`application.yaml:52-57`) y community-service
   expone `PATCH /api/community/solicitudes-vinculacion/{id}/aprobar` y `…/rechazar`, alcanzables
   por la ruta 4. Un cliente web (navegador) que use esos endpoints recibiría `403` en el preflight.
   No afecta a clientes nativos (Android), que no hacen preflight.
7. **`userKeyResolver` evalúa la IP de forma ansiosa**: el `switchIfEmpty(Mono.justOrEmpty(...))`
   (`RateLimiterConfig.java:23-27`) construye el `Mono` con el ternario ya evaluado, así que
   `getRemoteAddress()/getHostAddress()` se ejecuta en **toda** petición, tenga o no principal. Si la
   `InetSocketAddress` llega sin resolver, `getAddress()` devuelve `null` y `getHostAddress()`
   lanzaría `NullPointerException`; solo se comprueba `getRemoteAddress() != null`.
8. **La rama de respaldo del `KeyResolver` es prácticamente inalcanzable**: como la seguridad corre
   antes que los filtros de ruta, el `Principal` siempre existe; `"anonymous"` no se usa en la
   configuración actual.
9. **El correlation ID no está en el MDC**: `RequestLoggingWebFilter` lo lee de la cabecera de
   petición (`:38`) e lo imprime en el mensaje, pero no hay `logging.pattern.level` ni
   `CorrelationIdFilter` que lo inyecte en el contexto MDC (a diferencia de `identity-service`).
   Además lee la petición ya mutada por el filtro anterior, por lo que el ID generado también
   aparece en los logs.
10. **`management.endpoints.web.exposure.include` está repetido en `prod`** con el mismo valor que la
    base (`application-prod.yaml:30-33`): no cambia nada. Lo mismo con los dos timeouts.
11. **`@MockBean` está deprecado en Spring Boot 3.4** y el test lo usa
    (`ApiGatewayApplicationTests.java:71-72`); los servicios hermanos ya usan `@MockitoBean`.
12. **El circuit breaker es por destino, no por ruta**: las cuatro rutas de community comparten
    `communityServiceCB`, así que la saturación de un endpoint puede abrir el circuito de los otros
    tres. `permitted-number-of-calls-in-half-open-state: 3` es el único matiz de aislamiento.
13. **El test no cubre la lógica real del rate limiter** (mock de `RedisRateLimiter`), ni un `429`, ni
    el CB de identity, ni las rutas 3 y 4, ni que se añadan `X-Gateway-Source`/`X-Gateway-Version`.
    Tampoco cubre que un fallo de Redis degrade el servicio (el `RequestRateLimiter` propagaría el
    error al cliente en lugar de aplicar el circuit breaker, por estar fuera de su alcance).
14. **El Secret de k8s contiene un placeholder en claro**
    (`k8s/gateway-secret.yaml:8`: `REDIS_PASSWORD: "change-me-in-production"`), versionado en Git.
    No es un secreto real, pero el fichero está en el repositorio.
15. **`docker-compose.yml` de este servicio y el de la raíz usan tenants de Auth0 por defecto
    distintos** (`dev-5fpoxdyk0iffzgs3.us.auth0.com` vs `your-tenant.us.auth0.com`), lo que puede
    dar a un arranque local un issuer que no corresponde al `.env` real.
