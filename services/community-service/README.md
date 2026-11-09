# Community Service: ciclo de vida de residentes y vigilantes

Las operaciones de estado conservan las filas y sus referencias históricas. Solo
un ADMIN del conjunto indicado puede consultar o cambiar sus registros.

## Censo de propietarios y arrendatarios

- `GET /api/complexes/{complexId}/census?estado=activos|inactivos|todos`
- `DELETE /api/complexes/{complexId}/units/{unitId}/residents/{residentId}`
- `POST /api/complexes/{complexId}/units/{unitId}/residents/{residentId}/reactivate`

El censo reúne registros de `owner_tenants` y membresías `RESIDENT` asociadas a
un apartamento. El filtro omitido equivale a `activos`; `todos` incluye ambos
estados de las dos fuentes. En cada fila, `ownerTenantId` identifica un registro
de `owner_tenants` y `membershipId` identifica una membresía `RESIDENT`; solo
uno de los dos campos está informado. El cliente usa el ID informado en las
rutas de ciclo de vida.

Para `owner_tenants`, reactivar actualiza el mismo registro sin eliminar el
historial. Para membresías `RESIDENT`, inactivar conserva la membresía local y
retira su acceso de la Organization Auth0 del conjunto; reactivar restaura
primero ese acceso y luego activa el registro local. Estas operaciones no
bloquean la cuenta Auth0 global. Un ID fuera del conjunto o apartamento devuelve
404.

## Membresías de vigilantes

- `GET /api/complexes/{complexId}/guards?estado=activos|inactivos|todos`
- `DELETE /api/complexes/{complexId}/guards/{membershipId}`
- `POST /api/complexes/{complexId}/guards/{membershipId}/reactivate`

El filtro omitido equivale a `activos`. La membresía local se inactiva antes de
solicitar a Identity Service que retire al vigilante de la Organization Auth0
del conjunto. Si Auth0 falla, la membresía local permanece inactiva; repetir la
operación vuelve a solicitar el retiro. Para reactivar, Identity Service agrega
primero la membresía y asigna el rol `GUARD`; solo después se activa la fila
local. Si la llamada falla, el acceso local sigue denegado y se puede reintentar.
Estas operaciones no bloquean la cuenta Auth0 ni cambian membresías de otros
conjuntos.

El listado consulta IdentityService fila por fila para los datos de presentación. Si
identity-service no puede atender a un vigilante, esa fila se devuelve con datos
mínimos (nombre/email nulos) y el resto del listado sigue disponible; la app
muestra un rótulo de reserva para esa fila.

El API Gateway expone estas rutas con JWT y sin política de reintento automático
para las mutaciones. La ruta GET de listado aplica rate limiting, circuit
breaker y reintentos controlados (método idempotente), igual que las demás
rutas de lectura.
