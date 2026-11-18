# Recursos de Azure requeridos por el CI/CD

Este documento lista lo que debe existir en Azure para que los workflows de
GitHub Actions puedan publicar imágenes y actualizar los servicios.

> Los nombres de abajo son los valores por defecto. Si usas otros, defínelos en
> **Settings > Secrets and variables > Actions > Variables** del repositorio:
> `ACR_NAME` y `AZURE_RESOURCE_GROUP`.

## 1. Registro de contenedores (ACR)

- Nombre: `urbanguardacr` (variable `ACR_NAME`)
- El login desde GitHub lo hace `az acr login`, usando el rol asignado a la
  identidad federada (ver sección 4).

## 2. Grupo de recursos

- Nombre: `urbanguard-rg` (variable `AZURE_RESOURCE_GROUP`).
- Contiene el ACR y todos los Container Apps.

## 3. Container Apps e infraestructura de soporte

| App Name                | Imagen por defecto                      | Puerto |
| ----------------------- | --------------------------------------- | ------ |
| `api-gateway`           | `urbanguardacr.azurecr.io/api-gateway`  | 8080   |
| `identity-service`      | `.../identity-service`                  | 8081   |
| `community-service`     | `.../community-service`                 | 8082   |
| `security-service`      | `.../security-service`                  | 8083   |
| `notification-service`  | `.../notification-service`              | 8084   |

Además, los servicios esperan:

- Un **Container Apps Environment** compartido.
- **PostgreSQL Flexible Server** con las bases
  `urbanguard_identity`, `urbanguard_community`, `urbanguard_security`,
  `urbanguard_notification` y sus usuarios.
- **Azure Cache for Redis** (usado por el api-gateway).
- **RabbitMQ** (puede ser un Container App propio o Azure Service Bus con el
  protocolo AMQP de RabbitMQ).
- Variables y secretos de cada app equivalentes a los del
  `docker-compose.yml` (Auth0, contraseñas de base de datos, RabbitMQ, FCM,
  etc.). En Azure se inyectan como env vars / container app secrets.
- Para recuperación de contraseña, `identity-service` necesita la variable
  `AUTH0_PASSWORD_RESET_CLIENT_ID` con el Client ID público de la app móvil
  asociada a la conexión Database. Debe corresponder al tenant de
  `AUTH0_DOMAIN`; no es el Client Secret de Management API.

## 4. Identidad federada (sin contraseñas) para GitHub Actions

Los workflows usan `azure/login` con **OIDC**, por lo que NO se guardan
contraseñas. Crea una App Registration (o Managed Identity con federated
credential) y configura estos secretos en el repositorio:

| Secreto                 | Descripción                                     |
| ----------------------- | ----------------------------------------------- |
| `AZURE_CLIENT_ID`       | Application (client) ID                         |
| `AZURE_TENANT_ID`       | Directory (tenant) ID                           |
| `AZURE_SUBSCRIPTION_ID` | Subscription ID                                 |

La credencial federada debe apuntar a la rama `main` del repositorio, por
ejemplo un subject como:

```
repo:<owner>/<repo>:ref:refs/heads/main
```

El principal necesita permisos para:

- Hacer `az acr login` y subir imágenes (p. ej. rol `AcrPush` sobre el ACR).
- Ejecutar `az containerapp update` (p. ej. rol `Contributor` acotado al
  grupo de recursos).

## 5. Secretos de SonarCloud

| Secreto               | Descripción                                              |
| --------------------- | -------------------------------------------------------- |
| `SONAR_TOKEN_ENTITY`  | Token de SonarCloud con permiso de análisis (compartido). |

Los `projectKey` usados por los workflows son:

- `03BrayanM_urbanguard-api-gateway`
- `03BrayanM_urbanguard-identity-service`
- `03BrayanM_urbanguard-community-service`
- `03BrayanM_urbanguard-security-service`
- `03BrayanM_urbanguard-notification-service`

Si el token tiene permiso para crear proyectos, SonarCloud los crea en el
primer análisis; si no, créalos manualmente en la organización `03brayanm`.

## 6. Comando de referencia para el rol

```bash
# Ejemplo: permitir push de imágenes al ACR
az role assignment create \
  --assignee <CLIENT_ID> \
  --role AcrPush \
  --scope $(az acr show --name urbanguardacr --query id -o tsv)

# Ejemplo: permitir actualizar los Container Apps del grupo de recursos
az role assignment create \
  --assignee <CLIENT_ID> \
  --role Contributor \
  --scope $(az group show --name urbanguard-rg --query id -o tsv)
```

## 7. Rotación de la clave interna (S2S)

Las llamadas sincrónicas de servicio a servicio (S2S) que no pasan por el API Gateway se autentican con la cabecera `X-Internal-Key`. En Azure Container Apps, cada servicio receptor valida su propia clave interna de forma independiente, desacoplando los secretos por receptor.

### 7.1 Secretos a crear (uno por receptor)

Crear los siguientes secretos en Azure Key Vault o como secretos de Container Apps (sin compartir un único valor global):

| Secreto                   | Receptor destinatario | Propósito                                                                               |
| ------------------------- | --------------------- | --------------------------------------------------------------------------------------- |
| `identity-internal-key`   | `identity-service`    | Autentica consultas y compensaciones de usuarios (`/api/users/internal/*`).             |
| `community-internal-key`  | `community-service`   | Autentica autorizaciones de membresía y paquetería (`/internal/complexes/*`).            |

> Nota: `security-service`, `notification-service` y `api-gateway` no exponen endpoints receptores protegidos por `X-Internal-Key`, por lo que no requieren un secreto receptor propio.

### 7.2 Mapeo de variables de entorno por Container App

Configurar en cada Container App las variables de entorno asociadas a su respectivo secreto:

| Container App       | Rol      | Propiedad Spring                                                   | Variable de entorno                                        | Secreto referenciado     | Uso                                                    |
| ------------------- | -------- | ----------------------------------------------------------------- | ---------------------------------------------------------- | ------------------------ | ------------------------------------------------------ |
| `identity-service`  | Receptor | `app.internal.shared-secret`                                       | `APP_INTERNAL_SHARED_SECRET`                               | `identity-internal-key`  | Valida `X-Internal-Key` en llamadas entrantes.         |
| `community-service` | Receptor | `app.security.internal-key`                                        | `APP_SECURITY_INTERNAL_KEY`                                | `community-internal-key` | Valida `X-Internal-Key` de `security-service`.         |
| `community-service` | Cliente  | `app.identity.internal-key`                                        | `APP_IDENTITY_INTERNAL_KEY`                                | `identity-internal-key`  | Envía `X-Internal-Key` a `identity-service`.           |
| `security-service`  | Cliente  | `app.community.internal-key`                                       | `APP_COMMUNITY_INTERNAL_KEY`                               | `community-internal-key` | Envía `X-Internal-Key` a `community-service`.          |
| `security-service`  | Cliente  | `app.identity-service.internal-key` (alias de `app.identity.internal-key`) | `APP_IDENTITY_INTERNAL_KEY` o `APP_IDENTITY_SERVICE_INTERNAL_KEY` | `identity-internal-key` | Envía `X-Internal-Key` a `identity-service`.           |

Basta con cambiar estas variables de entorno para usar una clave distinta por receptor; no hace falta editar archivos de configuración. El fallback `INTERNAL_SHARED_SECRET` se conserva solo para el entorno local con una única clave.

### 7.3 Procedimiento de rotación sin corte de servicio

Para rotar la clave interna de un servicio receptor sin interrumpir peticiones legítimas:

1. **Rotación de `identity-internal-key`**:
   - **Paso 1 (Actualizar secreto)**: En Azure Key Vault / Container Apps, definir el nuevo valor para `identity-internal-key` bajo un secreto transitorio (por ejemplo `identity-internal-key-next`).
   - **Paso 2 (Actualizar clientes y receptor)**: Desplegar una nueva revisión en los clientes (`community-service` y `security-service`) apuntando su variable `APP_IDENTITY_INTERNAL_KEY` al nuevo secreto, coordinado con el despliegue del receptor `identity-service` con `APP_INTERNAL_SHARED_SECRET`. En despliegues continuos con cero downtime (blue/green o revisiones de Container Apps), conmutar el receptor y los clientes al nuevo secreto.
   - **Paso 3 (Retiro de credencial anterior)**: Una vez que el tráfico esté al 100 % sobre la nueva revisión en receptor y clientes, eliminar el secreto antiguo y consolidar `identity-internal-key`.

2. **Rotación de `community-internal-key`**:
   - **Paso 1 (Actualizar secreto)**: Generar el nuevo valor del secreto `community-internal-key`.
   - **Paso 2 (Actualizar cliente y receptor)**: Desplegar `community-service` con el nuevo secreto en `APP_SECURITY_INTERNAL_KEY` y `security-service` con el nuevo secreto en `APP_COMMUNITY_INTERNAL_KEY`.
   - **Paso 3 (Verificación)**: Monitorear métricas de 403 en `/internal/complexes/*` durante la transición para confirmar que todas las instancias utilicen la clave renovada.
