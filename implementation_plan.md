# Desmockear el Selector de Conjuntos — Conexión al backend real (GET /api/complexes)

Reemplazar los datos mock del `ConjuntoSelectionScreen` por la llamada real al endpoint
`GET /api/complexes` del Community Service (vía API Gateway `:8080`). Introduce la capa
completa de datos (DTO → mapper → repositorio → use case → DI) y limpia el código auxiliar
de navegación que dependía de `loadMockAssociations()`.

---

## User Review Required

> [!IMPORTANT]
> **Punto de bloqueo JWT / Audiencia**: El gateway valida el JWT contra Auth0 con `issuer-uri + audiences`.
> El `access_token` que el frontend obtiene en [`Auth0Manager.kt:76`](file:///c:/Dev/UrbanGuard/UrbanGuard-Frontend/app/src/main/java/co/edu/unicauca/urbanguard/data/remote/auth0/Auth0Manager.kt#L76)
> usa el scope `openid profile email` **sin setAudience()**. Si `JWT_AUDIENCE` está configurado
> en el `.env` del backend, todos los requests recibirán **401** porque el token no lleva audiencia.
>
> **Acción requerida antes del merge**: Confirmar en `UrbanGuard-Backend/.env` si `JWT_AUDIENCE`
> está seteado. Si lo está, habrá que agregar `.setAudience(BuildConfig.AUTH0_AUDIENCE)` al login
> en `Auth0Manager.authenticateDirect()`. Esto está **fuera del alcance de este cambio** pero es
> el principal riesgo de la conexión end-to-end.

> [!WARNING]
> **`NavigationViewModel.resolvePostLogin()` se elimina**: Los composables `LOGIN` y `REGISTER`
> en `NavGraph.kt` llaman a `resolvePostLogin()` (que a su vez llama a `loadMockAssociations()`).
> Al eliminarlo, el `ConjuntoSelectionViewModel` cargará los conjuntos directamente desde el
> backend al entrar a la pantalla. Se **elimina** `NavigationViewModel.kt` porque queda vacío
> de responsabilidad.

---

## Open Questions

> [!NOTE]
> **¿Ya existe `ComplexSummaryDto` con nombre diferente?** El DTO actual [`ConjuntoUserAssociationDto`](file:///c:/Dev/UrbanGuard/UrbanGuard-Frontend/app/src/main/java/co/edu/unicauca/urbanguard/data/remote/api/dto/ConjuntoUserAssociationDto.kt)
> tiene `conjuntoId`, `nombre`, `roleEnConjunto` — campos con nombres en español que no coinciden
> con la respuesta del backend (`id`, `name`, `role`). **Solución**: crear un `ComplexSummaryDto`
> nuevo con los nombres exactos del backend y dejar el DTO existente intacto (otros flujos podrían
> usarlo).

> [!NOTE]
> **¿Actualizar el mapper existente o crear uno nuevo?** El mapper actual
> [`ConjuntoUserAssociationMapper.kt`](file:///c:/Dev/UrbanGuard/UrbanGuard-Frontend/app/src/main/java/co/edu/unicauca/urbanguard/data/mapper/ConjuntoUserAssociationMapper.kt)
> mapea `ConjuntoUserAssociationDto → ConjuntoUserAssociation`. Al agregar `ComplexSummaryDto`,
> se añade una extensión en el mismo archivo para mantener cohesión, haciendo `parseUserRole`
> internal (era private).

---

## Proposed Changes

### 1 · Nuevo DTO — respuesta real del backend

#### [NEW] [`ComplexSummaryDto.kt`](file:///c:/Dev/UrbanGuard/UrbanGuard-Frontend/app/src/main/java/co/edu/unicauca/urbanguard/data/remote/api/dto/ComplexSummaryDto.kt)

Campos: `id: String`, `name: String`, `address: String?`, `city: String?`, `numberOfUnits: Int?`, `role: String`, `unit: String?`.  
Los nullable coinciden con la respuesta real; el modelo de dominio `ConjuntoUserAssociation`
no se expande (scope explícito del plan).

---

### 2 · API Retrofit

#### [NEW] [`CommunityApi.kt`](file:///c:/Dev/UrbanGuard/UrbanGuard-Frontend/app/src/main/java/co/edu/unicauca/urbanguard/data/remote/api/service/CommunityApi.kt)

```kotlin
interface CommunityApi {
    @GET("api/complexes")
    suspend fun getMyComplexes(): List<ComplexSummaryDto>
}
```

> La `BASE_URL` del `NetworkModule` ya apunta al API Gateway (ej. `https://api-dev.urbanguard.co/`).
> El path `api/complexes` coincide exactamente con la ruta que el gateway enruta al community-service.
> No se requiere cambiar `NetworkConfig`.

---

### 3 · Mapper

#### [MODIFY] [`ConjuntoUserAssociationMapper.kt`](file:///c:/Dev/UrbanGuard/UrbanGuard-Frontend/app/src/main/java/co/edu/unicauca/urbanguard/data/mapper/ConjuntoUserAssociationMapper.kt)

- `parseUserRole` pasa de `private` a `internal` para reutilizarse.
- Se agrega `fun ComplexSummaryDto.toDomain(): ConjuntoUserAssociation` mapeando
  `id→conjuntoId`, `name→nombre`, `role→roleEnConjunto` (usando el `parseUserRole` compartido).

---

### 4 · Repositorio de dominio

#### [NEW] [`ConjuntoAssociationRepository.kt`](file:///c:/Dev/UrbanGuard/UrbanGuard-Frontend/app/src/main/java/co/edu/unicauca/urbanguard/domain/repository/ConjuntoAssociationRepository.kt)

```kotlin
interface ConjuntoAssociationRepository {
    suspend fun getMyConjuntos(): Result<List<ConjuntoUserAssociation>>
}
```

---

### 5 · Implementación del repositorio

#### [NEW] [`ConjuntoAssociationRepositoryImpl.kt`](file:///c:/Dev/UrbanGuard/UrbanGuard-Frontend/app/src/main/java/co/edu/unicauca/urbanguard/data/repository/ConjuntoAssociationRepositoryImpl.kt)

- Inyecta `CommunityApi`.
- Llama `api.getMyComplexes()`, mapea con `.toDomain()`, envuelve errores con `NetworkErrorMapper`.

---

### 6 · Use Case

#### [NEW] [`GetMyConjuntosUseCase.kt`](file:///c:/Dev/UrbanGuard/UrbanGuard-Frontend/app/src/main/java/co/edu/unicauca/urbanguard/domain/usecase/onboarding/GetMyConjuntosUseCase.kt)

Delega en `ConjuntoAssociationRepository.getMyConjuntos()`. Sin lógica adicional.

---

### 7 · Módulo DI

#### [NEW] [`CommunityModule.kt`](file:///c:/Dev/UrbanGuard/UrbanGuard-Frontend/app/src/main/java/co/edu/unicauca/urbanguard/core/di/CommunityModule.kt)

Patrón idéntico al `OnboardingModule`:
- `CommunityProvideModule` (`@Provides`) → instancia `CommunityApi` desde `Retrofit`.
- `CommunityBindModule` (`@Binds`) → bindea `ConjuntoAssociationRepositoryImpl → ConjuntoAssociationRepository`.

---

### 8 · SessionManager — reemplazar mock por `setAssociations`

#### [MODIFY] [`SessionManager.kt`](file:///c:/Dev/UrbanGuard/UrbanGuard-Frontend/app/src/main/java/co/edu/unicauca/urbanguard/core/session/SessionManager.kt)

- Eliminar `loadMockAssociations()`.
- Agregar `setAssociations(conjuntos: List<ConjuntoUserAssociation>)`: actualiza
  `conjuntosAsociados` y resetea `conjuntoActivoId = null`; **no** modifica `role` (el rol
  de Auth0 se preserva; se actualiza sólo al llamar `setActiveConjunto`).

---

### 9 · ViewModel del selector

#### [MODIFY] [`ConjuntoSelectionViewModel.kt`](file:///c:/Dev/UrbanGuard/UrbanGuard-Frontend/app/src/main/java/co/edu/unicauca/urbanguard/ui/features/onboarding/ConjuntoSelectionViewModel.kt)

- Inyectar `GetMyConjuntosUseCase`.
- `loadConjuntos()` llama al use case:
  - **Éxito** → `sessionManager.setAssociations(list)` + actualiza UI con la lista y el `conjuntoActivoId` actual.
  - **Fallo** → `errorMessage` (el botón "Reintentar" ya invoca `loadConjuntos()`).

---

### 10 · Limpieza de navegación (mock removal)

#### [DELETE] [`NavigationViewModel.kt`](file:///c:/Dev/UrbanGuard/UrbanGuard-Frontend/app/src/main/java/co/edu/unicauca/urbanguard/ui/navigation/NavigationViewModel.kt)

Ya no tiene responsabilidad: su único método era `resolvePostLogin()` → `loadMockAssociations()`.

#### [MODIFY] [`NavGraph.kt`](file:///c:/Dev/UrbanGuard/UrbanGuard-Frontend/app/src/main/java/co/edu/unicauca/urbanguard/ui/navigation/NavGraph.kt)

- Eliminar `val navigationViewModel: NavigationViewModel = hiltViewModel()` y la llamada
  `navigationViewModel.resolvePostLogin()` en los composables `LOGIN` (L77-L85) y `REGISTER`
  (L116-L125).
- Los callbacks `onLoginSuccess` y `onRegisterSuccess` navegan directo al destino según el rol
  de Auth0 (la lógica `when (role)` se preserva intacta).
- Eliminar el import de `NavigationViewModel`.

---

### 11 · Tests

#### [MODIFY] [`SessionManagerTest.kt`](file:///c:/Dev/UrbanGuard/UrbanGuard-Frontend/app/src/test/java/co/edu/unicauca/urbanguard/core/session/SessionManagerTest.kt)

- Reemplazar el test `loadMockAssociations_withSuperadmin_doesNotResetRoleOrInjectMocks`
  por tests de `setAssociations`:
  - `setAssociations_updatesListAndResetsActiveId`
  - `setAssociations_preservesAuthRole`
  - `setActiveConjunto_updatesRoleToAssociation`

#### [NEW] `ConjuntoUserAssociationMapperTest.kt`

Tests de `ComplexSummaryDto.toDomain()`:
- `ADMIN` → `UserRole.ADMIN`
- `RESIDENT` → `UserRole.RESIDENT`
- `GUARD` → `UserRole.GUARD`
- rol desconocido → `UserRole.RESIDENT` (default del mapper)

---

## Verification Plan

### Automated Tests
```
./gradlew :app:testDebugUnitTest
./gradlew :app:compileDebugKotlin
```

### Manual Verification
1. **Backend levantado** (docker-compose + gateway): login con usuario que tiene membresías en BD → la pantalla de selección muestra nombres reales.
2. **Error de red**: sin backend → `ErrorState` con mensaje mapeado + botón "Reintentar".
3. **Usuario nuevo sin membresías** → `EmptyState` (crear/unirse).
4. **Backstack correcto**: pulsar atrás tras login no vuelve al Login.
