package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import co.edu.unicauca.community_service.config.VisitorTokenProperties;
import org.junit.jupiter.api.Test;

class VisitorInvitationCryptoTests {
    private static final String KEY = Base64.getEncoder().encodeToString(
            "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.US_ASCII));
    private static final String TOKEN = "AAAAAAAAAAAAAAAAAAAAAA";

    @Test
    void generatesSecureBase64UrlTokensWithApprovedEntropyAndLength() {
        VisitorInvitationTokenGenerator generator = new VisitorInvitationTokenGenerator();
        Set<String> values = new HashSet<>();
        for (int i = 0; i < 256; i++) {
            String token = generator.generate();
            assertThat(token).matches("[A-Za-z0-9_-]{22}");
            assertThat(Base64.getUrlDecoder().decode(token)).hasSize(16);
            values.add(token);
        }
        assertThat(values).hasSizeGreaterThan(250);
    }

    @Test
    void hashesExactTokenBytesAsLowercaseSha256() {
        VisitorInvitationTokenHasher hasher = new VisitorInvitationTokenHasher();
        String hash = "8a5bdb4cc15164126c6ef2668de9dd240d299ce6397a42c95a9411b93d080ed8";
        assertThat(hasher.hash(TOKEN)).isEqualTo(hash).matches("[0-9a-f]{64}");
        assertThat(hasher.matches(TOKEN, hash)).isTrue();
        assertThat(hasher.matches(TOKEN, "a".repeat(64))).isFalse();
        assertThatThrownBy(() -> hasher.hash("short"))
                .isInstanceOf(IllegalArgumentException.class);
        for (String invalidHash : new String[] {null, "a".repeat(63), "A".repeat(64)}) {
            assertThatThrownBy(() -> hasher.matches(TOKEN, invalidHash))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void aesGcmRoundTripUsesUniqueIvAuthenticatedInvitationIdAndDefensiveCopies() {
        VisitorInvitationTokenCipher cipher = cipher(KEY, 1);
        UUID invitationId = UUID.randomUUID();

        var first = cipher.encrypt(invitationId, TOKEN);
        var second = cipher.encrypt(invitationId, TOKEN);

        assertThat(first.iv()).hasSize(12).isNotEqualTo(second.iv());
        assertThat(first.ciphertext()).hasSize(38).isNotEqualTo(second.ciphertext());
        assertThat(first.keyVersion()).isEqualTo(1);
        assertThat(new String(first.ciphertext(), StandardCharsets.US_ASCII)).doesNotContain(TOKEN);
        assertThat(cipher.decrypt(invitationId, first.ciphertext(), first.iv(), first.keyVersion())).isEqualTo(TOKEN);

        byte[] exportedIv = first.iv();
        exportedIv[0] ^= 1;
        assertThat(cipher.decrypt(invitationId, first.ciphertext(), first.iv(), first.keyVersion())).isEqualTo(TOKEN);

        assertThatThrownBy(() -> cipher.decrypt(UUID.randomUUID(), first.ciphertext(), first.iv(), 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("No fue posible descifrar el token de visitante");

        byte[] altered = first.ciphertext();
        altered[0] ^= 1;
        assertThatThrownBy(() -> cipher.decrypt(invitationId, altered, first.iv(), 1))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt(invitationId, first.ciphertext(), first.iv(), 2))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Versión de clave de visitante no disponible");
    }

    @Test
    void encryptedTokenUsesArrayContentForEqualityAndRedactsSensitiveMaterial() {
        byte[] ciphertext = {1, 2, 3};
        byte[] iv = {4, 5, 6};
        var token = new VisitorInvitationTokenCipher.EncryptedToken(ciphertext, iv, 1);
        var sameContent = new VisitorInvitationTokenCipher.EncryptedToken(
                Arrays.copyOf(ciphertext, ciphertext.length), Arrays.copyOf(iv, iv.length), 1);
        var differentCiphertext = new VisitorInvitationTokenCipher.EncryptedToken(
                new byte[] {1, 2, 4}, iv, 1);
        var differentIv = new VisitorInvitationTokenCipher.EncryptedToken(
                ciphertext, new byte[] {4, 5, 7}, 1);

        assertThat(token).isEqualTo(sameContent);
        assertThat(token.hashCode()).isEqualTo(sameContent.hashCode());
        assertThat(token).isNotEqualTo(differentCiphertext).isNotEqualTo(differentIv);
        assertThat(token.toString())
                .isEqualTo("EncryptedToken[keyVersion=1, ciphertext=<redacted>, iv=<redacted>]")
                .doesNotContain(Arrays.toString(ciphertext), Arrays.toString(iv), TOKEN);
    }

    @Test
    void rejectsMissingNonCanonicalAndNonAes256Keys() {
        for (String invalid : Arrays.asList("", "not-base64", Base64.getEncoder().encodeToString(new byte[31]),
                Base64.getEncoder().encodeToString(new byte[33]), KEY.replace("=", ""))) {
            assertThatThrownBy(() -> cipher(invalid, 1))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Configuración de cifrado del token de visitante inválida");
        }
        assertThatThrownBy(() -> cipher(KEY, 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Versión de clave de visitante inválida");
        assertThatThrownBy(() -> cipher(KEY, 2))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Versión de clave de visitante inválida");
    }

    private VisitorInvitationTokenCipher cipher(String key, int version) {
        return new VisitorInvitationTokenCipher(new VisitorTokenProperties(key, version), new SecureRandom());
    }
}
