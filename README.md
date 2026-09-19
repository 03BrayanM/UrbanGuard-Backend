# UrbanGuard Backend

UrbanGuard es una plataforma móvil para centralizar la seguridad, la administración, la comunicación y la operación cotidiana de conjuntos residenciales. Está dirigida a administradores, residentes y personal de vigilancia que necesitan coordinar sus actividades desde un canal común y trazable.

La solución reemplaza procesos dispersos —como registros físicos, carteleras, mensajería informal y comunicaciones verbales— por flujos digitales respaldados por los servicios de este repositorio.

## Acerca de UrbanGuard

UrbanGuard busca facilitar la gestión operativa de la propiedad horizontal y mejorar el acceso oportuno a la información. Cada actor utiliza la plataforma de acuerdo con sus responsabilidades:

- **Administradores:** coordinan la operación del conjunto y consultan información para apoyar sus decisiones.
- **Residentes:** gestionan visitas, solicitudes y comunicaciones relacionadas con su comunidad.
- **Vigilantes:** atienden procesos de acceso y registran actividades operativas de seguridad física.

## Capacidades principales

- Autenticación y acceso según los roles asociados a cada conjunto.
- Gestión de conjuntos, residentes, propietarios, arrendatarios y apartamentos.
- Invitaciones y control de ingreso de visitantes mediante códigos QR.
- Reportes de daños con evidencia y seguimiento de su estado.
- Creación y trazabilidad de peticiones, quejas, reclamos y sugerencias (PQRS).
- Noticias, comunicados oficiales y notificaciones.
- Rondas de vigilancia mediante puntos de control NFC.
- Activación, configuración inicial e incorporación de integrantes al conjunto.
- Reservas de espacios comunes.
- Métricas operativas para la administración.
- Registro, notificación y entrega de paquetería.

## Backend

Este repositorio reúne las APIs y los servicios que soportan las operaciones de UrbanGuard. El backend aplica las reglas de negocio, gestiona la persistencia, integra la autenticación y proporciona a la aplicación Android un acceso controlado a las capacidades de la plataforma.

## Arquitectura

UrbanGuard Backend utiliza una arquitectura de microservicios organizada por responsabilidades de dominio. Un API Gateway actúa como punto de entrada, Auth0 proporciona identidad y autenticación, y cada microservicio administra sus propias reglas y datos. PostgreSQL se utiliza para la persistencia de los servicios que la requieren.

## Servicios

La arquitectura inicial define los siguientes servicios:

- **API Gateway:** punto de entrada y enrutamiento hacia los servicios del backend.
- **Identity Service:** representación interna de usuarios e integración con Auth0.
- **Community Service:** gestión de conjuntos residenciales, membresías, roles y vinculación de usuarios.

## Tecnologías principales

- Java y Spring Boot
- Spring Security y Spring Cloud Gateway
- Spring Data JPA y PostgreSQL
- Flyway y Lombok
- Auth0, OAuth 2.0, OpenID Connect y JWT
- REST y JSON

## Autenticación

Auth0 gestiona la identidad y autenticación mediante OAuth 2.0 y OpenID Connect. Los clientes utilizan JWT para acceder a las APIs, mientras que UrbanGuard administra las reglas de negocio, las membresías y los roles asociados a cada conjunto residencial.

### Creación de conjuntos con Auth0 Organizations

Cada conjunto residencial se representa como una **Auth0 Organization**: al crearlo, community-service invoca a identity-service (único consumidor de la Management API) para crear la organización, agregar al usuario creador como miembro con rol `ADMIN` y persistir el vínculo (`auth0_organization_id`) en PostgreSQL.

Pasos manuales en el panel de Auth0 (una sola vez):

1. Activar **Organizations** (requiere un plan pagado de Auth0).
2. Crear los roles de Organizations: `ADMIN`, `RESIDENT`, `GUARD`.
3. Copiar el ID del rol `ADMIN` y configurarlo en `AUTH0_ADMIN_ROLE_ID` (identidad: Settings → Roles).
4. Configurar una **M2M application** para la Management API con los scopes mínimos: `create:organizations`, `read:organizations`, `delete:organizations`, `create:organization_members`, `read:organization_members`, `delete:organization_members`, `create:organization_member_roles`, `read:organization_member_roles`.
5. Configurar en identity-service `AUTH0_DOMAIN`, `AUTH0_CLIENT_ID` y `AUTH0_CLIENT_SECRET` (Management API).

Las llamadas S2S entre community-service e identity-service se autentican con el header `X-Internal-Key` protegido por `INTERNAL_SHARED_SECRET`, configurado en ambos servicios.

UrbanGuard se encuentra actualmente en desarrollo.
