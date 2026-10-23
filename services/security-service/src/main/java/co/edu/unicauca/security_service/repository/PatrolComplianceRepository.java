package co.edu.unicauca.security_service.repository;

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
public class PatrolComplianceRepository {
    private static final String RANGE_SQL = """
            WITH selected AS (
                SELECT o.*, e.id AS execution_id, e.guard_id, e.started_at, e.completed_at, e.completion_reason
                FROM patrol_occurrences o
                LEFT JOIN patrol_executions e ON e.occurrence_id = o.id AND e.complex_id = o.complex_id
                WHERE o.complex_id = ? AND o.scheduled_at >= ? AND o.scheduled_at < ?
            ), expected AS (
                SELECT p.occurrence_id, count(*) AS total
                FROM occurrence_checkpoints p
                JOIN selected x ON x.id = p.occurrence_id AND x.complex_id = p.complex_id
                GROUP BY p.occurrence_id
            ), completed AS (
                SELECT sc.occurrence_id, count(*) AS total
                FROM checkpoint_scans sc
                JOIN selected x ON x.execution_id = sc.execution_id AND x.id = sc.occurrence_id
                GROUP BY sc.occurrence_id
            )
            SELECT s.*, coalesce(expected.total, 0) AS points_expected,
                   coalesce(completed.total, 0) AS points_completed
            FROM selected s
            LEFT JOIN expected ON expected.occurrence_id = s.id
            LEFT JOIN completed ON completed.occurrence_id = s.id
            ORDER BY s.scheduled_at DESC, s.id ASC
            """;
    private static final String RANGE_BY_ROUTE_SQL = """
            WITH selected AS (
                SELECT o.*, e.id AS execution_id, e.guard_id, e.started_at, e.completed_at, e.completion_reason
                FROM patrol_occurrences o
                LEFT JOIN patrol_executions e ON e.occurrence_id = o.id AND e.complex_id = o.complex_id
                WHERE o.complex_id = ? AND o.scheduled_at >= ? AND o.scheduled_at < ? AND o.route_id = ?
            ), expected AS (
                SELECT p.occurrence_id, count(*) AS total
                FROM occurrence_checkpoints p
                JOIN selected x ON x.id = p.occurrence_id AND x.complex_id = p.complex_id
                GROUP BY p.occurrence_id
            ), completed AS (
                SELECT sc.occurrence_id, count(*) AS total
                FROM checkpoint_scans sc
                JOIN selected x ON x.execution_id = sc.execution_id AND x.id = sc.occurrence_id
                GROUP BY sc.occurrence_id
            )
            SELECT s.*, coalesce(expected.total, 0) AS points_expected,
                   coalesce(completed.total, 0) AS points_completed
            FROM selected s
            LEFT JOIN expected ON expected.occurrence_id = s.id
            LEFT JOIN completed ON completed.occurrence_id = s.id
            ORDER BY s.scheduled_at DESC, s.id ASC
            """;
    private static final String DETAIL_SQL = """
            WITH selected AS (
                SELECT o.*, e.id AS execution_id, e.guard_id, e.started_at, e.completed_at, e.completion_reason
                FROM patrol_occurrences o
                LEFT JOIN patrol_executions e ON e.occurrence_id = o.id AND e.complex_id = o.complex_id
                WHERE o.complex_id = ? AND o.id = ?
            ), expected AS (
                SELECT p.occurrence_id, count(*) AS total
                FROM occurrence_checkpoints p
                JOIN selected x ON x.id = p.occurrence_id AND x.complex_id = p.complex_id
                GROUP BY p.occurrence_id
            ), completed AS (
                SELECT sc.occurrence_id, count(*) AS total
                FROM checkpoint_scans sc
                JOIN selected x ON x.execution_id = sc.execution_id AND x.id = sc.occurrence_id
                GROUP BY sc.occurrence_id
            )
            SELECT s.*, coalesce(expected.total, 0) AS points_expected,
                   coalesce(completed.total, 0) AS points_completed
            FROM selected s
            LEFT JOIN expected ON expected.occurrence_id = s.id
            LEFT JOIN completed ON completed.occurrence_id = s.id
            """;

    private final JdbcTemplate jdbc;

    public PatrolComplianceRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record SummaryFacts(PatrolOccurrence occurrence, PatrolExecution execution,
            int expectedCheckpoints, int completedCheckpoints) {}

    public record CheckpointFacts(UUID checkpointId, int position, String name, Instant scannedAt) {}

    public List<SummaryFacts> range(UUID complexId, Instant from, Instant to, UUID routeId) {
        if (routeId != null)
            return jdbc.query(RANGE_BY_ROUTE_SQL, PatrolComplianceRepository::summary,
                    complexId, Timestamp.from(from), Timestamp.from(to), routeId);
        return jdbc.query(RANGE_SQL, PatrolComplianceRepository::summary,
                complexId, Timestamp.from(from), Timestamp.from(to));
    }

    public Optional<SummaryFacts> detail(UUID complexId, UUID occurrenceId) {
        return jdbc.query(DETAIL_SQL, PatrolComplianceRepository::summary, complexId, occurrenceId)
                .stream().findFirst();
    }

    public List<CheckpointFacts> checkpoints(UUID complexId, UUID occurrenceId) {
        return jdbc.query("""
                SELECT p.checkpoint_id, p.position, p.name_snapshot, sc.scanned_at
                FROM patrol_occurrences o
                JOIN occurrence_checkpoints p ON p.occurrence_id = o.id AND p.complex_id = o.complex_id
                LEFT JOIN patrol_executions e ON e.occurrence_id = o.id AND e.complex_id = o.complex_id
                LEFT JOIN checkpoint_scans sc ON sc.execution_id = e.id AND sc.occurrence_id = o.id
                    AND sc.checkpoint_id = p.checkpoint_id AND sc.position = p.position
                WHERE o.complex_id = ? AND o.id = ?
                ORDER BY p.position ASC
                """, (rs, row) -> new CheckpointFacts(uuid(rs, "checkpoint_id"),
                rs.getInt("position"), rs.getString("name_snapshot"), instant(rs, "scanned_at")),
                complexId, occurrenceId);
    }

    private static SummaryFacts summary(ResultSet rs, int row) throws SQLException {
        UUID complexId = uuid(rs, "complex_id");
        PatrolOccurrence occurrence = new PatrolOccurrence(uuid(rs, "id"), complexId,
                uuid(rs, "route_id"), rs.getString("route_name_snapshot"), instant(rs, "scheduled_at"),
                instant(rs, "earliest_start_at"), instant(rs, "deadline_at"), instant(rs, "created_at"),
                uuid(rs, "created_by"));
        UUID executionId = uuid(rs, "execution_id");
        PatrolExecution execution = executionId == null ? null : new PatrolExecution(executionId,
                occurrence.id(), complexId, uuid(rs, "guard_id"), instant(rs, "started_at"),
                instant(rs, "completed_at"), rs.getString("completion_reason"));
        return new SummaryFacts(occurrence, execution, rs.getInt("points_expected"),
                rs.getInt("points_completed"));
    }

    private static UUID uuid(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, UUID.class);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
