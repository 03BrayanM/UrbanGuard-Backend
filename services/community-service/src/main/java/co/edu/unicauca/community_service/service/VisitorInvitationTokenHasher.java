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
        return HexFormat.of().formatHex(digest(token));
    }

    public boolean matches(String token, String expectedHash) {
        validateToken(token);
        if (expectedHash == null || !expectedHash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Formato de hash de visitante inválido");
        }
        return MessageDigest.isEqual(digest(token), HexFormat.of().parseHex(expectedHash));
    }

    private byte[] digest(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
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
