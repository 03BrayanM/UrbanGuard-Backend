package co.edu.unicauca.security_service.repository;

import co.edu.unicauca.security_service.entity.CheckpointScan;
import co.edu.unicauca.security_service.entity.OccurrenceCheckpoint;
import co.edu.unicauca.security_service.entity.PatrolExecution;
import co.edu.unicauca.security_service.entity.PatrolOccurrence;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PatrolJdbcRepository {
    private static final String FIND_OCCURRENCE =
            "SELECT * FROM patrol_occurrences WHERE complex_id=? AND id=?";
    private static final String FIND_OCCURRENCE_FOR_UPDATE =
            "SELECT * FROM patrol_occurrences WHERE complex_id=? AND id=? FOR UPDATE";
    private static final String FIND_EXECUTION =
            "SELECT * FROM patrol_executions WHERE complex_id=? AND id=?";
    private static final String FIND_EXECUTION_FOR_UPDATE =
            "SELECT * FROM patrol_executions WHERE complex_id=? AND id=? FOR UPDATE";
    private final JdbcTemplate db;
    public PatrolJdbcRepository(JdbcTemplate db) { this.db = db; }

    private static UUID uuid(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, UUID.class);
    }
    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
    private static PatrolOccurrence occurrence(ResultSet rs, int row) throws SQLException {
        return new PatrolOccurrence(uuid(rs, "id"), uuid(rs, "complex_id"), uuid(rs, "route_id"),
                rs.getString("route_name_snapshot"), instant(rs, "scheduled_at"),
                instant(rs, "earliest_start_at"), instant(rs, "deadline_at"),
                instant(rs, "created_at"), uuid(rs, "created_by"));
    }
    private static PatrolExecution execution(ResultSet rs, int row) throws SQLException {
        return new PatrolExecution(uuid(rs, "id"), uuid(rs, "occurrence_id"), uuid(rs, "complex_id"),
                uuid(rs, "guard_id"), instant(rs, "started_at"), instant(rs, "completed_at"),
                rs.getString("completion_reason"));
    }

    public void lockCalendar(UUID complexId) {
        db.update("INSERT INTO patrol_calendar_locks(complex_id) VALUES (?) ON CONFLICT DO NOTHING", complexId);
        db.queryForObject("SELECT complex_id FROM patrol_calendar_locks WHERE complex_id=? FOR UPDATE",
                UUID.class, complexId);
    }
    public List<PatrolOccurrence> allForUpdate(UUID complexId) {
        return db.query("SELECT * FROM patrol_occurrences WHERE complex_id=? ORDER BY scheduled_at,id FOR UPDATE",
                PatrolJdbcRepository::occurrence, complexId);
    }
    public void deleteOccurrence(UUID occurrenceId) {
        db.update("DELETE FROM patrol_occurrences WHERE id=?", occurrenceId);
    }
    public void updateOccurrenceRouteName(UUID occurrenceId, String routeName) {
        db.update("UPDATE patrol_occurrences SET route_name_snapshot=? WHERE id=?", routeName, occurrenceId);
    }
    public void deleteOccurrencePoints(UUID occurrenceId) {
        db.update("DELETE FROM occurrence_checkpoints WHERE occurrence_id=?", occurrenceId);
    }
    public void deleteUnstartedForRoute(UUID routeId, Instant now) {
        db.update("DELETE FROM patrol_occurrences o WHERE o.route_id=? AND o.deadline_at>? "
                + "AND NOT EXISTS (SELECT 1 FROM patrol_executions e WHERE e.occurrence_id=o.id)",
                routeId, Timestamp.from(now));
    }
    public List<PatrolExecution> executionsForGuard(UUID complexId, UUID guardId, int limit) {
        return db.query("SELECT * FROM patrol_executions WHERE complex_id=? AND guard_id=? "
                        + "ORDER BY started_at DESC,id DESC LIMIT ?",
                PatrolJdbcRepository::execution, complexId, guardId, limit);
    }
    public List<PatrolOccurrence> range(UUID complexId, Instant from, Instant to) {
        return db.query("SELECT o.* FROM patrol_occurrences o JOIN patrol_routes r ON r.id = o.route_id WHERE o.complex_id=? AND r.active=TRUE AND o.scheduled_at>=? AND o.scheduled_at<? ORDER BY o.scheduled_at,o.id",
                PatrolJdbcRepository::occurrence, complexId, Timestamp.from(from), Timestamp.from(to));
    }
    public Optional<PatrolOccurrence> occurrence(UUID complexId, UUID id, boolean lock) {
        List<PatrolOccurrence> rows = db.query(lock ? FIND_OCCURRENCE_FOR_UPDATE : FIND_OCCURRENCE,
                PatrolJdbcRepository::occurrence, complexId, id);
        return rows.stream().findFirst();
    }
    public void insert(PatrolOccurrence value) {
        db.update("INSERT INTO patrol_occurrences(id,complex_id,route_id,route_name_snapshot,scheduled_at,earliest_start_at,deadline_at,created_at,created_by) VALUES (?,?,?,?,?,?,?,?,?)",
                value.id(), value.complexId(), value.routeId(), value.routeName(),
                Timestamp.from(value.scheduledAt()), Timestamp.from(value.earliestStartAt()),
                Timestamp.from(value.deadlineAt()), Timestamp.from(value.createdAt()), value.createdBy());
    }
    public void deadline(UUID occurrenceId, Instant value) {
        db.update("UPDATE patrol_occurrences SET deadline_at=? WHERE id=?", Timestamp.from(value), occurrenceId);
    }
    public void insertPoint(UUID occurrenceId, UUID complexId, UUID checkpointId, int position, String name) {
        db.update("INSERT INTO occurrence_checkpoints(occurrence_id,complex_id,checkpoint_id,position,name_snapshot) VALUES (?,?,?,?,?)",
                occurrenceId, complexId, checkpointId, position, name);
    }
    public List<OccurrenceCheckpoint> points(UUID occurrenceId) {
        return db.query("SELECT p.occurrence_id,p.checkpoint_id,p.position,p.name_snapshot,c.active FROM occurrence_checkpoints p JOIN checkpoints c ON c.id=p.checkpoint_id WHERE p.occurrence_id=? ORDER BY p.position",
                (rs, row) -> new OccurrenceCheckpoint(uuid(rs, "occurrence_id"), uuid(rs, "checkpoint_id"),
                        rs.getInt("position"), rs.getString("name_snapshot"), rs.getBoolean("active")), occurrenceId);
    }
    public boolean lockCheckpoint(UUID complexId, UUID checkpointId) {
        return Boolean.TRUE.equals(db.queryForObject(
                "SELECT active FROM checkpoints WHERE complex_id=? AND id=? FOR UPDATE",
                Boolean.class, complexId, checkpointId));
    }

    public Optional<PatrolExecution> byOccurrence(UUID occurrenceId) {
        return db.query("SELECT * FROM patrol_executions WHERE occurrence_id=?",
                PatrolJdbcRepository::execution, occurrenceId).stream().findFirst();
    }
    public Optional<PatrolExecution> execution(UUID complexId, UUID executionId, boolean lock) {
        return db.query(lock ? FIND_EXECUTION_FOR_UPDATE : FIND_EXECUTION,
                PatrolJdbcRepository::execution, complexId, executionId).stream().findFirst();
    }
    public void insertExecution(PatrolExecution value) {
        db.update("INSERT INTO patrol_executions(id,occurrence_id,complex_id,guard_id,started_at,completed_at,completion_reason) VALUES (?,?,?,?,?,NULL,NULL)",
                value.id(), value.occurrenceId(), value.complexId(), value.guardId(), Timestamp.from(value.startedAt()));
    }
    public void complete(UUID executionId, Instant at) {
        complete(executionId, at, "COMPLETED");
    }
    public void complete(UUID executionId, Instant at, String reason) {
        db.update("UPDATE patrol_executions SET completed_at=?, completion_reason=? WHERE id=? AND completed_at IS NULL",
                Timestamp.from(at), reason, executionId);
    }
    public Optional<UUID> lockedClaim(UUID guardId) {
        return db.query("SELECT execution_id FROM guard_active_claims WHERE guard_id=? FOR UPDATE",
                (rs, row) -> uuid(rs, "execution_id"), guardId).stream().findFirst();
    }
    public Optional<PatrolExecution> executionById(UUID id) {
        return db.query("SELECT * FROM patrol_executions WHERE id=?", PatrolJdbcRepository::execution, id)
                .stream().findFirst();
    }
    public void claim(UUID guardId, UUID executionId, boolean replace) {
        if (replace) db.update("UPDATE guard_active_claims SET execution_id=? WHERE guard_id=?", executionId, guardId);
        else db.update("INSERT INTO guard_active_claims(guard_id,execution_id) VALUES (?,?)", guardId, executionId);
    }
    public void releaseClaim(UUID guardId, UUID executionId) {
        db.update("DELETE FROM guard_active_claims WHERE guard_id=? AND execution_id=?", guardId, executionId);
    }
    public Optional<PatrolExecution> activeExecution(UUID guardId, Instant now) {
        return db.query("SELECT e.* FROM guard_active_claims c JOIN patrol_executions e ON e.id=c.execution_id JOIN patrol_occurrences o ON o.id=e.occurrence_id WHERE c.guard_id=? AND e.completed_at IS NULL AND o.deadline_at>? ",
                PatrolJdbcRepository::execution, guardId, Timestamp.from(now)).stream().findFirst();
    }

    public record Tag(UUID assignmentId, UUID checkpointId, UUID complexId) {}
    public Optional<Tag> activeTag(String uid) {
        return db.query("SELECT t.id,t.checkpoint_id,c.complex_id FROM checkpoint_tag_assignments t JOIN checkpoints c ON c.id=t.checkpoint_id WHERE t.normalized_uid=? AND t.unassigned_at IS NULL",
                (rs, row) -> new Tag(uuid(rs, "id"), uuid(rs, "checkpoint_id"), uuid(rs, "complex_id")), uid)
                .stream().findFirst();
    }
    public List<CheckpointScan> scans(UUID executionId) {
        return db.query("SELECT * FROM checkpoint_scans WHERE execution_id=? ORDER BY position",
                (rs, row) -> new CheckpointScan(uuid(rs, "id"), uuid(rs, "execution_id"),
                        uuid(rs, "checkpoint_id"), rs.getInt("position"), instant(rs, "scanned_at"),
                        uuid(rs, "tag_assignment_id")), executionId);
    }
    public void insertScan(UUID scanId, PatrolExecution execution, OccurrenceCheckpoint point,
            Instant now, UUID assignmentId) {
        db.update("INSERT INTO checkpoint_scans(id,execution_id,occurrence_id,checkpoint_id,position,scanned_at,tag_assignment_id) VALUES (?,?,?,?,?,?,?)",
                scanId, execution.id(), execution.occurrenceId(), point.checkpointId(),
                point.position(), Timestamp.from(now), assignmentId);
    }
    public record Attempt(String uid, int status, String responseJson) {}
    public Optional<Attempt> attempt(UUID executionId, String key) {
        return db.query("SELECT request_uid,response_status,response_json FROM scan_idempotency_records WHERE execution_id=? AND idempotency_key=?",
                (rs, row) -> new Attempt(rs.getString("request_uid"), rs.getInt("response_status"),
                        rs.getString("response_json")), executionId, key).stream().findFirst();
    }
    public void insertAttempt(UUID executionId, String key, String uid, int status, String json, UUID scanId) {
        db.update("INSERT INTO scan_idempotency_records(execution_id,idempotency_key,request_uid,response_status,response_json,scan_id) VALUES (?,?,?,?,?,?)",
                executionId, key, uid, status, json, scanId);
    }
}
