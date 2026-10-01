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
        assertThat(hasher.hash(TOKEN))
                .isEqualTo("8a5bdb4cc15164126c6ef2668de9dd240d299ce6397a42c95a9411b93d080ed8")
                .matches("[0-9a-f]{64}");
        assertThatThrownBy(() -> hasher.hash("short"))
                .isInstanceOf(IllegalArgumentException.class);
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
