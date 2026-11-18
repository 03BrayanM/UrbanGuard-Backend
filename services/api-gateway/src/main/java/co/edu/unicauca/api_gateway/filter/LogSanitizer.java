package co.edu.unicauca.api_gateway.filter;

import java.util.regex.Pattern;

/**
 * Utilidades para evitar inyección de logs (CRLF) y validar el formato del
 * Correlation ID que envía el cliente.
 */
final class LogSanitizer {

    /** Letras, números y guion; máximo 64 caracteres. */
    private static final Pattern CORRELATION_ID = Pattern.compile("[A-Za-z0-9-]{1,64}");

    private LogSanitizer() {
    }

    static String sanitize(String value) {
        if (value == null) {
            return "null";
        }
        return value.replace('\n', '_').replace('\r', '_').replace('\t', '_');
    }

    static boolean isValidCorrelationId(String value) {
        return value != null && CORRELATION_ID.matcher(value).matches();
    }
}
