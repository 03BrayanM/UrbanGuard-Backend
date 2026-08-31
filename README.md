# UrbanGuard

Aplicación móvil integral para la gestión de conjuntos residenciales y propiedades horizontales en Colombia. Centraliza el control de acceso, la vigilancia, el mantenimiento y la comunicación entre **residentes**, **vigilantes** y **administradores**, reemplazando procesos manuales (libros físicos, WhatsApp, carteleras) por flujos digitales trazables.

## 📋 Contexto

En Colombia, el 47,88% de las viviendas urbanas (6,7 millones de unidades) operan bajo régimen de propiedad horizontal [1]. A pesar de este crecimiento, la gestión diaria de estos conjuntos sigue apoyándose en mecanismos manuales y fragmentados, lo que afecta la seguridad, la trazabilidad y la toma de decisiones de administradores y personal de vigilancia.

## ✨ Funcionalidades principales

- **Control de visitantes con QR**: invitaciones digitales con códigos QR de un solo uso, validadas en portería en tiempo real.
- **Rondas de vigilancia con NFC**: registro de recorridos mediante etiquetas NFC en puntos estratégicos, con metas por turno y alertas de incumplimiento.
- **Gestión de PQRS**: creación, seguimiento y trazabilidad de peticiones, quejas, reclamos y sugerencias.
- **Reporte de mantenimiento**: reporte de daños en zonas comunes o privadas con evidencia fotográfica.
- **Comunicados oficiales**: canal único y auditable, sustituyendo carteleras y grupos informales.
- **Reserva de espacios comunes**: consulta de disponibilidad y reserva sin conflictos de asignación.
- **Notificaciones en tiempo real**: alertas de encomiendas, visitantes y solicitudes pendientes.
- **Dashboard administrativo**: métricas operacionales consolidadas (PQRS, incidentes, patrullajes, tiempos de respuesta).
- **Gestión de paquetería**: registro y notificación de encomiendas en portería.

## 🎯 Diferenciador

A diferencia de soluciones existentes en el mercado (ComunidadFeliz, Comunidad360, Portea, ConjuntoApp), no se identificó públicamente una plataforma que combine **registro de rondas mediante NFC**, **gestión de metas por turno** y **alertas automáticas de incumplimiento** como parte de una misma solución de gestión residencial.

## 🛠️ Stack tecnológico

| Componente | Tecnología |
|---|---|
| App móvil | Kotlin nativo (Jetpack Compose) |
| Backend | Java 21 + Spring Boot + Spring Data JPA |
| Base de datos | PostgreSQL 17 |
| Autenticación | JWT + OAuth 2.0 |
| Mensajería asíncrona | RabbitMQ |
| Contenedores | Docker |
| Control de versiones | Git |
| Arquitectura | Microservicios |

## 🏗️ Arquitectura

El sistema sigue una arquitectura de **microservicios**, separando responsabilidades en servicios independientes:

- Autenticación y autorización
- Gestión de residentes
- Visitantes
- Rondas de vigilancia
- PQRS
- Notificaciones
- Reservas
- Comunicados
- Emergencias
- Reportes y analítica

## 📊 Atributos de calidad (resumen)

| Atributo | Descripción |
|---|---|
| Escalabilidad | ≥ 100 conjuntos simultáneos, respuesta < 2s en CRUD |
| Seguridad | JWT con expiración, RBAC por rol, aislamiento por `conjunto_id` |
| Disponibilidad | 99.5% uptime anual |
| Usabilidad | Registro de visitantes ≤ 30s, error de escaneo QR ≤ 2% |
| Mantenibilidad | Cambios en un microservicio en máx. 2 días sin regresiones |
| Rendimiento | < 2s en el 95% de solicitudes |

## 👥 Equipo (Grupo 3)

Proyecto desarrollado en el curso **Proyecto II**, Universidad del Cauca, bajo la supervisión del PhD. Cesar Pardo.

- Everson Restrepo
- Jesus Albeiro Zuñiga
- Brayan Hernan Meneses Macias
- Anderson Vinasco Giraldo

## 📚 Referencias

Ver sección de referencias en la documentación completa del proyecto (Fedelonjas, DANE, Ley 675 de 2001, Spring Security, entre otras).

---

*Producto en fase de validación técnica y comercial — Producto Mínimo Viable (MVP).*