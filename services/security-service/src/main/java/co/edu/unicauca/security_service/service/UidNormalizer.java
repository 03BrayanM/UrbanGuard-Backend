package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.exception.CheckpointApiException;

import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class UidNormalizer {
    private static final Set<Integer> SUPPORTED_BYTES = Set.of(4, 7, 10);

    public String normalize(String input) {
        if (input == null || input.isEmpty()) throw invalid();
        String hex;
        if (input.indexOf(':') >= 0 || input.indexOf('-') >= 0) {
            char separator = input.indexOf(':') >= 0 ? ':' : '-';
            if (input.indexOf(separator == ':' ? '-' : ':') >= 0) throw invalid();
            String[] bytes = input.split(java.util.regex.Pattern.quote(String.valueOf(separator)), -1);
            if (bytes.length < 2) throw invalid();
            StringBuilder result = new StringBuilder();
            for (String value : bytes) {
                if (!value.matches("[0-9a-fA-F]{2}")) throw invalid();
                result.append(value);
            }
            hex = result.toString();
        } else {
            hex = input;
            if (!hex.matches("[0-9a-fA-F]+") || (hex.length() & 1) != 0) throw invalid();
        }
        if (hex.length() > 64 || !SUPPORTED_BYTES.contains(hex.length() / 2)) throw invalid();
        return hex.toUpperCase(Locale.ROOT);
    }

    private CheckpointApiException invalid() {
        return new CheckpointApiException(HttpStatus.BAD_REQUEST, "UID inválido");
    }
}
