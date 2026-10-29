package co.edu.unicauca.community_service.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import co.edu.unicauca.community_service.dto.request.CreatePqrsRequest;
import org.springframework.stereotype.Component;

@Component
public class PqrsFingerprint {
    public String hash(CreatePqrsRequest request) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update((byte) 1); // Version of the canonical representation.
            field(digest, request.type().name());
            field(digest, request.subject());
            field(digest, request.description());
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 no disponible", ex);
        }
    }

    private void field(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }
}
