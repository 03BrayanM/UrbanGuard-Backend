# PLAN DE IMPLEMENTACIÓN — Vinculación a conjunto residencial

## 1. Alcance y hallazgos relevantes

### Alcance

Implementar el flujo:

1. Un usuario sin rol Auth0 (estado de UI `USER`) busca un conjunto por código.
2. Selecciona una unidad y crea una solicitud pendiente.
3. Un administrador del conjunto consulta sus solicitudes y aprueba o rechaza.
4. La aprobación crea una `Membership` con rol `RESIDENT` en
   `community-service` y solicita a `identity-service` asignar el rol real
   `RESIDENT` en Auth0.
5. La aplicación renueva el token cuando el backend indique que la promoción ya
   terminó.

El registro/edición de conjuntos y unidades queda fuera. Para este flujo se
asume que los conjuntos y sus unidades están precargados para las pruebas. Eso
evita mezclar este trabajo con el flujo de creación de conjuntos que ya aparece
en el código.

### Hallazgos del código

- Los tres servicios usan Spring Boot 4.1.1 y Java 21. La estructura es por
  capas (`controller`, `service`, `repository`, `entity`, `client`, `config`,
  `exception`), no una arquitectura hexagonal explícita. Esto se observa en
  `services/community-service/src/main/java/co/edu/unicauca/community_service/`
  y sus equivalentes.
- `community-service` ya tiene JPA, Flyway, PostgreSQL, Resource Server,
  Validation y `RestClient` en
  [pom.xml](C:/Dev/UrbanGuard/services/community-service/pom.xml).
- `community-service` solo exige autenticación en
  [SecurityConfig.java](C:/Dev/UrbanGuard/services/community-service/src/main/java/co/edu/unicauca/community_service/security/SecurityConfig.java);
  no convierte el claim de rol en authorities ni aplica RBAC.
- `identity-service` sí convierte scopes OAuth2 y el claim configurado por
  `ClaimsProperties` en authorities en
  [SecurityConfig.java](C:/Dev/UrbanGuard/services/identity-service/src/main/java/co/edu/unicauca/identity_service/config/SecurityConfig.java).
- El claim configurado actualmente es `https://urbanguard.com/rol`, en
  [application.yaml](C:/Dev/UrbanGuard/services/identity-service/src/main/resources/application.yaml)
  y [Claims.java](C:/Dev/UrbanGuard/services/identity-service/src/main/java/co/edu/unicauca/identity_service/security/Claims.java).
- `identity-service` ya centraliza la Management API mediante
  [Auth0Client.java](C:/Dev/UrbanGuard/services/identity-service/src/main/java/co/edu/unicauca/identity_service/client/auth0/Auth0Client.java):
  obtiene token `client_credentials`, lo cachea, usa timeout y mapea errores.
  Falta una operación para asignar/promover roles.
- `community-service` ya llama a identity mediante
  [IdentityClient.java](C:/Dev/UrbanGuard/services/community-service/src/main/java/co/edu/unicauca/community_service/client/IdentityClient.java),
  con `RestClient`, timeouts y `X-Internal-Key`. No existe todavía una
  abstracción específica para promoción de rol.
- El bootstrap actual solo tiene `ResidentialComplex`, `Membership`,
  `MembershipRole` y `JoinCode`. No existen `Unidad` ni
  `SolicitudVinculacion`; `Membership` ya es la relación de pertenencia y
  contiene `user_id`, conjunto, rol y `unit` textual. Las entidades están en
  `services/community-service/src/main/java/co/edu/unicauca/community_service/entity/`.
- V1 crea `residential_complexes`, `memberships` y `membership_roles`;
  V3 consolida `memberships.role` y añade `memberships.unit` como texto;
  V4 añade `auth0_organization_id`. Las migraciones están en
  `services/community-service/src/main/resources/db/migration/`.
- El gateway solo enruta actualmente algunas rutas de activación/complexes y
  `GET /api/complexes` en
  [application.yaml](C:/Dev/UrbanGuard/services/api-gateway/src/main/resources/application.yaml).
  Las rutas nuevas deben agregarse explícitamente.
- No se encontró `ARCHITECTURE.md` en `C:\Dev\UrbanGuard`. El ADR localizado es
  `frontend/android/decisiones.txt`. Como los documentos se consideran contexto
  y no reglas, este plan usa el código y las decisiones fijas del pedido como
  fuente de verdad.

### Carpetas que forman parte del proyecto

La implementación debe considerar estas carpetas del repositorio:

```text
C:\Dev\UrbanGuard\
├── services\
│   ├── community-service\
│   │   ├── src\main\java\co\edu\unicauca\community_service\
│   │   │   ├── controller\       # endpoints HTTP
│   │   │   ├── service\          # casos de uso y transacciones
│   │   │   ├── entity\           # entidades JPA y enums
│   │   │   ├── repository\       # repositorios Spring Data
│   │   │   ├── client\           # llamadas actuales a identity-service
│   │   │   ├── config\           # RestClient y propiedades
│   │   │   ├── security\         # Resource Server y autorización
│   │   │   ├── dto\              # requests y responses
│   │   │   └── exception\        # ApiError y manejo de errores
│   │   ├── src\main\resources\
│   │   │   └── db\migration\     # migraciones Flyway V1 en adelante
│   │   ├── src\test\java\        # unitarias, MVC y PostgreSQL/Testcontainers
│   │   ├── pom.xml
│   │   └── Dockerfile
│   │
│   ├── identity-service\
│   │   ├── src\main\java\co\edu\unicauca\identity_service\
│   │   │   ├── controller\       # usuarios y endpoints internos
│   │   │   ├── service\          # lógica de identidad
│   │   │   ├── client\auth0\     # cliente único de Auth0 Management API
│   │   │   ├── config\           # Auth0, claims y seguridad
│   │   │   ├── security\         # lectura del claim de rol
│   │   │   ├── dto\, entity\, repository\
│   │   │   └── exception\         # errores y respuestas API
│   │   ├── src\main\resources\db\migration\
│   │   ├── src\test\java\
│   │   ├── pom.xml
│   │   └── Dockerfile
│   │
│   └── api-gateway\
│       ├── src\main\java\co\edu\unicauca\api_gateway\
│       │   ├── config\           # seguridad, rate limiting y gateway
│       │   ├── filter\           # filtros transversales
│       │   └── controller\       # fallback
│       ├── src\main\resources\
│       │   └── application.yaml  # rutas hacia los servicios
│       ├── src\test\java\
│       ├── k8s\                  # manifiestos del gateway
│       ├── pom.xml
│       └── Dockerfile
│
├── frontend\android\
│   ├── app\src\main\java\co\edu\unicauca\urbanguard\
│   │   ├── data\remote\auth0\   # lectura de claims y sesión Auth0
│   │   ├── core\session\       # estado de sesión y rol visible en la app
│   │   ├── domain\             # modelos y casos de uso
│   │   └── ui\                 # pantallas y navegación
│   └── decisiones.txt          # contexto ADR encontrado
│
├── docker-compose.yml           # infraestructura local y variables de servicios
└── .secrets\                    # ejemplos de secretos; no incluir secretos reales
```

Los cambios del flujo deben concentrarse en las carpetas `src\main` y
`src\test` de los tres servicios, más la configuración de rutas de
`api-gateway`. El frontend solo necesita cambios posteriores para consumir los
endpoints de vinculación y reaccionar a `tokenRefreshRequired`; no forma parte
de la implementación backend descrita en este plan. Las carpetas `target\`,
`.gradle\` y artefactos generados no son fuente de cambios.

### Contradicciones o decisiones simplificadas

1. El ADR usa tanto    `https://urbanguard.com/role` como `https://urbanguard.com/rol`; el código y
   la Action proporcionada usan `rol`. Se usará `rol` como nombre canónico.
   `USER` no es un rol Auth0: es un estado simulado de la app cuando el token no
   contiene rol. Los roles Auth0 reales son `RESIDENT`, `GUARD` y `ADMIN`.
2. El modelo existente ya representa una pertenencia mediante `Membership`:
   `user_id UUID`, conjunto, rol (`ADMIN`, `RESIDENT`, `GUARD`) y `unit TEXT`.
   Se resolverá la decisión de ownership usando `Membership` como `Residente`
   cuando `role=RESIDENT`; no se creará una tabla `residents` duplicada. Se
   agregará `units` y se evolucionará `memberships.unit` a `unit_id` mediante
   una migración compatible. Las membresías existentes se conservarán y se
   migrarán a unidades solo si el texto coincide con una unidad precargada.
3. Solución de seguridad elegida: reutilizar el `X-Internal-Key` ya configurado
   entre servicios, exigirlo en `identity-service` y mantener identity fuera del
   gateway/red pública. Es más simple que introducir un segundo cliente
   `client_credentials` para community, y un usuario final no conoce el secreto.
   M2M OAuth2 queda como mejora si la red interna o la rotación de secretos lo
   exige.

## 2. Cambios por servicio, en orden de implementación

### 2.1 identity-service

1. Añadir `PUT /api/users/{userId}/rol`, solo para tráfico interno.
   - Body exacto para este flujo: `{ "rol": "RESIDENT" }`.
   - No introducir `RESIDENTE`, `ADMINISTRADOR` ni `USUARIO` como valores nuevos
     del claim: son nombres funcionales en español, no los valores Auth0
     existentes. Si el endpoint se reutiliza para otros flujos, sus valores
     permitidos deben ser explícitamente `RESIDENT`, `GUARD` y `ADMIN`.
   - Rechazar otros valores con `400`.
   - Responder `204` en éxito, incluido si el rol ya está asignado.
   - Responder `404` si el usuario no existe en Auth0.
2. Proteger el endpoint con:
   - `X-Internal-Key` igual al secreto configurado en
     `app.internal.shared-secret`.
   - Restricción de red: identity no debe exponerse públicamente.
   - No enrutarlo en `api-gateway`.
   - El endpoint no debe aceptar como autorización el JWT del usuario que
     aprobó la solicitud.
3. Extender `Auth0Client` para la operación real de Management API. La ruta
   exacta depende de cómo la Action actual obtiene el claim: roles de Auth0 o
   metadata. Debe confirmarse antes de implementar; no inventar una escritura
   de metadata si la Action usa roles.
4. Reutilizar `Auth0Client` para token, timeout, parsing y manejo de errores.
   Mapear el 404 de Auth0 a `404`; timeout/caída a `503`; errores de Management
   API a `502`. Nunca devolver tokens, secretos ni el cuerpo completo de Auth0.
5. Añadir tests MVC del secreto ausente/incorrecto, body inválido, 404 y
   operación idempotente, además de tests del cliente Auth0.

### 2.2 community-service

#### Seguridad

- Añadir un converter de JWT equivalente al de identity para convertir
  `https://urbanguard.com/rol` en `ROLE_RESIDENT`, `ROLE_GUARD` y `ROLE_ADMIN`.
- El estado funcional `USER` significa “el claim de rol no existe”; no se debe
  emitir ni persistir `USER` como rol Auth0. Para endpoints exclusivos del
  usuario sin rol, la autorización debe comprobar ausencia de los roles de
  negocio o usar una regla de aplicación explícita, no inventar `ROLE_USER`.
- Activar method security y proteger cada controlador con
  `@PreAuthorize`.
- Obtener siempre `userId` de `Jwt.getSubject()`. El body nunca recibe
  `userId`.
- Para aprobar/rechazar, comprobar además en base de datos que el actor tiene
  membresía administrativa del conjunto de la solicitud; el rol global por sí
  solo no demuestra alcance sobre ese conjunto.

#### Modelo y migración

- Crear una migración siguiente a V4, por ejemplo
  `V5__create_units_and_join_requests.sql`.
- Crear `units`:
  `id UUID`, `complex_id UUID`, `identifier`, `normalized_identifier`,
  timestamps y `UNIQUE(complex_id, normalized_identifier)`.
- No crear `residents`: la residencia aprobada será la fila existente de
  `memberships` con `role=RESIDENT`. Mantener
  `UNIQUE(user_id, complex_id)` de `memberships`; esa es la regla que impide
  una segunda residencia del mismo usuario en el conjunto.
- Añadir a `memberships` una columna nullable `unit_id UUID` que referencie
  `units(id)` y conservar temporalmente `unit TEXT` para compatibilidad con
  datos y respuestas existentes. Para nuevas membresías residentes, `unit_id`
  es obligatorio y `unit` puede rellenarse con el identificador visible.
- Crear `join_requests`:
  `id`, `user_id`, `complex_id`, `unit_id`, `status`,
  `created_at`, `resolved_at`, `resolved_by`, `rejection_reason`,
  `role_sync_pending` y `role_sync_error`.
- Estados permitidos: `PENDING`, `APPROVED`, `REJECTED`; solo `PENDING` puede
  cambiar.
- Crear índice único parcial sobre `(user_id, complex_id)` donde el estado sea
  `PENDING`.
- Crear índices para `(complex_id, status)` y `(user_id, status)`.
- Reforzar que la unidad pertenece al conjunto con una FK compuesta
  `(unit_id, complex_id)` respaldada por una clave única en `units`, o validar
  ambas columnas dentro de la transacción si la evolución del esquema lo
  requiere.
- Mantener `memberships.user_id UUID`: el código actual no guarda el `sub` de
  Auth0 en community; `IdentityClient.currentUserId()` obtiene el `public_id`
  UUID de `identity-service` desde `GET /api/users/me`, y ese es el identificador
  estable usado por Membership. Para la promoción, conservar el `sub` del JWT
  solo en memoria y enviarlo a identity; no cambiar esta columna a `VARCHAR`
  sin una migración de identidad transversal.

#### Casos de uso y endpoints

1. `GET /api/community/conjuntos/codigo/{codigo}`
   - Solo usuarios sin rol de negocio (`RESIDENT`, `GUARD` o `ADMIN`).
   - Resolver usando el mecanismo existente de join codes
     (`JoinCodeHasher`, `JoinCodeRepository`), sin devolver hash ni datos
     internos.
   - Responder solo `id`, nombre, ciudad y datos mínimos para seleccionar unidad.
   - `200` encontrado; `404` código inválido/expirado/revocado; `401` sin JWT;
     `403` rol incorrecto. El rate limit por IP/actor puede añadirse en gateway
     si la búsqueda se expone públicamente; no crear una tabla nueva.

2. `POST /api/community/solicitudes-vinculacion`
   - Solo usuarios sin rol de negocio (`RESIDENT`, `GUARD` o `ADMIN`).
   - Body: `conjuntoId` y `unidadId` (o código + identificador de unidad si la
     UI no conserva el UUID); nunca `userId`.
   - Validar que conjunto y unidad existen y coinciden.
   - Rechazar si ya existe residente del usuario en el conjunto.
   - Rechazar si ya existe solicitud `PENDING` del usuario en el conjunto.
   - Crear estado `PENDING`.
   - `201` creada; `400` body inválido; `401/403`; `404` conjunto/unidad;
     `409` duplicado o residencia existente.

3. `GET /api/community/solicitudes-vinculacion?estado=PENDING`
   - Solo `ROLE_ADMIN`.
   - Devolver solo solicitudes de conjuntos donde el `sub` tiene membresía
     administrativa.
   - `200`; `400` estado inválido; `401`; `403` si no tiene alcance.

4. `PATCH /api/community/solicitudes-vinculacion/{id}/aprobar`
   - Solo administrador con alcance sobre el conjunto.
   - En una transacción: verificar `PENDING`, insertar una fila en
     `memberships` con `role=RESIDENT` y `unit_id`, cambiar a `APPROVED` y
     dejar `role_sync_pending=true`.
   - Después del commit llamar a identity con el secreto interno.
   - Responder éxito con `roleSyncPending: false` si promovió; si identity está
     caído, responder éxito de la aprobación con `roleSyncPending: true`.
   - `404` solicitud inexistente; `403` administrador ajeno; `409` ya resuelta
     o residencia duplicada.

5. `PATCH /api/community/solicitudes-vinculacion/{id}/rechazar`
   - Solo administrador con alcance.
   - Cambiar `PENDING` a `REJECTED`, opcionalmente guardar motivo.
   - `204` o response con estado; `400`, `403`, `404`, `409` según corresponda.

6. `GET /api/community/me`
   - Cualquier usuario autenticado.
   - Leer directamente `memberships` con `role=RESIDENT`, `units` y solicitud
     propia pendiente;
     no llamar a identity para reconstruir el usuario.
   - Incluir `roleSyncPending` si existe una aprobación cuya promoción falló.
   - En cada lectura, si existe una aprobación pendiente de sincronización, hacer
     un único intento de promoción y actualizar el registro. Esto evita agregar
     job, cola o tabla adicional. El intento debe tener timeout corto y no
     bloquear indefinidamente la respuesta.
   - Incluir `tokenRefreshRequired=true` cuando la promoción haya sido exitosa
     desde la última sesión o cuando el contexto indique que el JWT aún no tiene
     el rol `RESIDENT`.

#### Cliente de identity

- Añadir el método de promoción al cliente existente o extraer solo la interfaz
  mínima `RolPromotionPort` si facilita el test; no crear una capa general de
  puertos para todo el servicio.
- Reutilizar `IdentityClientConfig` y sus timeouts.
- Enviar únicamente `userId` de la solicitud aprobada y `{rol: RESIDENT}`;
  nunca reenviar el JWT del administrador como autorización de Management API.
- No hacer reintentos automáticos múltiples en la primera versión. El siguiente
  `GET /me` reintenta de forma idempotente. Un retry único ante timeout/503 puede
  añadirse si las pruebas muestran una falla transitoria frecuente.

### 2.3 api-gateway

- Agregar rutas explícitas para:
  `/api/community/conjuntos/codigo/**`,
  `/api/community/solicitudes-vinculacion/**` y `/api/community/me`.
- Aplicar el mismo rate limiter/circuit breaker ya utilizado por las rutas de
  community; no agregar retry de mutaciones `POST/PATCH`.
- No agregar ruta para `/api/users/{userId}/rol`.
- La ruta actual `/api/users/**` es amplia. Debe restringirse o excluir
  explícitamente `/api/users/*/rol`; la seguridad real sigue estando en
  identity con `X-Internal-Key`.
- Agregar una prueba de routing que confirme que una petición al endpoint de
  promoción no puede llegar desde el gateway.

## 3. Modelo de datos, endpoints y reglas

### Tablas

| Tabla | Propósito | Restricciones mínimas |
|---|---|---|
| `residential_complexes` | Conjuntos precargados | reutilizar tabla existente |
| `units` | Unidades del conjunto | `UNIQUE(complex_id, normalized_identifier)` |
| `memberships` | Administradores, residentes y vigilantes; una fila `RESIDENT` es la residencia aprobada | `UNIQUE(user_id, complex_id)` y FK a conjunto/unidad |
| `join_requests` | Solicitudes | estados `PENDING/APPROVED/REJECTED`; un pendiente por usuario/conjunto; `role_sync_pending` |

### Señal de renovación del token

El JWT existente no cambia cuando Auth0 se actualiza. Después de aprobar,
`GET /api/community/me` devuelve `tokenRefreshRequired=true` hasta que la app
renueve silenciosamente el Access Token mediante el SDK/refresh token de Auth0.
Después de renovar, la app vuelve a consultar `/me` y usará el claim
`https://urbanguard.com/rol=RESIDENT`. El backend no debe confiar en un rol
enviado por la app.

## 4. Casos de prueba clave

### identity-service

- Se rechaza body sin `rol`, rol no permitido, secreto ausente o incorrecto.
- Se acepta una llamada interna válida y se responde `404` para usuario Auth0
  inexistente.
- Repetir la misma promoción no crea efectos duplicados.
- Timeout/5xx de Auth0 se traducen sin filtrar secretos.

### community-service

- JWT inválido o ausente: `401`.
- Un usuario cuyo token no tiene rol puede buscar y postular; `RESIDENT` no crea
  otra solicitud.
- Unidad de otro conjunto: `400/404`, nunca se persiste.
- Dos solicitudes pendientes concurrentes: solo una persiste.
- Usuario ya residente del conjunto: `409`.
- Administrador de otro conjunto no puede listar ni resolver.
- Aprobar inserta exactamente un residente y una solicitud aprobada.
- Rechazar deja la solicitud final y no crea residente.
- Fallo de identity mantiene la aprobación, marca `role_sync_pending` y
  `GET /me` vuelve a intentar.
- Reintento exitoso es idempotente y devuelve `tokenRefreshRequired`.

### Integración y gateway

- Flyway aplica la migración nueva desde una base PostgreSQL limpia.
- Testcontainers verifica unicidades, FK y carrera de aprobación.
- Gateway enruta solo los endpoints públicos del flujo y no enruta el endpoint
  interno de cambio de rol.

## 5. Tareas pequeñas e independientes

1. **Confirmar claim y mecanismo Auth0.**  
   Terminado cuando se confirma que la Action emite `.../rol` y si el rol se
   administra mediante roles de Auth0 o metadata.
2. **Agregar promoción idempotente en Auth0.**  
   Terminado cuando `Auth0Client` asigna `RESIDENT`, mapea 404/503 y tiene
   pruebas.
3. **Proteger endpoint interno de identity.**  
   Terminado cuando el secreto interno es obligatorio, el endpoint no está en
   gateway y pasan pruebas de acceso.
4. **Añadir migración V5 y entidades mínimas.**  
   Terminado cuando Flyway crea unidades, residentes y solicitudes con las
   restricciones indicadas.
5. **Añadir RBAC en community-service.**  
   Terminado cuando el claim genera authorities y cada endpoint comprueba rol y
   alcance administrativo.
6. **Implementar búsqueda y creación de solicitud.**  
   Terminado cuando actor, unidad, duplicados y códigos de error están cubiertos.
7. **Implementar listado y resolución administrativa.**  
   Terminado cuando un administrador solo opera sus conjuntos y los estados son
   terminales.
8. **Implementar promoción post-aprobación y `/me`.**  
   Terminado cuando un fallo externo no revierte la aprobación, el estado queda
   visible y el siguiente `/me` puede reparar.
9. **Agregar rutas y pruebas del gateway.**  
   Terminado cuando las rutas del flujo funcionan y `/api/users/{id}/rol` no es
   público.
10. **Ejecutar pruebas unitarias, MVC, PostgreSQL y gateway.**  
    Terminado cuando pasan los casos clave y los fallos preexistentes quedan
    identificados por separado.

## 6. Preguntas abiertas que requieren decisión

1. ¿El subject de Auth0 debe almacenarse como `VARCHAR` (recomendado) o está
   garantizado que todos los usuarios actuales usan UUID?
2. ¿Un usuario puede tener más de una unidad en el mismo conjunto? El plan
   recomienda no permitirlo con `UNIQUE(user_id, complex_id)`.
3. ¿Las filas históricas de `memberships.unit` contienen identificadores que
   coinciden exactamente con las nuevas `units.identifier`? Si no, se debe
   definir una migración/manual mapping antes de hacer `unit_id` obligatorio.
4. ¿La Action de Auth0 asigna el claim desde roles Auth0 o desde metadata? Esto
   determina la llamada concreta de Management API.
5. ¿Se acepta `X-Internal-Key` como solución inicial, sujeto a red privada y
   rotación de secreto? Si no, debe adoptarse M2M OAuth2 antes de implementar el
   endpoint interno.
6. ¿La app móvil puede renovar silenciosamente el token con su SDK Auth0? Si no,
   se debe definir el flujo de reautenticación antes de publicar
   `tokenRefreshRequired`.
