package co.edu.unicauca.security_service.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class PatrolJdbcRepositorySchedulingTest {
    @Test
    void exposesOccurrenceMaintenanceAndGuardHistoryQueries() {
        JdbcTemplate db = mock(JdbcTemplate.class);
        doReturn(List.of()).when(db).query(anyString(), any(RowMapper.class), any(Object[].class));
        PatrolJdbcRepository repository = new PatrolJdbcRepository(db);
        UUID occurrenceId = UUID.randomUUID();
        UUID routeId = UUID.randomUUID();
        UUID complexId = UUID.randomUUID();
        UUID guardId = UUID.randomUUID();
        Instant now = Instant.parse("2026-10-19T12:00:00Z");

        repository.deleteOccurrence(occurrenceId);
        repository.updateOccurrenceRouteName(occurrenceId, "Updated route");
        repository.deleteOccurrencePoints(occurrenceId);
        repository.deleteUnstartedForRoute(routeId, now);
        var executions = repository.executionsForGuard(complexId, guardId, 20);

        org.assertj.core.api.Assertions.assertThat(executions).isEmpty();
        verify(db).update("DELETE FROM patrol_occurrences WHERE id=?", occurrenceId);
        verify(db).update("UPDATE patrol_occurrences SET route_name_snapshot=? WHERE id=?",
                "Updated route", occurrenceId);
        verify(db).update("DELETE FROM occurrence_checkpoints WHERE occurrence_id=?", occurrenceId);
        verify(db).update(org.mockito.ArgumentMatchers.contains("DELETE FROM patrol_occurrences o"),
                eq(routeId), eq(java.sql.Timestamp.from(now)));
        verify(db).query(org.mockito.ArgumentMatchers.contains("WHERE complex_id=? AND guard_id=?"),
                any(RowMapper.class), eq(complexId), eq(guardId), eq(20));
    }
}
