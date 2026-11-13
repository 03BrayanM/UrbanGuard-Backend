package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.exception.PatrolApiException;
import co.edu.unicauca.security_service.repository.PatrolShiftRepository;
import co.edu.unicauca.security_service.repository.PatrolShiftRepository.RoundFacts;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PatrolShiftServiceTest {
    private static final UUID COMPLEX = UUID.randomUUID();
    private static final UUID GUARD = UUID.randomUUID();
    private static final LocalDate SHIFT_DATE = LocalDate.of(2026, 10, 30);
    private static final Instant NOW = Instant.parse("2026-10-31T11:00:00Z");

    @Test
    void groupsEarlyMorningOccurrencesIntoThePreviousNightShift() {
        PatrolShiftRepository repository = mock(PatrolShiftRepository.class);
        when(repository.range(eq(COMPLEX), any(), any())).thenReturn(List.of(
                round("2026-10-30T12:00:00Z", GUARD, "2026-10-30T13:00:00Z",
                        "2026-10-30T13:00:00Z", 4, 4, null),
                round("2026-10-31T08:00:00Z", GUARD, "2026-10-31T08:01:00Z",
                        null, 2, 1, null)));
        PatrolShiftService service = service(repository);

        var result = service.list(COMPLEX, SHIFT_DATE, SHIFT_DATE, null, false);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).shiftType()).isEqualTo("NIGHT");
        assertThat(result.get(0).date()).isEqualTo(SHIFT_DATE);
        assertThat(result.get(0).expectedRounds()).isEqualTo(1);
        assertThat(result.get(0).completedRounds()).isZero();
        assertThat(result.get(0).pointsScanned()).isEqualTo(1);
        assertThat(result.get(0).goalMet()).isFalse();
        assertThat(result.get(1).shiftType()).isEqualTo("DAY");
        assertThat(result.get(1).completedRounds()).isEqualTo(1);
        assertThat(result.get(1).goalMet()).isTrue();
    }

    @Test
    void detailReturnsRoundStatusAndReasonUsingTheShiftWindow() {
        PatrolShiftRepository repository = mock(PatrolShiftRepository.class);
        when(repository.range(eq(COMPLEX), any(), any())).thenReturn(List.of(
                round("2026-10-31T08:00:00Z", null, null, null, 2, 0, null)));
        PatrolShiftService service = service(repository);

        var detail = service.detail(COMPLEX, "NIGHT", SHIFT_DATE);

        assertThat(detail.status()).isEqualTo("CLOSED");
        assertThat(detail.expectedRounds()).isEqualTo(1);
        assertThat(detail.completedRounds()).isZero();
        assertThat(detail.goalMet()).isFalse();
        assertThat(detail.rounds()).singleElement().satisfies(round -> {
            assertThat(round.status()).isEqualTo("INCOMPLETE");
            assertThat(round.reason()).isEqualTo("NOT_PERFORMED");
            assertThat(round.guard()).isNull();
            assertThat(round.occurrenceId()).isNotNull();
        });
    }

    @Test
    void detailIncludesIncidentsOnlyWithTheirOccurrence() {
        PatrolShiftRepository repository = mock(PatrolShiftRepository.class);
        RoundFacts expected = round("2026-10-31T08:00:00Z", GUARD,
                "2026-10-31T08:01:00Z", null, 2, 1, null);
        when(repository.range(eq(COMPLEX), any(), any())).thenReturn(List.of(expected));
        when(repository.incidents(eq(COMPLEX), any())).thenReturn(List.of(
                new PatrolShiftRepository.IncidentFacts(expected.occurrenceId(), UUID.randomUUID(),
                        "SECURITY", "Puerta abierta", Instant.parse("2026-10-31T08:10:00Z"),
                        "Ana Guard")));

        var detail = service(repository).detail(COMPLEX, "NIGHT", SHIFT_DATE);

        assertThat(detail.rounds()).singleElement().satisfies(round -> {
            assertThat(round.incidents()).singleElement().satisfies(incident -> {
                assertThat(incident.category()).isEqualTo("SECURITY");
                assertThat(incident.description()).isEqualTo("Puerta abierta");
                assertThat(incident.guardName()).isEqualTo("Ana Guard");
            });
        });
    }

    @Test
    void detailWithoutScheduledRoundsReturnsNotFound() {
        PatrolShiftRepository repository = mock(PatrolShiftRepository.class);
        when(repository.range(eq(COMPLEX), any(), any())).thenReturn(List.of());

        assertThatThrownBy(() -> service(repository).detail(COMPLEX, "NIGHT", SHIFT_DATE))
                .isInstanceOf(PatrolApiException.class)
                .hasMessage("Turno no encontrado");
        verify(repository, never()).incidents(eq(COMPLEX), any());
    }

    @Test
    void listCanFilterToClosedIncompleteShifts() {
        PatrolShiftRepository repository = mock(PatrolShiftRepository.class);
        when(repository.range(eq(COMPLEX), any(), any())).thenReturn(List.of(
                round("2026-10-30T12:00:00Z", GUARD, "2026-10-30T13:00:00Z",
                        "2026-10-30T13:00:00Z", 4, 3, "POINTS_MISSING"),
                round("2026-10-31T08:00:00Z", GUARD, "2026-10-31T09:00:00Z",
                        "2026-10-31T09:00:00Z", 2, 2, null)));

        var result = service(repository).list(COMPLEX, SHIFT_DATE, SHIFT_DATE, null, true);

        assertThat(result).singleElement().satisfies(summary -> {
            assertThat(summary.shiftType()).isEqualTo("DAY");
            assertThat(summary.goalMet()).isFalse();
        });
    }

    @Test
    void listFiltersByPendingOrClosedStatus() {
        PatrolShiftRepository repository = mock(PatrolShiftRepository.class);
        when(repository.range(eq(COMPLEX), any(), any())).thenReturn(List.of(
                round("2026-10-30T12:00:00Z", GUARD, "2026-10-30T13:00:00Z",
                        "2026-10-30T13:00:00Z", 4, 4, null),
                round("2026-10-31T12:00:00Z", GUARD, null, null, 2, 0, null)));

        var pending = service(repository).list(COMPLEX, SHIFT_DATE,
                SHIFT_DATE.plusDays(1), null, false, "PENDING");
        var closed = service(repository).list(COMPLEX, SHIFT_DATE,
                SHIFT_DATE.plusDays(1), null, false, "CLOSED");

        assertThat(pending).singleElement().satisfies(summary -> {
            assertThat(summary.status()).isEqualTo("PENDING");
            assertThat(summary.date()).isEqualTo(SHIFT_DATE.plusDays(1));
        });
        assertThat(closed).singleElement().satisfies(summary ->
                assertThat(summary.status()).isEqualTo("CLOSED"));
    }

    @Test
    void rejectsUnknownShiftStatus() {
        PatrolShiftRepository repository = mock(PatrolShiftRepository.class);

        assertThatThrownBy(() -> service(repository).list(
                COMPLEX, SHIFT_DATE, SHIFT_DATE, null, false, "UNKNOWN"))
                .isInstanceOf(PatrolApiException.class)
                .hasMessage("Estado de turno inválido");
        verify(repository, never()).range(eq(COMPLEX), any(), any());
    }

    @Test
    void guardSummaryAggregatesRoundsShiftsAndRoutes() {
        PatrolShiftRepository repository = mock(PatrolShiftRepository.class);
        when(repository.guardName(COMPLEX, GUARD)).thenReturn(Optional.of("Ana Guard"));
        when(repository.range(eq(COMPLEX), any(), any())).thenReturn(List.of(
                round("2026-10-30T12:00:00Z", GUARD, "2026-10-30T12:20:00Z",
                        "2026-10-30T12:20:00Z", 2, 2, null),
                round("2026-10-30T14:00:00Z", GUARD, "2026-10-30T14:20:00Z",
                        "2026-10-30T14:20:00Z", 2, 2, null),
                round("2026-10-31T08:00:00Z", GUARD, "2026-10-31T08:20:00Z",
                        "2026-10-31T08:20:00Z", 2, 2, null)));

        var summary = service(repository).guardSummary(COMPLEX, GUARD, SHIFT_DATE, SHIFT_DATE);

        assertThat(summary.guardName()).isEqualTo("Ana Guard");
        assertThat(summary.roundsPerformed()).isEqualTo(3);
        assertThat(summary.shiftsWithParticipation()).isEqualTo(2);
        assertThat(summary.averageRoundsPerShift()).isEqualTo(1.5);
        assertThat(summary.routes()).containsExactly("Route");
    }

    @Test
    void rejectsInvalidDateRangesBeforeQueryingRepository() {
        PatrolShiftRepository repository = mock(PatrolShiftRepository.class);

        assertThatThrownBy(() -> service(repository).list(COMPLEX, SHIFT_DATE,
                SHIFT_DATE.plusDays(31), null, false))
                .isInstanceOf(PatrolApiException.class)
                .hasMessage("Rango de fechas inválido");
        verify(repository, never()).range(eq(COMPLEX), any(), any());
    }

    @Test
    void doesNotReportAnEmptyCheckpointSnapshotAsCompliant() {
        PatrolShiftRepository repository = mock(PatrolShiftRepository.class);
        when(repository.range(eq(COMPLEX), any(), any())).thenReturn(List.of(
                round("2026-10-30T12:00:00Z", null, null, null, 0, 0, null)));

        assertThatThrownBy(() -> service(repository).list(COMPLEX, SHIFT_DATE, SHIFT_DATE, null, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Snapshot de cumplimiento inconsistente");
    }

    private static PatrolShiftService service(PatrolShiftRepository repository) {
        return new PatrolShiftService(repository, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static RoundFacts round(String scheduledAt, UUID guardId, String startedAt,
            String completedAt, int pointsExpected, int pointsScanned, String completionReason) {
        Instant scheduled = Instant.parse(scheduledAt);
        return new RoundFacts(UUID.randomUUID(), COMPLEX, UUID.randomUUID(), "Route",
                scheduled, scheduled.minusSeconds(600), scheduled.plusSeconds(10_800),
                guardId, instant(startedAt), instant(completedAt), completionReason,
                guardId == null ? null : "Ana Guard", pointsExpected, pointsScanned);
    }

    private static Instant instant(String value) {
        return value == null ? null : Instant.parse(value);
    }
}
