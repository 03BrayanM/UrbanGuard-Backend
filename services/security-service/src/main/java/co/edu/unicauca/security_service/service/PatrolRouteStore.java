package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.dto.request.CreatePatrolRouteRequest;
import co.edu.unicauca.security_service.dto.request.UpdatePatrolRouteRequest;
import co.edu.unicauca.security_service.dto.response.PatrolRouteView;
import co.edu.unicauca.security_service.dto.response.RouteCheckpointView;
import co.edu.unicauca.security_service.entity.Checkpoint;
import co.edu.unicauca.security_service.entity.PatrolRoute;
import co.edu.unicauca.security_service.entity.RouteCheckpoint;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.repository.CheckpointRepository;
import co.edu.unicauca.security_service.repository.PatrolRouteRepository;
import co.edu.unicauca.security_service.repository.RouteCheckpointRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PatrolRouteStore {
    private final PatrolRouteRepository routes;
    private final RouteCheckpointRepository links;
    private final CheckpointRepository checkpoints;
    private final Clock clock;

    public PatrolRouteStore(PatrolRouteRepository routes, RouteCheckpointRepository links,
            CheckpointRepository checkpoints, Clock clock) {
        this.routes = routes;
        this.links = links;
        this.checkpoints = checkpoints;
        this.clock = clock;
    }

    @Transactional
    public PatrolRouteView create(UUID complexId, CreatePatrolRouteRequest request, UUID actor) {
        Map<UUID, Checkpoint> locked = validateAndLockCheckpoints(complexId, request.getCheckpointIds());
        String name = normalizeName(request.getName());
        PatrolRoute route = routes.saveAndFlush(new PatrolRoute(complexId, name, request.getDescription(), actor, clock.instant()));
        List<RouteCheckpointView> views = replaceRouteCheckpoints(complexId, route.id, request.getCheckpointIds(), locked);
        return view(route, views);
    }

    @Transactional(readOnly = true)
    public List<PatrolRouteView> list(UUID complexId) {
        return routes.findByComplexIdOrderByCreatedAtDescIdDesc(complexId).stream()
                .map(route -> view(route, linkedCheckpoints(route))).toList();
    }

    @Transactional(readOnly = true)
    public PatrolRouteView detail(UUID complexId, UUID routeId) {
        PatrolRoute route = routes.findByIdAndComplexId(routeId, complexId).orElseThrow(PatrolRouteStore::routeNotFound);
        return view(route, linkedCheckpoints(route));
    }

    @Transactional
    public PatrolRouteView update(UUID complexId, UUID routeId, UpdatePatrolRouteRequest request) {
        PatrolRoute route = routes.findByIdAndComplexId(routeId, complexId)
                .orElseThrow(PatrolRouteStore::routeNotFound);
        Map<UUID, Checkpoint> locked = validateAndLockCheckpoints(complexId, request.getCheckpointIds());
        route.name = normalizeName(request.getName());
        route.description = request.getDescription();
        if (request.getActive() != null) {
            route.active = request.getActive();
        }
        routes.saveAndFlush(route);

        links.deleteAll(links.findByRouteIdOrderByPositionAsc(route.id));
        List<RouteCheckpointView> views = replaceRouteCheckpoints(complexId, route.id, request.getCheckpointIds(), locked);
        return view(route, views);
    }

    private static String normalizeName(String raw) {
        return raw.strip().replaceAll("[\\p{javaWhitespace}]+", " ");
    }

    private Map<UUID, Checkpoint> validateAndLockCheckpoints(UUID complexId, List<UUID> ids) {
        if (new HashSet<>(ids).size() != ids.size()) throw badRequest();
        Map<UUID, Checkpoint> locked = new HashMap<>();
        for (UUID id : ids.stream().sorted(Comparator.naturalOrder()).toList()) {
            Checkpoint checkpoint = checkpoints.findLockedByIdAndComplexId(id, complexId)
                    .orElseThrow(PatrolRouteStore::checkpointNotFound);
            if (!checkpoint.active) throw new CheckpointApiException(HttpStatus.CONFLICT, "Checkpoint inactivo");
            locked.put(id, checkpoint);
        }
        return locked;
    }

    private List<RouteCheckpointView> replaceRouteCheckpoints(UUID complexId, UUID routeId,
            List<UUID> ids, Map<UUID, Checkpoint> locked) {
        List<RouteCheckpoint> persisted = new ArrayList<>();
        List<RouteCheckpointView> views = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            UUID id = ids.get(i);
            persisted.add(new RouteCheckpoint(routeId, id, complexId, i + 1));
            views.add(new RouteCheckpointView(id, i + 1, locked.get(id).name));
        }
        links.saveAllAndFlush(persisted);
        return views;
    }

    @Transactional
    public PatrolRouteView toggleActive(UUID complexId, UUID routeId, boolean active) {
        PatrolRoute route = routes.findByIdAndComplexId(routeId, complexId)
                .orElseThrow(PatrolRouteStore::routeNotFound);
        route.active = active;
        routes.saveAndFlush(route);
        return view(route, linkedCheckpoints(route));
    }

    @Transactional
    public PatrolRouteView deactivate(UUID complexId, UUID routeId) {
        return toggleActive(complexId, routeId, false);
    }

    @Transactional
    public void delete(UUID complexId, UUID routeId) {
        PatrolRoute route = routes.findByIdAndComplexId(routeId, complexId)
                .orElseThrow(PatrolRouteStore::routeNotFound);
        links.deleteAll(links.findByRouteIdOrderByPositionAsc(route.id));
        routes.delete(route);
    }

    private List<RouteCheckpointView> linkedCheckpoints(PatrolRoute route) {
        return links.findByRouteIdOrderByPositionAsc(route.id).stream().map(link -> {
            Checkpoint checkpoint = checkpoints.findByIdAndComplexId(link.checkpointId, route.complexId)
                    .orElseThrow(() -> new IllegalStateException("Relación de ruta inconsistente"));
            return new RouteCheckpointView(link.checkpointId, link.position, checkpoint.name);
        }).toList();
    }

    private static PatrolRouteView view(PatrolRoute route, List<RouteCheckpointView> checkpoints) {
        return new PatrolRouteView(route.id, route.complexId, route.name, route.description,
                route.active, checkpoints, route.createdAt, route.createdBy);
    }

    private static CheckpointApiException badRequest() {
        return new CheckpointApiException(HttpStatus.BAD_REQUEST, "Cuerpo inválido");
    }

    private static CheckpointApiException checkpointNotFound() {
        return new CheckpointApiException(HttpStatus.NOT_FOUND, "Checkpoint no encontrado");
    }

    private static CheckpointApiException routeNotFound() {
        return new CheckpointApiException(HttpStatus.NOT_FOUND, "Recorrido no encontrado");
    }
}
