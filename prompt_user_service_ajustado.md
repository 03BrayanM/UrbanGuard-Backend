# Prompt: Construcción de User Service — UrbanGuard (ajustado a ARCHITECTURE.md)

> Este prompt fue revisado contra `ARCHITECTURE.md` y el backlog del proyecto.
> Cambios respecto a la versión original: (1) versiones tecnológicas fijadas en vez de
> "investigar desde cero", (2) mapeo explícito a HU-005/HU-006 del backlog, (3) advertencia
> sobre artifact IDs de Spring Boot inexistentes, (4) H2 explícitamente solo para tests,
> (5) nombre de base de datos alineado con los diagramas C4 ("User Database").

Quiero construir el microservicio **User Service** de UrbanGuard utilizando Java + Spring Boot.

El objetivo no es únicamente generar código funcional. Quiero aprender a construir un
microservicio backend profesional, mantenible y escalable utilizando correctamente las
capacidades del ecosistema Spring.

IMPORTANTE: antes de implementar, analiza `ARCHITECTURE.md` y respeta estrictamente los
límites de dominio definidos para User Service. No inventes responsabilidades que
pertenezcan a otros microservicios.

==================================================
0. MAPEO CON EL BACKLOG (Jira)
==================================================

Este microservicio implementa directamente:

- **HU-005 — Edición de usuario** (UG-15): PUT/PATCH sobre `/api/users/{userId}`.
- **HU-006 — Desactivación de cuenta** (UG-16): DELETE (soft-delete) sobre `/api/users/{userId}`.
- El **lado receptor** del flujo de **HU-039 — Aprobación o rechazo de solicitudes de
  vinculación**: el endpoint de provisión que Resident Service invoca tras aprobar una
  `SolicitudVinculacion`.

NO implementa (aunque pertenezcan a EPIC-001):

- HU-001 (Inicio de sesión), HU-002 (Cierre de sesión), HU-003 (Recuperación de contraseña).
  Estas tres ocurren enteramente dentro de Auth0 (login directo vía PKCE desde la app móvil);
  no requieren código en User Service y deberían quedar en Jira como tareas de
  **configuración de Auth0**, no de desarrollo.

⚠️ Nota de consistencia: si en Jira HU-005 y HU-006 quedaron marcadas como "configuración de
Auth0" (como el resto de EPIC-001), corresponde re-etiquetarlas como historias de desarrollo
de User Service, porque sí requieren lógica propia (llamada a la Management API + persistencia
local), a diferencia de HU-001/002/003.

==================================================
1. CONTEXTO DE URBANGUARD
==================================================

UrbanGuard es una aplicación móvil nativa desarrollada con Kotlin/Jetpack Compose para la
gestión de conjuntos residenciales bajo propiedad horizontal en Colombia.

Roles: RESIDENT, GUARD, ADMIN.

Componentes principales:

```
Mobile App
    |
    v
API Gateway
    |
    +--> User Service
    +--> Resident Service
    +--> Security Service
    +--> Requests Service
    +--> Notification Service
```

Auth0 es el sistema externo de identidad. PostgreSQL utiliza el patrón
**database-per-service**. Paquete base de todos los microservicios: `co.edu.unicauca`.

==================================================
2. RESPONSABILIDAD DE USER SERVICE
==================================================

User Service es responsable de:

- CRUD de usuarios internos (rol, conjunto_id).
- Provisión, actualización y desactivación de cuentas en Auth0.
- Es el ÚNICO microservicio autorizado a llamar la Auth0 Management API.

User Service NO es responsable de (pertenece a otros servicios):

- Login, validación o almacenamiento de contraseñas (Auth0).
- Unidades residenciales o censo de propietarios/arrendatarios (Resident Service).
- `SolicitudVinculacion` — User Service solo recibe la orden de provisión ya aprobada,
  no gestiona el flujo de aprobación en sí (Resident Service).
- Visitantes, QR, rondas NFC (Security Service).
- PQRS, mantenimiento, comunicados (Requests Service).
- Notificaciones push (Notification Service).

==================================================
3. REGLA FUNDAMENTAL DE AUTENTICACIÓN
==================================================

Auth0 es la única fuente de identidad: autentica, almacena identidad, genera y firma JWT,
administra roles. User Service NO implementa login propio ni almacena passwords, hashes o
credenciales.

```
Mobile App -> Auth0 -> JWT -> Mobile App -> API Gateway -> Microservicio
```

==================================================
4. MODELO DE USUARIO
==================================================

La entidad `Usuario` pertenece exclusivamente a User Service. Debe contener como mínimo:

- `user_id` (identificador de Auth0)
- `rol`
- `conjunto_id`

**No confundir `Usuario` con `Persona`**: `Usuario` (User Service) es la cuenta/login;
`Persona` (Resident Service) es el registro censal de quién vive/trabaja en el conjunto
(propietario, arrendatario, vigilante). Son entidades distintas en servicios distintos —
explica esta diferencia claramente en la implementación.

==================================================
5. TECNOLOGÍAS (versiones ya decididas por el proyecto)
==================================================

El proyecto ya fijó estas versiones en el documento de tecnologías — **no las investigues
desde cero, verifica solo su compatibilidad mutua**:

- **Java 21**
- **Spring Boot 4.1.1**
- **PostgreSQL 17**
- Spring Data JPA / Hibernate (versión que trae el BOM de Spring Boot 4.1.1)
- Spring Security + OAuth2 Resource Server (versión que trae el BOM de Spring Boot 4.1.1)
- Maven
- Bean Validation

Antes de escribir el `pom.xml`, verifica y documenta:

1. Qué versión de Spring Security trae Spring Boot 4.1.1 y si soporta OAuth2 Resource
   Server con JWT y custom claims de Auth0.
2. Qué driver JDBC de PostgreSQL es compatible con PostgreSQL 17 y con el Hibernate del
   BOM de Spring Boot 4.1.1.

Si al investigar encuentras que alguna de estas versiones ya no es la más reciente o tiene
un problema de compatibilidad conocido, repórtalo explícitamente en vez de cambiarla en
silencio — es una decisión de arquitectura compartida por todo el equipo.

==================================================
6. DEPENDENCIAS
==================================================

Crear un `pom.xml` mínimo y profesional:

- `spring-boot-starter-web`
- `spring-boot-starter-data-jpa`
- `spring-boot-starter-validation`
- `spring-boot-starter-security`
- `spring-boot-starter-oauth2-resource-server`
- Driver PostgreSQL
- `spring-boot-starter-test` (scope test)
- Actuator si aporta valor real

⚠️ **Advertencia conocida del equipo**: artifact IDs como `spring-boot-starter-webmvc` o
`spring-boot-starter-data-jpa-test` **no existen** y rompen el build en silencio (Maven no
siempre falla ruidosamente con un artifact inexistente si hay typos parecidos a starters
reales). Verifica cada artifact ID contra el BOM oficial de Spring Boot 4.1.1 antes de
escribirlo en el `pom.xml`.

NO agregar automáticamente Lombok, MapStruct, Apache Commons, Guava, ModelMapper,
librerías HTTP externas o de logging si Spring ya resuelve el problema.

Para cada dependencia explica qué hace, por qué se necesita y qué funcionalidad provee.

==================================================
7. ARQUITECTURA INTERNA
==================================================

```
src/main/java/co/edu/unicauca/userservice/
├── UserServiceApplication.java
├── controller/
├── service/
├── repository/
├── entity/
├── dto/
├── mapper/
├── config/
├── exception/
└── client/
    └── auth0/
```

No crear clases vacías. Explicar la responsabilidad de cada paquete.

==================================================
8. DOMAIN / ENTITY
==================================================

Crear la entidad `Usuario` con JPA. Analizar cuidadosamente quién es el verdadero
identificador: `user_id` viene de Auth0 y no debe duplicarse innecesariamente con un ID
local — si igual se justifica un ID interno (ej. clave primaria técnica separada del
identificador de negocio), explicar por qué.

==================================================
9. ENUM DE ROLES
==================================================

Enum con `RESIDENTE`, `VIGILANTE`, `ADMINISTRADOR`. No usar strings sueltos. Explicar
ventajas y consideraciones de mapear enums en PostgreSQL vía JPA (`@Enumerated`, tipo
`VARCHAR` vs tipo nativo `ENUM` de Postgres).

==================================================
10. DTOs
==================================================

No exponer entidades JPA en los controllers. Crear `CreateUserRequest`,
`UpdateUserRequest`, `UserResponse`, con Bean Validation (`@NotBlank`, `@NotNull`,
`@Email`, `@Size`) solo donde aporte valor real.

==================================================
11. CONTROLLER
==================================================

Diseñar solo los endpoints que User Service realmente necesita (recordar que esto cubre
HU-005, HU-006 y el endpoint interno de provisión para HU-039):

```
POST   /api/users            (provisión — invocado por Resident Service)
GET    /api/users/{userId}
GET    /api/users
PUT    /api/users/{userId}   (HU-005)
PATCH  /api/users/{userId}
DELETE /api/users/{userId}   (HU-006 — soft delete/desactivación)
```

Analizar cuáles de estos son estrictamente necesarios; no agregar por completitud.

==================================================
12. SERVICE
==================================================

```
Controller -> Service -> Repository
                      -> Auth0 Client -> Auth0 Management API
```

El controller no contiene lógica de negocio.

==================================================
13. REPOSITORY
==================================================

Spring Data JPA (`JpaRepository`), sin DAOs manuales. Explicar qué provee Spring Data JPA.

==================================================
14. POSTGRESQL
==================================================

Base de datos: **User Database** (nombre alineado con `ARCHITECTURE.md` §3/§9 y con los
diagramas C4 — evitar el tipo de desalineación de nombres ya detectada en otros diagramas
del proyecto, como "Requests Database" mal etiquetada como "Auth Database").

**H2 únicamente en `test` scope, nunca como base principal ni en `dev`/`prod`.** Si se usa
para tests, justificarlo explícitamente (velocidad, aislamiento) y aceptar sus límites
(diferencias de dialecto SQL frente a PostgreSQL real).

User Service jamás accede a bases de datos de otros microservicios.

==================================================
15. DATABASE-PER-SERVICE
==================================================

```
User Service -> User Database
```

Si otro microservicio necesita datos de usuario, debe pedirlos vía REST — nunca por SQL
directo a User Database.

==================================================
16. AUTH0 MANAGEMENT API
==================================================

User Service es el único servicio autorizado a usar la Management API (crear, actualizar,
desactivar). Ningún otro microservicio (Resident, Security, Requests, Notification,
Gateway) debe llamarla directamente.

==================================================
17. CLIENTE PARA AUTH0
==================================================

```
Controller -> UserService -> Auth0Client -> Auth0 Management API
```

Investigar el mecanismo actual recomendado (cliente HTTP declarativo de Spring vs. SDK de
Auth0) y justificar la elección sin introducir dependencias innecesarias.

==================================================
18. FLUJO DE CREACIÓN DE USUARIO (HU-039, lado User Service)
==================================================

```
Resident Service -> [email, rol, conjunto_id] -> User Service
                                                      |
                                                      v
                                            Auth0 Management API
                                                      |
                                                 user_id
                                                      v
                                            User Service guarda Usuario
                                                      |
                                                      v
                                              User Database
```

Resident Service nunca llama a Auth0 directamente.

==================================================
19. CONSISTENCIA ENTRE AUTH0 Y DATABASE
==================================================

**19.1. Creación (HU-039 / provisión)**

Analizar qué pasa si Auth0 crea el usuario y PostgreSQL falla al guardarlo, y viceversa.
Evaluar transacciones locales, compensación, idempotencia, retries controlados, estado de
provisión, eventos. Elegir la solución más simple razonablemente robusta para esta primera
implementación y documentar sus límites explícitamente.

**19.2. Edición (HU-005) y desactivación (HU-006)**

Tanto editar rol/conjunto_id como desactivar una cuenta requieren tocar **Auth0 y
`User Database`**, porque rol y conjunto_id se leen del `app_metadata` de Auth0 para
inyectarse como custom claims en el JWT (`https://urbanguard.com/rol`,
`https://urbanguard.com/conjunto_id`), y el estado de bloqueo de Auth0 determina si el
usuario puede volver a autenticarse.

Solución adoptada para esta primera implementación — **Auth0 primero, base de datos local
después**:

1. Validar el request (Bean Validation). Nada toca Auth0 todavía.
2. Llamar a la Auth0 Management API (actualizar `app_metadata` o bloquear al usuario).
3. Si el paso 2 falla → no tocar `User Database`, devolver error inmediatamente. No hay
   nada que compensar porque nada cambió.
4. Si el paso 2 tiene éxito → actualizar `User Database` (`rol`, `conjunto_id`, `activo`,
   `updatedAt`).
5. Si el paso 4 falla (Auth0 ya cambió pero la escritura local falla) → diseñar el
   endpoint como **idempotente** (PUT que fija un estado destino, no que acumula cambios)
   y devolver un error explícito (ej. `502`) indicando al cliente que debe reintentar la
   misma solicitud. Como Auth0 ya quedó en el estado correcto, reintentar es un no-op ahí,
   y el segundo intento de escritura en la DB normalmente sí funciona (la mayoría de estas
   fallas son transitorias).

Por qué no algo más complejo (saga, outbox, eventos): no se justifica para el alcance
académico del Sprint 1. La combinación idempotencia + reintento del cliente cubre la
mayoría de los casos reales sin la complejidad de un patrón de compensación distribuida.

**Limitación conocida, no implementada en este MVP**: si el cliente nunca reintenta tras
un fallo en el paso 4, queda una inconsistencia silenciosa (Auth0 correcto, DB local
desactualizada). La solución completa sería un job de reconciliación periódico que
compare `User Database` contra Auth0 vía Management API — queda anotado como mejora
futura, no como parte del MVP.

==================================================
20. IDEMPOTENCIA
==================================================

El endpoint de provisión puede ser llamado más de una vez (reintentos, timeouts). Diseñar
para evitar crear cuentas duplicadas en Auth0 (ej. clave de idempotencia, verificación
previa por email antes de crear).

==================================================
21. SECURITY — ZERO TRUST DISTRIBUIDO
==================================================

User Service se configura como OAuth2 Resource Server y valida el JWT localmente (firma,
expiración, issuer, audience) sin llamar a Auth0 en cada request. Esta es la decisión
arquitectónica **actual** del proyecto (`ARCHITECTURE.md` §6): validación distribuida por
microservicio, no centralizada en el Gateway.

⚠️ Nota: esta decisión sigue con un punto abierto a nivel de equipo (si en el futuro
conviene centralizar en el Gateway); para esta implementación se sigue lo ya documentado
en `ARCHITECTURE.md`, que es distribuido.

==================================================
22. RBAC
==================================================

Custom claims: `https://urbanguard.com/rol`, `https://urbanguard.com/conjunto_id`.
Configurar Spring Security para extraerlos y usarlos en autorización. No inventar permisos
que aún no estén definidos; si falta información para un endpoint específico, dejarlo
señalado como pendiente en vez de asumir.

==================================================
23. CONJUNTO_ID — AISLAMIENTO
==================================================

Un usuario de `conjunto_id = A` no debe poder acceder a datos de `conjunto_id = B`. El
`conjunto_id` se obtiene del JWT, nunca se confía en uno enviado por el cliente en el
body/path.

==================================================
24. AUTORIZACIÓN
==================================================

Definir qué se obtiene del JWT, del path, del body o de la base de datos, priorizando
siempre los claims confiables del token sobre datos enviados por el cliente.

==================================================
25. EXCEPCIONES
==================================================

`ResourceNotFoundException`, `UserAlreadyExistsException`, `InvalidUserDataException`,
`Auth0Exception`, `ExternalServiceException`, manejadas con `@RestControllerAdvice` y
respuestas consistentes (timestamp, status, error, message, path, correlationId). Nunca
exponer stack traces, tokens, secrets o detalles internos de Auth0.

==================================================
26. HTTP STATUS CODES
==================================================

201, 200, 204, 400, 401, 403, 404, 409, 422, 500, 502, 503 según corresponda — no usar 200
para todo.

==================================================
27. TRANSACTIONS
==================================================

`@Transactional` solo donde tenga sentido. Explicar por qué una llamada a Auth0 no
participa en una transacción PostgreSQL tradicional.

==================================================
28. VALIDACIÓN
==================================================

Diferenciar validación sintáctica (formato de email, campos obligatorios) de validación de
negocio (rol permitido, conjunto_id existente).

==================================================
29. CONFIGURACIÓN
==================================================

No hardcodear `AUTH0_DOMAIN`, `AUTH0_CLIENT_ID`, `AUTH0_CLIENT_SECRET`, `AUTH0_AUDIENCE`,
credenciales de base de datos ni URLs. Usar `application.yml` + variables de entorno.
Nunca guardar secrets en Git.

==================================================
30. PROFILES
==================================================

`application.yml`, `application-dev.yml`, `application-prod.yml`, sin duplicar
configuración innecesariamente. Explicar qué varía por ambiente.

==================================================
31. LOGGING
==================================================

Usar el logging de Spring Boot, nunca `System.out.println()`. Registrar request,
operación, user id, correlation ID, resultado. Nunca registrar password, client secret,
access token, JWT completo o secretos de Auth0.

==================================================
32. CORRELATION ID
==================================================

Propagar `X-Correlation-ID` que llega desde el Gateway y usarlo en todos los logs de la
request.

==================================================
33. OBSERVABILITY
==================================================

Spring Boot Actuator (health, metrics), Micrometer, tracing si aporta valor — sin agregar
infraestructura externa innecesaria en esta fase.

==================================================
34. TESTING
==================================================

Unit tests (service, validaciones, reglas de negocio), integration tests (controller,
repository, PostgreSQL), security tests (JWT válido/inválido, rol incorrecto, conjunto_id
incorrecto). Mockear siempre la integración con Auth0 — nunca llamadas reales en tests.

==================================================
35. MIGRACIONES DE BASE DE DATOS
==================================================

Evaluar Flyway. Si se usa, explicar por qué, crear la primera migración y no depender de
`ddl-auto=create` en producción. Explicar `validate` vs `update` vs `create`.

==================================================
36. CONCURRENCIA
==================================================

Analizar si se necesita optimistic locking (`@Version`) o restricciones únicas ante
modificaciones concurrentes del mismo usuario. No sobre-implementar sin necesidad real.

==================================================
37. API DESIGN
==================================================

REST idiomático: `/api/users`, no `/api/createUser`. Nombres consistentes y documentados.

==================================================
38. OPENAPI
==================================================

Evaluar Springdoc/OpenAPI; si se agrega, documentar endpoints, request/response, errores y
seguridad JWT. Si se decide posponerlo, explicar por qué.

==================================================
39. DOCKER
==================================================

Preparar el servicio para Docker más adelante, separando desarrollo local de producción.
Explicar cómo User Service + PostgreSQL (User Database) podrían correr juntos en
desarrollo (ej. `docker-compose`).

==================================================
40. ESCALABILIDAD
==================================================

Servicio stateless. Explicar por qué eso permite escalar horizontalmente y por qué no se
debe guardar estado de sesión en memoria.

==================================================
41. RESILIENCIA
==================================================

Auth0 es una dependencia externa: analizar timeout, retry, circuit breaker, y en
particular el riesgo de duplicar creación de usuarios al reintentar (ver idempotencia,
sección 20).

==================================================
42. SEGURIDAD DE MICROSERVICIO
==================================================

User Service no asume que el Gateway ya validó el JWT — valida por sí mismo (Zero Trust,
ver sección 21).

==================================================
43. RESPONSABILIDADES (resumen)
==================================================

- **API Gateway**: routing, políticas transversales, entrada al sistema.
- **User Service**: usuarios, provisión Auth0, perfil interno.
- **Auth0**: identidad, autenticación, JWT.

==================================================
44. NO HACER
==================================================

No implementar login propio, registro de password, tablas de passwords, JWT generado
manualmente, acceso a otras bases de datos, lógica de Resident/Security/Notification
Service, llamadas a Auth0 desde otros microservicios, ni arquitectura sobre-diseñada.

==================================================
45. RESULTADO ESPERADO
==================================================

1. Análisis de responsabilidad de User Service (con mapeo a HU-005/HU-006/HU-039).
2. Decisiones arquitectónicas.
3. Diagrama de arquitectura.
4. Versiones confirmadas (Java 21 / Spring Boot 4.1.1 / PostgreSQL 17) y su compatibilidad.
5. Estructura del proyecto.
6. `pom.xml` verificado contra el BOM real.
7. Entidad Usuario.
8. Enum Rol.
9. DTOs.
10. Repository.
11. Service.
12. Controller.
13. Exception handling.
14. Configuración PostgreSQL (User Database).
15. Migraciones.
16. Spring Security Resource Server.
17. JWT configuration.
18. RBAC.
19. Aislamiento por conjunto_id.
20. Integración con Auth0 Management API.
21. Manejo de errores de Auth0.
22. Idempotencia.
23. Transactions.
24. Correlation ID.
25. Logging.
26. Health checks.
27. Métricas.
28. Tests.
29. Configuración por ambientes.
30. README.

==================================================
46. FORMA DE ENSEÑAR
==================================================

No generar todos los archivos de golpe. Para cada componente:

```
CONCEPTO -> PROBLEMA -> SOLUCIÓN CON SPRING -> IMPLEMENTACIÓN -> EXPLICACIÓN -> PRUEBA
```

Temas a reforzar: IoC, Dependency Injection, Spring Beans, Controller, Service,
Repository, JPA, Hibernate, Transactions, DTO, Bean Validation, Spring Security, OAuth2
Resource Server, JWT, REST, Exception Handling, Configuration, Profiles.

==================================================
47. REGLA DE ARQUITECTURA
==================================================

"Cada microservicio es dueño de su dominio y de sus datos." User Service es dueño de
`Usuario` y de la integración administrativa con la Auth0 Management API. Si una
funcionalidad pertenece a otro servicio, no se implementa aquí.

==================================================
48. REGLA DE SIMPLICIDAD
==================================================

Implementación profesional pero no sobre-arquitecturada: sin paquetes/clases/interfaces/
factories/abstracciones innecesarias. Si Spring resuelve algo directamente, usar Spring.

==================================================
49. FLUJO FINAL
==================================================

```
Mobile App -> API Gateway -> [JWT validation] -> User Service -> PostgreSQL (User DB)
                                                               -> Auth0 Management API

Resident Service -> [email, rol, conjunto_id] -> User Service -> Auth0 Management API
                                                               -> PostgreSQL (User DB)
```

==================================================
50. INVESTIGACIÓN
==================================================

Consultar documentación oficial y actualizada de Spring Boot 4.1.1, Spring Security /
OAuth2 Resource Server, Spring Data JPA, Hibernate, Auth0 Management API, PostgreSQL 17 y
Flyway. Priorizar documentación oficial sobre blogs. Cuando una decisión sea discutible,
presentar alternativas, ventajas/desventajas, elegir una y justificarla para el contexto
específico de UrbanGuard — sin introducir tecnología nueva solo por popularidad.

El resultado final debe ser un User Service correcto, mantenible, seguro, escalable,
testeable, sencillo de entender y **alineado con `ARCHITECTURE.md` y el backlog vigente**.
