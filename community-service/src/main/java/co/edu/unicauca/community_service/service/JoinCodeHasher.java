package co.edu.unicauca.community_service.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class JoinCodeHasher {
    private final SecretKeySpec key;

    public JoinCodeHasher(@Value("${app.join-code.hmac-secret}") String encodedSecret) {
        byte[] secret;
        try {
            secret = Base64.getDecoder().decode(encodedSecret);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("Configuración HMAC del código de vinculación inválida");
        }
        if (secret.length < 32) {
            throw new IllegalStateException("La clave HMAC del código de vinculación requiere al menos 32 bytes");
        }
        this.key = new SecretKeySpec(secret, "HmacSHA256");
    }

    public String hash(String code) {
        String normalized = code.toUpperCase(Locale.ROOT);
        if (normalized.length() != 6 || normalized.chars().anyMatch(c -> JoinCodeGenerator.ALPHABET.indexOf(c) < 0)) {
            throw new IllegalArgumentException("Formato de código de vinculación inválido");
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(normalized.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("No fue posible proteger el código de vinculación", ex);
        }
    }
}
