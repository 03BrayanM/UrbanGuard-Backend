# Justificación de la integración CI/CD (Azure + GitHub Actions)

Este documento explica, en lenguaje sencillo, **qué estaba mal** en la
automatización del proyecto UrbanGuard Backend y **por qué** la propuesta de
estandarización es mejor.

## ¿Qué es CI/CD?

Piensa en CI/CD como una **fábrica automática**:

- **CI (Integración Continua):** cada vez que subes código, un robot lo
  descarga, lo prueba y avisa si algo se rompió.
- **CD (Entrega/Despliegue Continuo):** si todo está bien, ese mismo robot
  empaqueta el servicio en una imagen de Docker, la publica y la pone a correr
  en Azure.

Todo esto lo hace **GitHub Actions** usando los archivos de `.github/workflows/`
y hablando con **Azure** (registro de imágenes ACR y las aplicaciones
contenedoras Container Apps).

## Diagnóstico: qué estaba mal

El repositorio tiene 5 microservicios y 5 workflows, pero cada uno quedó
distinto, como 5 copias hechas a mano.

### 1. Un servicio nunca llegaba a la tienda

`services/security-service` se probaba (`.github/workflows/security-service-ci.yml`)
pero ese archivo **terminaba ahí mismo**: no tenía los pasos de
`azure/login`, `docker push` al registro ACR ni `az containerapp update`.
Los otros workflows (identity, community) sí los tenían.
**Consecuencia:** aunque el código estuviera correcto, security-service nunca
se publicaba solo; había que desplegarlo a mano.

### 2. Control de calidad aplicado solo a algunos

- identity, community y notification pasaban por **SonarCloud** (análisis de
  calidad y cobertura).
- api-gateway solo hacía `mvn test`.
- security-service solo hacía `mvn verify`.

**Consecuencia:** errores de calidad o de seguridad podían entrar en el gateway
y en security sin que nadie lo notara.

### 3. Cada fábrica con reglas distintas

- Solo api-gateway tenía `concurrency` (el freno que evita que dos ejecuciones
  se pisen).
- Solo security y notification se disparaban también cuando cambiaba
  `docker-compose.yml`, `.env.example` o `infra/postgres/init/01-create-databases.sh`.
- Los nombres de Azure (`urbanguardacr`, `urbanguard-rg`) estaban escritos a
  mano en 4 archivos distintos.

**Consecuencia:** builds duplicados, servicios que no se re-validaban cuando
cambiaba la base de datos, y riesgo de olvidar editar un archivo al renombrar
algo en Azure.

### 4. Nadie revisaba el plano general

No existía ningún workflow que validara `docker-compose.yml` ni `infra/`.
Si alguien rompía la sintaxis del compose, se descubría en el computador de
esa persona, no en GitHub.

## Qué hace la propuesta

### 1. Los 5 workflows con el mismo molde

Cada servicio ejecuta la misma secuencia:

1. Traer el código.
2. Instalar Java 21 (con caché de Maven).
3. Compilar, probar, medir cobertura y analizar con **SonarCloud**.
4. Guardar el reporte de cobertura (JaCoCo) como artefacto descargable.
5. (Solo en `main`) Iniciar sesión en Azure, publicar la imagen en ACR con dos
   etiquetas (`sha` y `latest`) y actualizar su Container App.

**Beneficio:** ningún servicio queda por fuera; todos pasan por el mismo filtro.

### 2. Mismos disparadores y mismos frenos

Todos comparten:

- Disparo en `push` a `main`/`feature/*` y en `pull_request` a `main`.
- Los mismos `paths`: cambios del propio servicio **y** cambios globales
  (`docker-compose.yml`, `.env.example`, `infra/postgres/init/...`).
- `concurrency` con `cancel-in-progress` para no encolar ejecuciones repetidas.
- `permissions: id-token: write, contents: read` (necesario para el login sin
  contraseña en Azure vía OIDC).

**Beneficio:** comportamiento predecible y sin carreras ni builds fantasma.

### 3. Nombres en un solo lugar

Los nombres de Azure salen de variables del repositorio:

- `vars.ACR_NAME` (por defecto `urbanguardacr`)
- `vars.AZURE_RESOURCE_GROUP` (por defecto `urbanguard-rg`)

**Beneficio:** si mañana cambia el nombre del registro o del grupo de recursos,
se edita en un solo lugar (Settings > Variables) y los 5 workflows lo usan.

### 4. Un guardián global de infraestructura

Un nuevo workflow `.github/workflows/infra-validate.yml` que, en cada cambio:

- Valida que `docker-compose.yml` es correcto (`docker compose config`).
- Revisa la calidad de los scripts de shell (`shellcheck`).
- Revisa buenas prácticas en los `Dockerfile` (`hadolint`).

**Beneficio:** los errores de infraestructura se detectan antes de llegar a
`main`.

### 5. Todo llega solo a Azure

Una vez el cambio entra a `main` y los checks están en verde, la imagen se
publica y el servicio se actualiza sin intervención manual.

**Beneficio:** menos trabajo manual, menos errores humanos, y siempre se sabe
qué versión (`sha` del commit) está desplegada.

## Resumen en una frase

Antes: cinco pipelines a medio copiar-pegar, uno sin despliegue y con valores
duros repetidos.
Ahora: cinco pipelines idénticos (probar -> analizar -> publicar -> desplegar)
más un validador global de infraestructura, con los nombres centralizados en
variables del repositorio.
