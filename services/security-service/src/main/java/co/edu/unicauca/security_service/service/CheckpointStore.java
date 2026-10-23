package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.entity.Checkpoint;
import co.edu.unicauca.security_service.dto.response.CheckpointView;
import co.edu.unicauca.security_service.dto.response.CurrentTag;
import co.edu.unicauca.security_service.exception.CheckpointApiException;
import co.edu.unicauca.security_service.repository.CheckpointRepository;
import co.edu.unicauca.security_service.entity.CheckpointTagAssignment;
import co.edu.unicauca.security_service.repository.CheckpointTagRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CheckpointStore {
    private final CheckpointRepository checkpoints;
    private final CheckpointTagRepository tags;
    private final Clock clock;

    public CheckpointStore(CheckpointRepository checkpoints, CheckpointTagRepository tags, Clock clock) {
        this.checkpoints = checkpoints;
        this.tags = tags;
        this.clock = clock;
    }

    @Transactional
    public CheckpointView create(UUID complexId, String name, String description, String location, String uid, UUID actor) {
        Instant now = clock.instant();
        Checkpoint checkpoint = checkpoints.save(new Checkpoint(complexId, name, description, location, actor, now));
        CheckpointTagAssignment tag = tags.saveAndFlush(new CheckpointTagAssignment(checkpoint, uid, actor, now));
        return view(checkpoint, tag);
    }

    @Transactional(readOnly = true)
    public List<CheckpointView> list(UUID complexId, Boolean active) {
        List<Checkpoint> found = active == null ? checkpoints.findByComplexIdOrderByNameAscIdAsc(complexId)
                : checkpoints.findByComplexIdAndActiveOrderByNameAscIdAsc(complexId, active);
        return found.stream().map(checkpoint -> view(checkpoint, currentTag(checkpoint.id))).toList();
    }

    @Transactional(readOnly = true)
    public CheckpointView detail(UUID complexId, UUID id) {
        Checkpoint checkpoint = checkpoints.findByIdAndComplexId(id, complexId).orElseThrow(CheckpointStore::notFound);
        return view(checkpoint, currentTag(checkpoint.id));
    }

    @Transactional
    public CheckpointView patch(UUID complexId, UUID id, boolean hasName, String name,
            boolean hasDescription, String description, boolean hasLocation, String location,
            boolean hasActive, Boolean active) {
        Checkpoint checkpoint = checkpoints.findLockedByIdAndComplexId(id, complexId).orElseThrow(CheckpointStore::notFound);
        boolean changed = (hasName && !Objects.equals(checkpoint.name, name))
                || (hasDescription && !Objects.equals(checkpoint.description, description))
                || (hasLocation && !Objects.equals(checkpoint.location, location))
                || (hasActive && checkpoint.active != active);
        if (changed) {
            if (hasName) checkpoint.name = name;
            if (hasDescription) checkpoint.description = description;
            if (hasLocation) checkpoint.location = location;
            if (hasActive) checkpoint.active = active;
            checkpoint.updatedAt = clock.instant();
            checkpoints.flush();
        }
        return view(checkpoint, currentTag(checkpoint.id));
    }

    @Transactional
    public CheckpointView replace(UUID complexId, UUID id, String uid, UUID actor) {
        Checkpoint checkpoint = checkpoints.findLockedByIdAndComplexId(id, complexId).orElseThrow(CheckpointStore::notFound);
        CheckpointTagAssignment previous = currentTag(checkpoint.id);
        if (previous.normalizedUid.equals(uid)) throw new CheckpointApiException(HttpStatus.CONFLICT, "UID ya asignado");
        Instant now = clock.instant();
        previous.close(actor, now);
        tags.flush();
        CheckpointTagAssignment next = tags.saveAndFlush(new CheckpointTagAssignment(checkpoint, uid, actor, now));
        return view(checkpoint, next);
    }

    private CheckpointTagAssignment currentTag(UUID checkpointId) {
        return tags.findByCheckpoint_IdAndUnassignedAtIsNull(checkpointId)
                .orElseThrow(() -> new IllegalStateException("Checkpoint sin asignación activa"));
    }

    private CheckpointView view(Checkpoint checkpoint, CheckpointTagAssignment tag) {
        return new CheckpointView(checkpoint.id, checkpoint.name, checkpoint.description, checkpoint.location,
                checkpoint.active, new CurrentTag(tag.id, tag.normalizedUid, tag.assignedAt),
                checkpoint.createdAt, checkpoint.updatedAt);
    }

    private static CheckpointApiException notFound() {
        return new CheckpointApiException(HttpStatus.NOT_FOUND, "Checkpoint no encontrado");
    }

}
