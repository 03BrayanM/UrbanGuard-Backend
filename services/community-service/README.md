# Community Service: ciclo de vida de residentes y vigilantes

Las operaciones de estado conservan las filas y sus referencias históricas. Solo
un ADMIN del conjunto indicado puede consultar o cambiar sus registros.

## Censo de propietarios y arrendatarios

- `GET /api/complexes/{complexId}/census?estado=activos|inactivos|todos`
- `DELETE /api/complexes/{complexId}/units/{unitId}/residents/{residentId}`
- `POST /api/complexes/{complexId}/units/{unitId}/residents/{residentId}/reactivate`

El filtro omitido equivale a `activos`. El estado cambia en `owner_tenants.active`;
reactivar actualiza el mismo registro. Un ID fuera del conjunto o apartamento
devuelve 404.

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

El API Gateway expone estas rutas con JWT y sin política de reintento automático
para las mutaciones.
