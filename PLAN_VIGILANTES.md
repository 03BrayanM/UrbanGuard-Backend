# Plan de implementación — Creación directa de cuenta de vigilante

> Historia de usuario: "Como administrador, quiero crear directamente una cuenta para un
> vigilante, para darles acceso a la plataforma como personal del conjunto."
>
> Corresponde al backlog a **HU-009 "Registro de vigilante"** (EPIC-002 — Gestión de
> Habitantes y Personal del Conjunto), hoy "Sin asignar" en la Tabla 5 del documento de
> definición del producto.
>
> Alcance de esta entrega: **solo backend** (`identity-service` + `community-service` +
> `api-gateway`). No existe frontend para esta HU todavía — no hay `CONTEXT.md` de un
> proyecto Android en el monorepo, ni pantalla, ViewModel o navegación documentada para
> este flujo. El contrato queda diseñado y documentado para que el equipo de Android lo
> consuma sin fricción cuando se implemente.

---

## 0. Encaje con la arquitectura actual

Esta HU es distinta al flujo de vinculación (`SolicitudVinculacion`) ya implementado: ahí
el usuario se autoregistra en Auth0 primero y luego pide unirse; aquí **el administrador
crea la cuenta desde cero**, sin que el vigilante haya interactuado nunca con Auth0.

Piezas que ya existen y se reutilizan:

- `community-service` sigue siendo el orquestador (mismo patrón que `ComplexOnboardingService`),
  ahora también dispara la creación de la cuenta, no solo la Organization.
- `MembershipRole.GUARD` y la columna `memberships.role` ya soportan `GUARD`; no hay
  endpoint que lo cree.
- `Auth0Properties` **ya tiene** `admin-role-id` / `resident-role-id` / `guard-role-id`
  (hoy solo se usan para el rol global vía `promoteRole`). El mismo `guard-role-id` sirve
  también para el rol de Organization — no hace falta una propiedad nueva, solo poblar
  `AUTH0_GUARD_ROLE_ID` con el valor real del tenant.

---

## 1. Decisiones de producto ya tomadas

| # | Decisión |
|---|---|
| 1 | Al registrar al vigilante se capturan `email`, `nombres`, `apellidos`, `telefono`. El **teléfono es la contraseña inicial** de la cuenta y **nombres es el username**. |
| 2 | El rol de Organization será `GUARD`, usando el `guard-role-id` que ya existe en configuración — solo falta poblarlo en el tenant. |
| 3 | El registro se persiste como cualquier otro `Membership` (misma tabla, mismas reglas). |
| 4 | Un vigilante puede pertenecer a varios conjuntos gracias a Auth0 Organizations (una Organization por conjunto, un `Membership` por conjunto). |

### Consecuencias técnicas a validar antes de codear

- **Política de contraseñas de Auth0.** Un teléfono colombiano típico es solo dígitos
  (`3001234567`). La política por defecto ("Good"/"Excellent") de la conexión
  `Username-Password-Authentication` exige mayúsculas/minúsculas/números/símbolos, así que
  `createUser` fallaría con `400`. Hay que bajar la política de la conexión a "Fair" o
  "Low" en el tenant de Auth0 **antes** de poder probar el flujo. Es configuración de
  Auth0, no código, pero bloquea las pruebas si no se ajusta primero.
- **`username` como identificador.** Solo tiene efecto si la conexión tiene
  `requires_username: true`. Verificar en el dashboard de Auth0 si esto aplica; si no,
  Auth0 puede ignorar o rechazar el campo.
- **Multi-conjunto (decisión 4).** Si el email del vigilante ya existe (porque ya es
  guardia en otro conjunto), el endpoint **no debe volver a fijarle contraseña ni
  recrear la cuenta** — solo agregarlo a la Organization nueva y crear el `Membership`
  en el conjunto nuevo. Si ya es vigilante **de ese mismo conjunto**, debe fallar con
  `409` con un mensaje distinguible del caso anterior.

---

## 2. Cambios en `identity-service`

### 2.1 Nuevo endpoint S2S

```
POST /api/users/staff
Headers: X-Internal-Key (sin JWT — permitAll, mismo estilo que /api/users/internal/**)
Body: CreateUserRequest(email, nombres, apellidos, telefono)   ← DTO ya existente, se reutiliza
```

Nuevo método `UserService.createStaffUser(...)`, paralelo a `createUser` (no lo
reemplaza — `POST /api/users` sigue siendo "usuario puro sin password" para el resto de
casos de uso):

1. `findByEmailIgnoreCase` local → si existe, **no toca Auth0**, devuelve el usuario
   existente (misma idempotencia por email que ya usa `createUser`).
2. Si no existe: nueva variante de `Auth0Client.createUser` que acepte `username` y
   `password` explícitos (hoy genera uno aleatorio de 20 caracteres y lo descarta —
   exponer esta opción sin romper el `createUser` que consume `POST /api/users`).
   - `username` = `nombres` (validar contra `requires_username` del tenant).
   - `password` = `telefono`.
3. Persiste local igual que siempre: `userId` (sub), `email`, `nombres`, `apellidos`,
   `telefono`, `activo=true`. Sin `rol` ni `conjunto_id`, como siempre (usuario puro).
4. Respuesta: **incluir `publicId`** — `UserResponse` hoy no lo trae y hace falta para
   que `community-service` pueda escribir el `Membership` sin una llamada extra a
   `GET /api/users/internal/{publicId}`.

### 2.2 Generalizar el rol de Organization

`Auth0OrganizationService.addMember` hoy asigna el rol de Organization **RESIDENT** de
forma hardcodeada si `resident-role-id` está configurado
(`Auth0OrganizationService.java:100-108`). Cambios:

- Aceptar `rol` (`RESIDENT` / `GUARD` / `ADMIN`) como parámetro.
- Resolver el `roleId` correspondiente vía `Auth0Properties` (ya tiene los tres IDs).
- Llamar a `assignOrganizationRole` (operación que `Auth0Client` ya expone pero nadie
  invoca para roles distintos de RESIDENT) con el ID que corresponda.
- Extender `Auth0OrganizationController`'s `AddOrganizationMemberRequest(userId)` →
  `AddOrganizationMemberRequest(userId, rol)`.

### 2.3 Configuración y seguridad

- `SecurityConfig` — agregar `/api/users/staff` al `permitAll` junto a los demás
  endpoints S2S.
- `AUTH0_GUARD_ROLE_ID` — poblar en el `.env`/secrets con el ID real del rol `GUARD` de
  Organization en el tenant.
- Sin migración de esquema: `V1__create_users_table.sql` ya cubre todo lo necesario.

---

## 3. Cambios en `community-service`

### 3.1 Endpoint para el administrador

```
POST /api/complexes/{complexId}/guards
Authorization: Bearer <JWT del administrador>
Body: { "email", "nombres", "apellidos", "telefono" }
```

- **Authz:** `isAuthenticated()` + verificación por datos (no por rol global): el `sub`
  del JWT debe tener `Membership(role=ADMIN)` para ese `complexId` — mismo patrón que
  `findForAdmin` en solicitudes de vinculación. `403` si no es admin de ese conjunto,
  `404` si el conjunto no existe.
- **Validación:** `StrictRequestParser` (`FAIL_ON_UNKNOWN_PROPERTIES` +
  `FAIL_ON_TRAILING_TOKENS` + Bean Validation), como el resto de DTOs de onboarding. Para
  este endpoint específico, el `ApiError.message` debe listar explícitamente qué campo
  falló (mismo estilo que `MethodArgumentNotValidException` en identity-service), porque
  alimentará un formulario de 4 campos y el frontend necesita desglosar el error por
  campo.
- **Éxito — `201`:**
  ```json
  {
    "membershipId": "uuid",
    "userId": "uuid",
    "email": "...",
    "nombres": "...",
    "role": "GUARD"
  }
  ```
- **Errores:**
  - `409` — ya es personal de **este mismo** conjunto (mensaje distinguible del caso de
    multi-conjunto, que no es un error).
  - `502/503/504` — fallo de identity-service (mapeo ya existente en
    `IdentityClient.mapStatus`).

### 3.2 Orquestación (saga)

Nueva clase de servicio `GuardOnboardingService` + `GuardCreationTransaction` (mismo
patrón de frontera transaccional que `ComplexOnboardingService` /
`ComplexCreationTransaction`: hay llamadas HTTP intercaladas con escritura local):

1. `GuardOnboardingService` resuelve el `complexId` y valida alcance admin (consulta
   `MembershipRepository`, no `@PreAuthorize` por rol).
2. `IdentityClient.createStaffUser(...)` → `POST /api/users/staff` (`X-Internal-Key`) →
   obtiene `publicId` + `sub`.
3. `IdentityClient.promoteRole(sub, "GUARD")` → `PUT /api/users/{userId}/rol`.
4. `IdentityClient.addOrganizationMember(orgId, sub, "GUARD")` → endpoint extendido del
   punto 2.2.
5. `GuardCreationTransaction`: crea `Membership(role=GUARD, unit=null, unit_id=null)`
   local, en su propia transacción. `409` si ya existía (constraint natural
   `uq_membership_user_complex`).
6. **Compensación:**
   - Si el paso 5 falla **y** el usuario se acababa de crear en el paso 2 (no existía
     antes): desactivar la cuenta (`DELETE /api/users/{userId}`) best-effort, mismo
     estilo que la compensación de Organization (`404` en la compensación = éxito).
   - Si el usuario **ya existía** (venía de otro conjunto): no se compensa nada de
     identity — solo se reintenta el `Membership` local, porque el usuario y su
     Organization-membership en el conjunto nuevo son datos correctos que no hay que
     revertir.

### 3.3 Modelo de datos

Sin migración Flyway nueva: `memberships.role` ya acepta `GUARD`, `unit`/`unit_id` ya son
nullable.

---

## 4. Cambios en `api-gateway`

Una ruta nueva hacia `community-service`, calcada de la de `join-codes`:

```yaml
- id: community-service-guards
  predicates:
    - Path=/api/complexes/{complexId}/guards
    - Method=POST
  filters: [AddRequestHeader, AddResponseHeader, RequestRateLimiter, CircuitBreaker(communityServiceCB)]
```

`POST /api/users/staff` **no** se enruta por el gateway — es S2S directo
(community→identity), igual que `promoteRole`/`addOrganizationMember`.

No hace falta `Retry` (POST no es idempotente por diseño del gateway) ni cambios de CORS
(ya permite `POST`).

---

## 5. Plan de pruebas

| Servicio | Suite | Qué cubre |
|---|---|---|
| identity-service | `UserServiceTest` | `createStaffUser`: idempotencia por email, username/password explícitos, `publicId` en la respuesta |
| identity-service | `Auth0ClientTest` | `createUser` con `username`/`password` (no el aleatorio descartado) |
| identity-service | `Auth0OrganizationServiceTest` / `…CoverageTest` | `addMember` parametrizado por rol (`RESIDENT`/`GUARD`/`ADMIN`), resolución del `roleId` correcto |
| identity-service | `InternalUserControllerIT` / `…CoverageTest` | `POST /api/users/staff`: `X-Internal-Key` ausente/incorrecto, idempotencia |
| community-service | Unitario (Mockito) | `GuardOnboardingService`: éxito, `403` admin ajeno, `404` conjunto, fallo de identity → 502/503/504, ambas ramas de compensación |
| community-service | `IdentityClientTests` | nuevo método `createStaffUser`, mapeo de errores |
| community-service | Integración (Testcontainers Postgres + MockMvc) | endpoint real, carrera de creación concurrente (`CyclicBarrier`, igual que `OnboardingPostgresTests`), `409` por duplicado en mismo conjunto, éxito con email preexistente de otro conjunto |
| api-gateway | `ApiGatewayApplicationTests` | ruta nueva: forwarding, Bearer intacto, `401` sin token |

---

## 6. Orden de implementación

1. **Auth0 (configuración, no código):** bajar la política de contraseña de la conexión
   `Username-Password-Authentication` a "Fair"/"Low"; confirmar `requires_username`;
   poblar `AUTH0_GUARD_ROLE_ID`.
2. **`identity-service`:** `POST /api/users/staff`, generalizar
   `Auth0OrganizationService.addMember` por rol, agregar `publicId` a `UserResponse`.
3. **`community-service`:** `GuardOnboardingService` + `GuardCreationTransaction` +
   endpoint + manejo de errores por campo + tests (unitarios, integración, seguridad/
   alcance admin).
4. **`api-gateway`:** ruta nueva hacia `POST /api/complexes/{complexId}/guards`.
5. **Prueba manual end-to-end** con `curl`/Postman contra el stack completo
   (`docker compose up` desde la raíz del monorepo).
6. **Documentar el contrato final** (sección 3.1 de este documento) y compartirlo con
   quien implemente el frontend — sin abrir tarea de Android todavía, solo dejar la
   documentación lista para cuando se retome HU-009 en el backlog.

---

## 7. Fuera de alcance de esta entrega

- Cualquier pantalla, ViewModel o navegación en la app Android.
- Notificación push al vigilante (no existe `notification-service` todavía — fuera de
  alcance según `ARCHITECTURE.md`).
- Reenvío de credenciales por email/WhatsApp — al ser el teléfono la contraseña inicial,
  se asume que el administrador se la comunica directamente al vigilante fuera de la
  plataforma.
