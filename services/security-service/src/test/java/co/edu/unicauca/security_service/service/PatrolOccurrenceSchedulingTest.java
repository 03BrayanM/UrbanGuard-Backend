package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.dto.request.CreatePatrolBatchRequest;
import co.edu.unicauca.security_service.entity.Checkpoint;
import co.edu.unicauca.security_service.entity.PatrolOccurrence;
import co.edu.unicauca.security_service.entity.PatrolRoute;
import co.edu.unicauca.security_service.entity.PatrolRouteSchedule;
import co.edu.unicauca.security_service.entity.RouteCheckpoint;
import co.edu.unicauca.security_service.exception.PatrolApiException;
import co.edu.unicauca.security_service.repository.CheckpointRepository;
import co.edu.unicauca.security_service.repository.PatrolJdbcRepository;
import co.edu.unicauca.security_service.repository.PatrolRouteRepository;
import co.edu.unicauca.security_service.repository.RouteCheckpointRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PatrolOccurrenceSchedulingTest {
    private static final Instant NOW = Instant.parse("2026-10-19T12:00:00Z");
    private static final LocalDate WEEK = LocalDate.parse("2026-10-19");

    @Test
    void schedulesFutureOccurrencesAcrossTheRequestedHorizon() {
        PatrolJdbcRepository db = mock(PatrolJdbcRepository.class);
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        RouteCheckpointRepository links = mock(RouteCheckpointRepository.class);
        CheckpointRepository checkpoints = mock(CheckpointRepository.class);
        PatrolRoute route = route();
        Checkpoint checkpoint = checkpoint(route.complexId);
        when(db.allForUpdate(route.complexId)).thenReturn(List.of());
        when(db.points(any())).thenReturn(List.of());
        when(routes.findByIdAndComplexId(route.id, route.complexId)).thenReturn(Optional.of(route));
        when(links.findByRouteIdOrderByPositionAsc(route.id))
                .thenReturn(List.of(new RouteCheckpoint(route.id, checkpoint.id, route.complexId, 1)));
        when(checkpoints.findLockedByIdAndComplexId(checkpoint.id, route.complexId))
                .thenReturn(Optional.of(checkpoint));
        PatrolOccurrenceStore store = store(db, routes, links, checkpoints);

        store.ensureScheduled(route, List.of(new PatrolRouteSchedule(route.id, route.complexId,
                LocalTime.of(8, 0), "1")), 4);

        verify(db, times(4)).insert(any(PatrolOccurrence.class));
        verify(db, times(4)).insertPoint(any(), eq(route.complexId), eq(checkpoint.id), eq(1), eq(checkpoint.name));
    }

    @Test
    void schedulesNewRouteInsideAnotherRoundsOpenWindowWithoutShorteningIt() {
        PatrolJdbcRepository db = mock(PatrolJdbcRepository.class);
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        RouteCheckpointRepository links = mock(RouteCheckpointRepository.class);
        CheckpointRepository checkpoints = mock(CheckpointRepository.class);
        PatrolRoute route = route();
        Checkpoint checkpoint = checkpoint(route.complexId);
        Instant now = Instant.parse("2026-10-19T14:47:00Z");
        Instant openScheduledAt = Instant.parse("2026-10-19T13:00:00Z");
        PatrolOccurrence open = new PatrolOccurrence(UUID.randomUUID(), route.complexId, UUID.randomUUID(),
                "Existing route", openScheduledAt, openScheduledAt.minusSeconds(600),
                Instant.parse("2026-10-19T16:00:00Z"), NOW, route.createdBy);
        when(db.allForUpdate(route.complexId)).thenReturn(List.of(open));
        when(db.points(any())).thenReturn(List.of());
        when(routes.findByIdAndComplexId(route.id, route.complexId)).thenReturn(Optional.of(route));
        when(links.findByRouteIdOrderByPositionAsc(route.id))
                .thenReturn(List.of(new RouteCheckpoint(route.id, checkpoint.id, route.complexId, 1)));
        when(checkpoints.findLockedByIdAndComplexId(checkpoint.id, route.complexId))
                .thenReturn(Optional.of(checkpoint));

        new PatrolOccurrenceStore(db, routes, links, checkpoints, Clock.fixed(now, ZoneOffset.UTC))
                .ensureScheduled(route,
                        List.of(new PatrolRouteSchedule(route.id, route.complexId, LocalTime.of(10, 0), "1")), 4);

        verify(db, times(4)).insert(any(PatrolOccurrence.class));
        verify(db).insert(org.mockito.ArgumentMatchers.argThat(occurrence ->
                occurrence.scheduledAt().equals(Instant.parse("2026-10-19T15:00:00Z"))));
        verify(db, never()).deadline(eq(open.id()), any());
    }

    @Test
    void refreshesSnapshotInsteadOfDuplicatingAnUnstartedOccurrence() {
        PatrolJdbcRepository db = mock(PatrolJdbcRepository.class);
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        RouteCheckpointRepository links = mock(RouteCheckpointRepository.class);
        CheckpointRepository checkpoints = mock(CheckpointRepository.class);
        PatrolRoute route = route();
        route.name = "Renamed route";
        Checkpoint checkpoint = checkpoint(route.complexId);
        Instant scheduledAt = Instant.parse("2026-10-19T13:00:00Z");
        PatrolOccurrence existing = new PatrolOccurrence(UUID.randomUUID(), route.complexId, route.id,
                "Old name", scheduledAt, scheduledAt.minusSeconds(600), scheduledAt.plusSeconds(10800),
                NOW, route.createdBy);
        when(db.allForUpdate(route.complexId)).thenReturn(List.of(existing));
        when(db.byOccurrence(existing.id())).thenReturn(Optional.empty());
        when(routes.findByIdAndComplexId(route.id, route.complexId)).thenReturn(Optional.of(route));
        when(links.findByRouteIdOrderByPositionAsc(route.id))
                .thenReturn(List.of(new RouteCheckpoint(route.id, checkpoint.id, route.complexId, 1)));
        when(checkpoints.findLockedByIdAndComplexId(checkpoint.id, route.complexId))
                .thenReturn(Optional.of(checkpoint));

        store(db, routes, links, checkpoints).create(route.complexId, route.createdBy,
                batch(route, WEEK, List.of(entry(route.id, "2026-10-19T08:00:00-05:00"))));

        verify(db).updateOccurrenceRouteName(existing.id(), route.name);
        verify(db).deleteOccurrencePoints(existing.id());
        verify(db).insertPoint(existing.id(), route.complexId, checkpoint.id, 1, checkpoint.name);
        verify(db, times(0)).insert(any(PatrolOccurrence.class));
    }

    @Test
    void emptyRouteBatchCancelsUnstartedFutureOccurrences() {
        PatrolJdbcRepository db = mock(PatrolJdbcRepository.class);
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        PatrolRoute route = route();
        Instant scheduledAt = Instant.parse("2026-10-19T13:00:00Z");
        PatrolOccurrence pending = new PatrolOccurrence(UUID.randomUUID(), route.complexId, route.id,
                route.name, scheduledAt, scheduledAt.minusSeconds(600), scheduledAt.plusSeconds(10800),
                NOW, route.createdBy);
        when(db.allForUpdate(route.complexId)).thenReturn(List.of(pending));
        when(db.byOccurrence(pending.id())).thenReturn(Optional.empty());
        when(routes.findByIdAndComplexId(route.id, route.complexId)).thenReturn(Optional.of(route));

        store(db, routes, mock(RouteCheckpointRepository.class), mock(CheckpointRepository.class))
                .create(route.complexId, route.createdBy, batch(route, WEEK, List.of()));

        verify(db).deleteOccurrence(pending.id());
        verify(db, times(0)).insert(any(PatrolOccurrence.class));
    }

    @Test
    void recalculatesDeadlinesAfterCancellingARoute() {
        PatrolJdbcRepository db = mock(PatrolJdbcRepository.class);
        PatrolRoute route = route();
        Instant scheduledAt = Instant.parse("2026-10-19T13:00:00Z");
        PatrolOccurrence remaining = new PatrolOccurrence(UUID.randomUUID(), route.complexId, route.id,
                route.name, scheduledAt, scheduledAt.minusSeconds(600), scheduledAt.plusSeconds(14400),
                NOW, route.createdBy);
        Instant secondAt = scheduledAt.plusSeconds(3600);
        PatrolOccurrence second = new PatrolOccurrence(UUID.randomUUID(), route.complexId, route.id,
                route.name, secondAt, secondAt.minusSeconds(600), secondAt.plusSeconds(14400),
                NOW, route.createdBy);
        when(db.allForUpdate(route.complexId)).thenReturn(List.of(remaining, second));

        store(db, mock(PatrolRouteRepository.class), mock(RouteCheckpointRepository.class),
                mock(CheckpointRepository.class)).cancelUnstartedForRoute(route.complexId, route.id);

        verify(db).deleteUnstartedForRoute(route.id, NOW);
        verify(db).deadline(remaining.id(), secondAt);
        verify(db).deadline(second.id(), secondAt.plusSeconds(10800));
    }

    @Test
    void skipsScheduleReplenishmentForInactiveRoute() {
        PatrolRoute route = route();
        route.active = false;
        PatrolJdbcRepository db = mock(PatrolJdbcRepository.class);
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        RouteCheckpointRepository links = mock(RouteCheckpointRepository.class);
        CheckpointRepository checkpoints = mock(CheckpointRepository.class);

        store(db, routes, links, checkpoints)
                .ensureScheduled(route, List.of(new PatrolRouteSchedule(route.id, route.complexId,
                        LocalTime.of(8, 0), "1")), 4);

        verifyNoInteractions(db, routes, links, checkpoints);
    }

    @Test
    void rejectsEmptyBatchWithoutExplicitRoutes() {
        CreatePatrolBatchRequest batch = new CreatePatrolBatchRequest();
        batch.setWeekStartDate(WEEK);
        batch.setRouteIds(List.of());
        batch.setOccurrences(List.of());
        PatrolJdbcRepository db = mock(PatrolJdbcRepository.class);

        assertThatThrownBy(() -> store(db, mock(PatrolRouteRepository.class),
                mock(RouteCheckpointRepository.class), mock(CheckpointRepository.class))
                .create(UUID.randomUUID(), UUID.randomUUID(), batch))
                .isInstanceOf(PatrolApiException.class);
    }

    @Test
    void rejectsDuplicateSchedulesAndInactiveRoutes() {
        PatrolRoute route = route();
        PatrolJdbcRepository db = mock(PatrolJdbcRepository.class);
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        RouteCheckpointRepository links = mock(RouteCheckpointRepository.class);
        CheckpointRepository checkpoints = mock(CheckpointRepository.class);
        Checkpoint point = checkpoint(route.complexId);
        when(db.allForUpdate(route.complexId)).thenReturn(List.of());
        when(routes.findByIdAndComplexId(route.id, route.complexId)).thenReturn(Optional.of(route));
        when(links.findByRouteIdOrderByPositionAsc(route.id))
                .thenReturn(List.of(new RouteCheckpoint(route.id, point.id, route.complexId, 1)));
        when(checkpoints.findLockedByIdAndComplexId(point.id, route.complexId))
                .thenReturn(Optional.of(point));
        var store = store(db, routes, links, checkpoints);
        List<CreatePatrolBatchRequest.Entry> duplicateEntries = List.of(
                entry(route.id, "2026-10-19T08:00:00-05:00"),
                entry(route.id, "2026-10-19T08:00:00-05:00"));

        assertThatThrownBy(() -> store.create(route.complexId, route.createdBy,
                batch(route, WEEK, duplicateEntries))).isInstanceOf(PatrolApiException.class);

        route.active = false;
        assertThatThrownBy(() -> store.create(route.complexId, route.createdBy,
                batch(route, WEEK, List.of()))).isInstanceOf(PatrolApiException.class);
        verify(db, never()).insert(any(PatrolOccurrence.class));
    }

    @Test
    void rejectsChangesThatWouldShortenAnAlreadyOpenWindow() {
        PatrolJdbcRepository db = mock(PatrolJdbcRepository.class);
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        RouteCheckpointRepository links = mock(RouteCheckpointRepository.class);
        CheckpointRepository checkpoints = mock(CheckpointRepository.class);
        PatrolRoute route = route();
        Checkpoint point = checkpoint(route.complexId);
        Instant scheduledAt = Instant.parse("2026-10-19T13:00:00Z");
        PatrolOccurrence open = new PatrolOccurrence(UUID.randomUUID(), route.complexId, route.id,
                route.name, scheduledAt, NOW.minusSeconds(60), scheduledAt.plusSeconds(18000),
                NOW, route.createdBy);
        when(db.allForUpdate(route.complexId)).thenReturn(List.of(open));
        when(routes.findByIdAndComplexId(route.id, route.complexId)).thenReturn(Optional.of(route));
        when(links.findByRouteIdOrderByPositionAsc(route.id))
                .thenReturn(List.of(new RouteCheckpoint(route.id, point.id, route.complexId, 1)));
        when(checkpoints.findLockedByIdAndComplexId(point.id, route.complexId))
                .thenReturn(Optional.of(point));

        assertThatThrownBy(() -> store(db, routes, links, checkpoints).create(route.complexId,
                route.createdBy, batch(route, WEEK,
                        List.of(entry(route.id, "2026-10-19T09:00:00-05:00")))))
                .isInstanceOf(PatrolApiException.class);
    }

    @Test
    void routeEditIsRejectedForAnOccurrenceThatCanAlreadyStart() {
        PatrolJdbcRepository db = mock(PatrolJdbcRepository.class);
        PatrolRoute route = route();
        Instant scheduledAt = NOW.plusSeconds(300);
        PatrolOccurrence open = new PatrolOccurrence(UUID.randomUUID(), route.complexId, route.id,
                route.name, scheduledAt, NOW.minusSeconds(300), scheduledAt.plusSeconds(10800),
                NOW.minusSeconds(3600), route.createdBy);
        when(db.allForUpdate(route.complexId)).thenReturn(List.of(open));
        when(db.byOccurrence(open.id())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> store(db, mock(PatrolRouteRepository.class),
                mock(RouteCheckpointRepository.class), mock(CheckpointRepository.class))
                .lockAndValidateRouteEditable(route.complexId, route.id))
                .isInstanceOf(PatrolApiException.class)
                .satisfies(error -> {
                    PatrolApiException apiError = (PatrolApiException) error;
                    org.assertj.core.api.Assertions.assertThat(apiError.code())
                            .isEqualTo("ROUTE_HAS_OPEN_OCCURRENCE");
                    org.assertj.core.api.Assertions.assertThat(apiError.getMessage())
                            .contains("ya está disponible");
                });
    }

    @Test
    void routeEditIsAllowedWhenOccurrenceWindowHasNotStarted() {
        PatrolJdbcRepository db = mock(PatrolJdbcRepository.class);
        PatrolRoute route = route();
        Instant scheduledAt = NOW.plusSeconds(3600);
        PatrolOccurrence pending = new PatrolOccurrence(UUID.randomUUID(), route.complexId, route.id,
                route.name, scheduledAt, scheduledAt.minusSeconds(600), scheduledAt.plusSeconds(10800),
                NOW, route.createdBy);
        when(db.allForUpdate(route.complexId)).thenReturn(List.of(pending));
        when(db.byOccurrence(pending.id())).thenReturn(Optional.empty());

        store(db, mock(PatrolRouteRepository.class), mock(RouteCheckpointRepository.class),
                mock(CheckpointRepository.class)).lockAndValidateRouteEditable(route.complexId, route.id);
    }

    private static PatrolOccurrenceStore store(PatrolJdbcRepository db, PatrolRouteRepository routes,
            RouteCheckpointRepository links, CheckpointRepository checkpoints) {
        return new PatrolOccurrenceStore(db, routes, links, checkpoints, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static PatrolRoute route() {
        return new PatrolRoute(UUID.randomUUID(), "Route", null, UUID.randomUUID(), NOW);
    }

    private static Checkpoint checkpoint(UUID complexId) {
        return new Checkpoint(complexId, "Entrance", null, null, UUID.randomUUID(), NOW);
    }

    private static CreatePatrolBatchRequest batch(PatrolRoute route, LocalDate week,
            List<CreatePatrolBatchRequest.Entry> entries) {
        CreatePatrolBatchRequest batch = new CreatePatrolBatchRequest();
        batch.setWeekStartDate(week);
        batch.setRouteIds(List.of(route.id));
        batch.setOccurrences(entries);
        return batch;
    }

    private static CreatePatrolBatchRequest.Entry entry(UUID routeId, String scheduledAt) {
        CreatePatrolBatchRequest.Entry entry = new CreatePatrolBatchRequest.Entry();
        entry.setRouteId(routeId);
        entry.setScheduledAt(scheduledAt);
        return entry;
    }
}
