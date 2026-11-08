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
