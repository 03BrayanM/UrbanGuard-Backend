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

    @Test void listUsesConstantQueriesAndBindsOptionalFilters() {
        var db = mock(JdbcTemplate.class);
        var repository = new PatrolReportRepository(db, mock(PatrolReportJpaRepository.class),
                mock(PatrolReportOutboxJpaRepository.class), mock(PatrolReportRequestJpaRepository.class));
        UUID complex = UUID.randomUUID();
        UUID guard = UUID.randomUUID();
        UUID execution = UUID.randomUUID();
        Instant from = Instant.parse("2026-10-23T00:00:00Z");
        Instant to = Instant.parse("2026-10-24T00:00:00Z");

        repository.list(complex, null, null, from, to);
        verify(db).query(eq("SELECT * FROM patrol_reports WHERE complex_id=? AND reported_at>=? AND reported_at<? ORDER BY reported_at DESC,id DESC"),
                any(RowMapper.class), eq(complex), eq(Timestamp.from(from)), eq(Timestamp.from(to)));
        repository.list(complex, guard, null, from, to);
        verify(db).query(eq("SELECT * FROM patrol_reports WHERE complex_id=? AND reported_at>=? AND reported_at<? AND guard_id=? ORDER BY reported_at DESC,id DESC"),
                any(RowMapper.class), eq(complex), eq(Timestamp.from(from)), eq(Timestamp.from(to)), eq(guard));
        repository.list(complex, null, execution, from, to);
        verify(db).query(eq("SELECT * FROM patrol_reports WHERE complex_id=? AND reported_at>=? AND reported_at<? AND execution_id=? ORDER BY reported_at DESC,id DESC"),
                any(RowMapper.class), eq(complex), eq(Timestamp.from(from)), eq(Timestamp.from(to)), eq(execution));
        repository.list(complex, guard, execution, from, to);
        verify(db).query(eq("SELECT * FROM patrol_reports WHERE complex_id=? AND reported_at>=? AND reported_at<? AND guard_id=? AND execution_id=? ORDER BY reported_at DESC,id DESC"),
                any(RowMapper.class), eq(complex), eq(Timestamp.from(from)), eq(Timestamp.from(to)), eq(guard), eq(execution));
    }
}
