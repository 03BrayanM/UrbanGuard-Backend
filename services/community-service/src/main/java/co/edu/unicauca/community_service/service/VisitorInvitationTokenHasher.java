package co.edu.unicauca.community_service.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import org.springframework.stereotype.Component;

@Component
public class VisitorInvitationTokenHasher {

    public String hash(String token) {
        validateToken(token);
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 no está disponible", ex);
        }
    }

    static void validateToken(String token) {
        if (token == null || token.length() != VisitorInvitationTokenGenerator.TOKEN_LENGTH
                || !token.matches("[A-Za-z0-9_-]{22}")) {
            throw new IllegalArgumentException("Formato de token de visitante inválido");
        }
    }
}
