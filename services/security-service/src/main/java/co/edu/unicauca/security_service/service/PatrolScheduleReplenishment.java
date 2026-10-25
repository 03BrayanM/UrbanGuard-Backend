package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.repository.PatrolRouteRepository;
import co.edu.unicauca.security_service.repository.PatrolRouteScheduleRepository;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PatrolScheduleReplenishment {
    private static final Logger LOGGER = Logger.getLogger(PatrolScheduleReplenishment.class.getName());
    private final PatrolRouteRepository routes;
    private final PatrolRouteScheduleRepository schedules;
    private final PatrolOccurrenceStore occurrences;

    public PatrolScheduleReplenishment(PatrolRouteRepository routes,
            PatrolRouteScheduleRepository schedules, PatrolOccurrenceStore occurrences) {
        this.routes = routes;
        this.schedules = schedules;
        this.occurrences = occurrences;
    }

    @Scheduled(cron = "0 10 0 * * *", zone = "America/Bogota")
    public void replenish() {
        routes.findByActiveTrueAndArchivedFalse().forEach(route -> {
            try {
                occurrences.ensureScheduled(route, schedules.findByRouteId(route.id), 4);
            } catch (RuntimeException ex) {
                LOGGER.log(Level.SEVERE, "No se pudo reponer el calendario de rondas de la ruta " + route.id, ex);
            }
        });
    }
}
