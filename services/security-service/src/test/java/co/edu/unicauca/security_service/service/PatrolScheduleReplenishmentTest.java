package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.entity.PatrolRoute;
import co.edu.unicauca.security_service.entity.PatrolRouteSchedule;
import co.edu.unicauca.security_service.repository.PatrolRouteRepository;
import co.edu.unicauca.security_service.repository.PatrolRouteScheduleRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class PatrolScheduleReplenishmentTest {
    @Test
    void replenishesSchedulesForEveryActiveRoute() {
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        PatrolRouteScheduleRepository schedules = mock(PatrolRouteScheduleRepository.class);
        PatrolOccurrenceStore occurrences = mock(PatrolOccurrenceStore.class);
        PatrolRoute first = route();
        PatrolRoute second = route();
        List<PatrolRouteSchedule> firstSchedules = List.of(schedule());
        List<PatrolRouteSchedule> secondSchedules = List.of(schedule(), schedule());
        when(routes.findByActiveTrueAndArchivedFalse()).thenReturn(List.of(first, second));
        when(schedules.findByRouteId(first.id)).thenReturn(firstSchedules);
        when(schedules.findByRouteId(second.id)).thenReturn(secondSchedules);

        new PatrolScheduleReplenishment(routes, schedules, occurrences).replenish();

        verify(occurrences).ensureScheduled(first, firstSchedules, 4);
        verify(occurrences).ensureScheduled(second, secondSchedules, 4);
        verifyNoMoreInteractions(occurrences);
    }

    @Test
    void continuesReplenishingOtherRoutesWhenOneRouteFails() {
        PatrolRouteRepository routes = mock(PatrolRouteRepository.class);
        PatrolRouteScheduleRepository schedules = mock(PatrolRouteScheduleRepository.class);
        PatrolOccurrenceStore occurrences = mock(PatrolOccurrenceStore.class);
        PatrolRoute failedRoute = route();
        PatrolRoute nextRoute = route();
        List<PatrolRouteSchedule> failedSchedules = List.of(schedule());
        List<PatrolRouteSchedule> nextSchedules = List.of(schedule());
        when(routes.findByActiveTrueAndArchivedFalse()).thenReturn(List.of(failedRoute, nextRoute));
        when(schedules.findByRouteId(failedRoute.id)).thenReturn(failedSchedules);
        when(schedules.findByRouteId(nextRoute.id)).thenReturn(nextSchedules);
        org.mockito.Mockito.doThrow(new IllegalStateException("schedule failure"))
                .when(occurrences).ensureScheduled(failedRoute, failedSchedules, 4);

        new PatrolScheduleReplenishment(routes, schedules, occurrences).replenish();

        verify(occurrences).ensureScheduled(failedRoute, failedSchedules, 4);
        verify(occurrences).ensureScheduled(nextRoute, nextSchedules, 4);
        verifyNoMoreInteractions(occurrences);
    }

    private static PatrolRoute route() {
        return new PatrolRoute(UUID.randomUUID(), "Route", null, UUID.randomUUID(),
                java.time.Instant.EPOCH);
    }

    private static PatrolRouteSchedule schedule() {
        return new PatrolRouteSchedule(UUID.randomUUID(), UUID.randomUUID(),
                java.time.LocalTime.NOON, "1,2,3,4,5,6,7");
    }
}
