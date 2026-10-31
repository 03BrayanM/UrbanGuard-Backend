-- Base de datos del notification-service para el E2E. La de community la crea
-- el propio contenedor con POSTGRES_DB. Cada servicio necesita su propia base:
-- ambos usan Flyway y compartirían la tabla flyway_schema_history.
CREATE DATABASE urbanguard_notification OWNER postgres;
