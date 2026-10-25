package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.dto.request.CreatePatrolRouteRequest;
import co.edu.unicauca.security_service.dto.request.RouteScheduleRequest;
import co.edu.unicauca.security_service.dto.request.UpdatePatrolRouteRequest;
import co.edu.unicauca.security_service.entity.PatrolRoute;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.repository.CheckpointRepository;
import co.edu.unicauca.security_service.repository.PatrolRouteRepository;
import co.edu.unicauca.security_service.repository.PatrolRouteScheduleRepository;
import co.edu.unicauca.security_service.repository.RouteCheckpointRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

class PatrolRouteStoreArchivingTest {
    private static final Instant NOW = Instant.parse("2026-10-19T12:00:00Z");

    @Test
    void archivesRouteAndCancelsItsUnstartedOccurrences() {
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        PatrolOccurrenceStore occurrences = mock(PatrolOccurrenceStore.class);
        PatrolRoute route = route();
        when(routes.findByIdAndComplexId(route.id, route.complexId)).thenReturn(Optional.of(route));
        PatrolRouteStore store = store(routes, occurrences, mock(RouteCheckpointRepository.class),
                mock(CheckpointRepository.class), mock(PatrolRouteScheduleRepository.class));

        store.delete(route.complexId, route.id);

        assertThat(route.active).isFalse();
        assertThat(route.archived).isTrue();
        verify(occurrences).lockAndValidateRouteDeletable(route.complexId, route.id);
        verify(routes).saveAndFlush(route);
        verify(occurrences).cancelUnstartedForRoute(route.complexId, route.id);
    }

    @Test
    void refusesToArchiveRouteBeforeChangingItWhenAnOccurrenceIsOpen() {
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        PatrolOccurrenceStore occurrences = mock(PatrolOccurrenceStore.class);
        PatrolRoute route = route();
        when(routes.findByIdAndComplexId(route.id, route.complexId)).thenReturn(Optional.of(route));
        doThrow(new co.edu.unicauca.security_service.exception.PatrolApiException(
                org.springframework.http.HttpStatus.CONFLICT, "ROUTE_HAS_OPEN_OCCURRENCE",
                "No se puede eliminar esta ronda"))
                .when(occurrences).lockAndValidateRouteDeletable(route.complexId, route.id);

        assertThatThrownBy(() -> store(routes, occurrences, mock(RouteCheckpointRepository.class),
                mock(CheckpointRepository.class), mock(PatrolRouteScheduleRepository.class))
                .delete(route.complexId, route.id))
                .isInstanceOf(co.edu.unicauca.security_service.exception.PatrolApiException.class);

        assertThat(route.active).isTrue();
        assertThat(route.archived).isFalse();
        verify(routes, never()).saveAndFlush(route);
        verify(occurrences, never()).cancelUnstartedForRoute(route.complexId, route.id);
    }

    @Test
    void refusesToReadArchivedRoute() {
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        PatrolRoute route = route();
        route.archived = true;
        when(routes.findByIdAndComplexId(route.id, route.complexId)).thenReturn(Optional.of(route));
        PatrolRouteStore store = store(routes, mock(PatrolOccurrenceStore.class),
                mock(RouteCheckpointRepository.class), mock(CheckpointRepository.class),
                mock(PatrolRouteScheduleRepository.class));

        assertThatThrownBy(() -> store.detail(route.complexId, route.id))
                .isInstanceOf(CheckpointApiException.class);
    }

    @Test
    void deactivationCancelsFutureOccurrencesAndReturnsUpdatedRoute() {
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        PatrolOccurrenceStore occurrences = mock(PatrolOccurrenceStore.class);
        RouteCheckpointRepository links = mock(RouteCheckpointRepository.class);
        PatrolRouteScheduleRepository schedules = mock(PatrolRouteScheduleRepository.class);
        PatrolRoute route = route();
        when(routes.findByIdAndComplexId(route.id, route.complexId)).thenReturn(Optional.of(route));
        when(links.findByRouteIdOrderByPositionAsc(route.id)).thenReturn(List.of());
        when(schedules.findByRouteId(route.id)).thenReturn(List.of());
        PatrolRouteStore store = store(routes, occurrences, links,
                mock(CheckpointRepository.class), schedules);

        var updated = store.toggleActive(route.complexId, route.id, false);

        assertThat(updated.active()).isFalse();
        verify(routes).saveAndFlush(route);
        verify(occurrences).cancelUnstartedForRoute(route.complexId, route.id);
    }

    @Test
    void createHonorsInactiveFlagAndDefaultsNullToActive() {
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        PatrolOccurrenceStore occurrences = mock(PatrolOccurrenceStore.class);
        PatrolRouteScheduleRepository schedules = mock(PatrolRouteScheduleRepository.class);
        PatrolRouteStore store = store(routes, occurrences,
                mock(RouteCheckpointRepository.class), mock(CheckpointRepository.class), schedules);
        CreatePatrolRouteRequest inactiveRequest = routeRequest(false);
        CreatePatrolRouteRequest defaultRequest = routeRequest(null);
        when(schedules.findByRouteId(org.mockito.ArgumentMatchers.any())).thenReturn(List.of());

        var inactive = store.create(UUID.randomUUID(), inactiveRequest, UUID.randomUUID());
        var active = store.create(UUID.randomUUID(), defaultRequest, UUID.randomUUID());

        assertThat(inactive.active()).isFalse();
        assertThat(active.active()).isTrue();
        verify(occurrences, times(1)).ensureScheduled(org.mockito.ArgumentMatchers.argThat(route -> route.id.equals(active.routeId())),
                org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.eq(4));
    }

    @Test
    void updateDeactivationCancelsOccurrences() {
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        PatrolOccurrenceStore occurrences = mock(PatrolOccurrenceStore.class);
        RouteCheckpointRepository links = mock(RouteCheckpointRepository.class);
        PatrolRouteScheduleRepository schedules = mock(PatrolRouteScheduleRepository.class);
        PatrolRoute route = route();
        when(routes.findByIdAndComplexId(route.id, route.complexId)).thenReturn(Optional.of(route));
        when(links.findByRouteIdOrderByPositionAsc(route.id)).thenReturn(List.of());
        when(schedules.findByRouteId(route.id)).thenReturn(List.of());
        UpdatePatrolRouteRequest request = new UpdatePatrolRouteRequest();
        request.setName("Updated");
        request.setCheckpointIds(List.of());
        request.setActive(false);

        store(routes, occurrences, links, mock(CheckpointRepository.class), schedules)
                .update(route.complexId, route.id, request);

        assertThat(route.active).isFalse();
        verify(occurrences).cancelUnstartedForRoute(route.complexId, route.id);
    }

    @Test
    void updateSynchronizesOccurrencesAsPartOfTheRouteOperation() {
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        PatrolOccurrenceStore occurrences = mock(PatrolOccurrenceStore.class);
        RouteCheckpointRepository links = mock(RouteCheckpointRepository.class);
        PatrolRouteScheduleRepository schedules = mock(PatrolRouteScheduleRepository.class);
        PatrolRoute route = route();
        when(routes.findByIdAndComplexId(route.id, route.complexId)).thenReturn(Optional.of(route));
        when(links.findByRouteIdOrderByPositionAsc(route.id)).thenReturn(List.of());
        when(schedules.findByRouteId(route.id)).thenReturn(List.of());
        UpdatePatrolRouteRequest request = new UpdatePatrolRouteRequest();
        request.setName("Updated");
        request.setCheckpointIds(List.of());
        request.setSchedules(List.of(new RouteScheduleRequest("08:00", List.of(1))));

        store(routes, occurrences, links, mock(CheckpointRepository.class), schedules)
                .update(route.complexId, route.id, request);

        verify(occurrences).lockAndValidateRouteEditable(route.complexId, route.id);
        verify(occurrences).ensureScheduled(route, List.of(), 4);
    }

    @Test
    void updateWithoutSchedulesPreservesBatchManagedOccurrences() {
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        PatrolOccurrenceStore occurrences = mock(PatrolOccurrenceStore.class);
        RouteCheckpointRepository links = mock(RouteCheckpointRepository.class);
        PatrolRouteScheduleRepository schedules = mock(PatrolRouteScheduleRepository.class);
        PatrolRoute route = route();
        when(routes.findByIdAndComplexId(route.id, route.complexId)).thenReturn(Optional.of(route));
        when(links.findByRouteIdOrderByPositionAsc(route.id)).thenReturn(List.of());
        when(schedules.findByRouteId(route.id)).thenReturn(List.of());
        UpdatePatrolRouteRequest request = new UpdatePatrolRouteRequest();
        request.setName("Updated");
        request.setCheckpointIds(List.of());

        store(routes, occurrences, links, mock(CheckpointRepository.class), schedules)
                .update(route.complexId, route.id, request);

        verify(schedules, never()).deleteByRouteId(route.id);
        verify(occurrences, never()).ensureScheduled(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyList(),
                org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void rejectsEditBeforePersistingAnyRouteChangesWhenAnOccurrenceIsOpen() {
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        PatrolOccurrenceStore occurrences = mock(PatrolOccurrenceStore.class);
        PatrolRoute route = route();
        when(routes.findByIdAndComplexId(route.id, route.complexId)).thenReturn(Optional.of(route));
        doThrow(new co.edu.unicauca.security_service.exception.PatrolApiException(
                org.springframework.http.HttpStatus.CONFLICT, "ROUTE_HAS_OPEN_OCCURRENCE",
                "No se puede editar esta ronda"))
                .when(occurrences).lockAndValidateRouteEditable(route.complexId, route.id);
        UpdatePatrolRouteRequest request = new UpdatePatrolRouteRequest();
        request.setName("Updated");
        request.setCheckpointIds(List.of());

        assertThatThrownBy(() -> store(routes, occurrences, mock(RouteCheckpointRepository.class),
                mock(CheckpointRepository.class), mock(PatrolRouteScheduleRepository.class))
                .update(route.complexId, route.id, request))
                .isInstanceOf(co.edu.unicauca.security_service.exception.PatrolApiException.class);

        assertThat(route.name).isEqualTo("Route");
        verify(routes, never()).saveAndFlush(route);
    }

    @Test
    void baseRouteRequestExposesSchedulesAndActiveFlag() {
        CreatePatrolRouteRequest request = new CreatePatrolRouteRequest();
        request.setName("Route");
        request.setDescription("Description");
        request.setCheckpointIds(List.of(UUID.randomUUID()));
        request.setSchedules(List.of());
        request.setActive(false);

        assertThat(request.getName()).isEqualTo("Route");
        assertThat(request.getDescription()).isEqualTo("Description");
        assertThat(request.getCheckpointIds()).hasSize(1);
        assertThat(request.getSchedules()).isEmpty();
        assertThat(request.getActive()).isFalse();
    }

    private static PatrolRouteStore store(PatrolRouteRepository routes, PatrolOccurrenceStore occurrences,
            RouteCheckpointRepository links, CheckpointRepository checkpoints,
            PatrolRouteScheduleRepository schedules) {
        return new PatrolRouteStore(routes, links, checkpoints, schedules, occurrences,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static PatrolRoute route() {
        return new PatrolRoute(UUID.randomUUID(), "Route", null, UUID.randomUUID(), NOW);
    }

    private static CreatePatrolRouteRequest routeRequest(Boolean active) {
        CreatePatrolRouteRequest request = new CreatePatrolRouteRequest();
        request.setName("Route");
        request.setCheckpointIds(List.of());
        request.setSchedules(List.of(new RouteScheduleRequest("08:00", List.of(1))));
        request.setActive(active);
        return request;
    }
}
