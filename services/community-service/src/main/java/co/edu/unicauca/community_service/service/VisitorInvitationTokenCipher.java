package co.edu.unicauca.community_service.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import co.edu.unicauca.community_service.config.VisitorTokenProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class VisitorInvitationTokenCipher {
    static final int IV_BYTES = 12;
    static final int TAG_BITS = 128;
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final String AAD_PREFIX = "UG-VISITOR-TOKEN:v1:";

    private final SecretKeySpec key;
    private final int keyVersion;
    private final SecureRandom random;

    @Autowired
    public VisitorInvitationTokenCipher(VisitorTokenProperties properties) {
        this(properties, new SecureRandom());
    }

    VisitorInvitationTokenCipher(VisitorTokenProperties properties, SecureRandom random) {
        this.key = decodeKey(properties.encryptionKey());
        if (properties.encryptionKeyVersion() != 1) {
            throw new IllegalStateException("Versión de clave de visitante inválida");
        }
        this.keyVersion = properties.encryptionKeyVersion();
        this.random = random;
    }

    public EncryptedToken encrypt(UUID invitationId, String token) {
        VisitorInvitationTokenHasher.validateToken(token);
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad(invitationId));
            byte[] ciphertext = cipher.doFinal(token.getBytes(StandardCharsets.US_ASCII));
            return new EncryptedToken(ciphertext, iv, keyVersion);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("No fue posible cifrar el token de visitante", ex);
        }
    }

    public String decrypt(UUID invitationId, byte[] ciphertext, byte[] iv, int encryptionKeyVersion) {
        if (encryptionKeyVersion != keyVersion) {
            throw new IllegalStateException("Versión de clave de visitante no disponible");
        }
        if (iv == null || iv.length != IV_BYTES || ciphertext == null) {
            throw new IllegalStateException("Datos cifrados de visitante inválidos");
        }
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad(invitationId));
            String token = new String(cipher.doFinal(ciphertext), StandardCharsets.US_ASCII);
            VisitorInvitationTokenHasher.validateToken(token);
            return token;
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("No fue posible descifrar el token de visitante", ex);
        }
    }

    private static SecretKeySpec decodeKey(String encoded) {
        try {
            byte[] decoded = Base64.getDecoder().decode(encoded);
            if (decoded.length != 32 || !Base64.getEncoder().encodeToString(decoded).equals(encoded)) {
                throw new IllegalArgumentException();
            }
            return new SecretKeySpec(decoded, "AES");
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new IllegalStateException("Configuración de cifrado del token de visitante inválida");
        }
    }

    private static byte[] aad(UUID invitationId) {
        return (AAD_PREFIX + invitationId).getBytes(StandardCharsets.US_ASCII);
    }

    public record EncryptedToken(byte[] ciphertext, byte[] iv, int keyVersion) {
        public EncryptedToken {
            ciphertext = Arrays.copyOf(ciphertext, ciphertext.length);
            iv = Arrays.copyOf(iv, iv.length);
        }

        @Override
        public byte[] ciphertext() {
            return Arrays.copyOf(ciphertext, ciphertext.length);
        }

        @Override
        public byte[] iv() {
            return Arrays.copyOf(iv, iv.length);
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof EncryptedToken that)) {
                return false;
            }
            return keyVersion == that.keyVersion
                    && Arrays.equals(ciphertext, that.ciphertext)
                    && Arrays.equals(iv, that.iv);
        }

        @Override
        public int hashCode() {
            int result = Arrays.hashCode(ciphertext);
            result = 31 * result + Arrays.hashCode(iv);
            return 31 * result + Integer.hashCode(keyVersion);
        }

        @Override
        public String toString() {
            return "EncryptedToken[keyVersion=" + keyVersion
                    + ", ciphertext=<redacted>, iv=<redacted>]";
        }
    }
}
