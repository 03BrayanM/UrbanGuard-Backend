package co.edu.unicauca.identity_service.enums;

/**
 * Roles autorizados en UrbanGuard.
 *
 * <p>Ventajas de usar enum (y no strings sueltos):
 * <ul>
 *   <li>Compila-tiempo: un <em>typo</em> se detecta al compilar, no en runtime.</li>
 *   <li>Dominio acotado: el valor solo puede ser uno de los tres fijados por la
 *       arquitectura; no se inventan roles en el código.</li>
 *   <li>Reuso en validación, autorización (claims JWT) y autorización por rol.</li>
 * </ul>
 *
 * <p>Mapeo con JPA:
 * <ul>
 *   <li><strong>{@code @Enumerated(EnumType.STRING)} → {@code VARCHAR}:</strong>
 *       legible en la base, y evolucionar (agregar un rol) solo cambia el enum —
 *       no requiere {@code ALTER TYPE}. Adoptado aquí.</li>
 *   <li><strong>Tipo nativo {@code ENUM} de PostgreSQL:</strong> compacto y con
 *       integridad garantizada por la BD, pero cada cambio de roles exige DDL y
 *       rompe la portabilidad del esquema a otro motor (H2 en tests).</li>
 *   <li>{@code EnumType.ORDINAL} (entero) se descarta: frágil ante cambios de
 *       orden y opaco al leer la base.</li>
 * </ul>
 */
public enum Rol {
    RESIDENT,
    GUARD,
    ADMIN
}