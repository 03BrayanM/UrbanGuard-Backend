package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.dto.response.PatrolOccurrenceView;
import co.edu.unicauca.security_service.entity.PatrolExecution;
import co.edu.unicauca.security_service.entity.PatrolOccurrence;
import co.edu.unicauca.security_service.repository.PatrolJdbcRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PatrolExecutionHistoryTest {
    private static final Instant NOW = Instant.parse("2026-10-19T12:00:00Z");

    @Test
    void mapsGuardHistoryToExecutionViews() {
        PatrolJdbcRepository db = mock(PatrolJdbcRepository.class);
        PatrolOccurrenceStore occurrences = mock(PatrolOccurrenceStore.class);
        UUID complexId = UUID.randomUUID();
        UUID guardId = UUID.randomUUID();
        PatrolExecution execution = execution(complexId, guardId);
        PatrolOccurrence occurrence = occurrence(complexId, execution);
        PatrolOccurrenceView occurrenceView = new PatrolOccurrenceView(occurrence.id(), occurrence.routeId(),
                occurrence.routeName(), occurrence.scheduledAt(), occurrence.earliestStartAt(),
                occurrence.deadlineAt(), 0, "COMPLETED", false, execution.id(), NOW);
        when(db.executionsForGuard(complexId, guardId, 20)).thenReturn(List.of(execution));
        when(db.occurrence(complexId, execution.occurrenceId(), false)).thenReturn(Optional.of(occurrence));
        when(db.points(occurrence.id())).thenReturn(List.of());
        when(db.scans(execution.id())).thenReturn(List.of());
        when(occurrences.view(occurrence, execution, NOW, guardId)).thenReturn(occurrenceView);

        var result = store(db, occurrences).mine(complexId, guardId);

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().executionId()).isEqualTo(execution.id());
        assertThat(result.getFirst().status()).isEqualTo("COMPLETED");
    }

    @Test
    void rejectsHistoryEntriesWithoutTheirOccurrence() {
        PatrolJdbcRepository db = mock(PatrolJdbcRepository.class);
        UUID complexId = UUID.randomUUID();
        UUID guardId = UUID.randomUUID();
        PatrolExecution execution = execution(complexId, guardId);
        when(db.executionsForGuard(complexId, guardId, 20)).thenReturn(List.of(execution));
        when(db.occurrence(complexId, execution.occurrenceId(), false)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> store(db, mock(PatrolOccurrenceStore.class)).mine(complexId, guardId))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("La ejecución no tiene una ocurrencia asociada");
    }

    private static PatrolExecutionStore store(PatrolJdbcRepository db, PatrolOccurrenceStore occurrences) {
        return new PatrolExecutionStore(db, occurrences, mock(UidNormalizer.class),
                Clock.fixed(NOW, ZoneOffset.UTC), mock(ObjectMapper.class), java.util.Optional.empty(),
                java.util.Optional.empty(), java.util.Optional.empty());
    }

    private static PatrolExecution execution(UUID complexId, UUID guardId) {
        return new PatrolExecution(UUID.randomUUID(), UUID.randomUUID(), complexId, guardId,
                NOW.minusSeconds(60), NOW, "COMPLETED");
    }

    private static PatrolOccurrence occurrence(UUID complexId, PatrolExecution execution) {
        return new PatrolOccurrence(execution.occurrenceId(), complexId, UUID.randomUUID(), "Route",
                NOW.minusSeconds(3600), NOW.minusSeconds(4200), NOW.plusSeconds(7200),
                NOW.minusSeconds(4000), UUID.randomUUID());
    }
}
