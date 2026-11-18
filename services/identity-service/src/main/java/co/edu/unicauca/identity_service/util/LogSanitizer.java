package co.edu.unicauca.identity_service.util;

import java.util.regex.Pattern;

/**
 * Utilidades para evitar inyección de logs (CRLF) y validar el Correlation ID.
 * Solo se aplican a valores que se registran o se propagan en cabeceras; jamás
 * mutan valores de negocio enviados a Auth0 o persistidos.
 */
public final class LogSanitizer {

    private static final Pattern CORRELATION_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

    private LogSanitizer() {
    }

    public static String sanitize(Object input) {
        if (input == null) {
            return "null";
        }
        return sanitize(String.valueOf(input));
    }

    public static String sanitize(String input) {
        if (input == null) {
            return "null";
        }
        return input.replace('\n', '_').replace('\r', '_').replace('\t', '_');
    }

    public static boolean isValidCorrelationId(String value) {
        return value != null && CORRELATION_ID.matcher(value).matches();
    }
}
