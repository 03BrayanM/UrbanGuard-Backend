package co.edu.unicauca.security_service.repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class PatrolReportRepositoryTest {
    @Test void staleClaimRequiresBothTimeBoundariesBeforeAccessingDatabase() {
        var db = mock(JdbcTemplate.class);
        var repository = new PatrolReportRepository(db, mock(PatrolReportJpaRepository.class),
                mock(PatrolReportOutboxJpaRepository.class), mock(PatrolReportRequestJpaRepository.class));
        Instant now = Instant.parse("2026-10-23T16:00:00Z");

        assertThatNullPointerException()
                .isThrownBy(() -> repository.claimStale(UUID.randomUUID(), null, now.plusSeconds(120)))
                .withMessage("now");
        assertThatNullPointerException()
                .isThrownBy(() -> repository.claimStale(UUID.randomUUID(), now, null))
                .withMessage("until");
        verifyNoInteractions(db);

        UUID token = UUID.randomUUID();
        Instant until = now.plusSeconds(120);
        repository.claimStale(token, now, until);
        verify(db).query(anyString(), any(RowMapper.class), eq(Timestamp.from(now)),
                eq(Timestamp.from(now.minusSeconds(60))), eq(token), eq(Timestamp.from(until)));
    }
}
