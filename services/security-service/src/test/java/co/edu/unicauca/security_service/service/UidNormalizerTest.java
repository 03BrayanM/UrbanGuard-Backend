package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.exception.CheckpointApiException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.junit.jupiter.api.Test;

class UidNormalizerTest {
    private final UidNormalizer normalizer = new UidNormalizer();

    @Test
    void acceptsSupportedLengthsAndPreservesLeadingZeros() {
        assertThat(normalizer.normalize("04:63:22:e3:3f:02:89")).isEqualTo("046322E33F0289");
        assertThat(normalizer.normalize("04-63-22-E3-3F-02-89")).isEqualTo("046322E33F0289");
        assertThat(normalizer.normalize("00010203")).isEqualTo("00010203");
        assertThat(normalizer.normalize("00010203040506070809")).isEqualTo("00010203040506070809");
    }

    @Test
    void rejectsMalformedAndUnsupportedUids() {
        for (String input : new String[] {"", "0", "0x01020304", "01:02-03:04", "01:02:03:",
                "01:2:03:04", "01 02 03 04", "0102030G", "0102030405", "A".repeat(66)}) {
            assertThatThrownBy(() -> normalizer.normalize(input)).isInstanceOf(CheckpointApiException.class);
        }
        assertThatThrownBy(() -> normalizer.normalize(null)).isInstanceOf(CheckpointApiException.class);
    }
}
