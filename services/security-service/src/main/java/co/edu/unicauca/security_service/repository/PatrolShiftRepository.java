package co.edu.unicauca.security_service.repository;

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
public class PatrolShiftRepository {
    private static final String RANGE_SQL = """
            SELECT o.id AS occurrence_id, o.complex_id, o.route_id, o.route_name_snapshot,
                   o.scheduled_at, o.earliest_start_at, o.deadline_at,
                   e.guard_id, e.started_at, e.completed_at, e.completion_reason,
                   g.full_name AS guard_name,
                   (SELECT count(*) FROM occurrence_checkpoints p
                    WHERE p.occurrence_id = o.id AND p.complex_id = o.complex_id) AS points_expected,
                   (SELECT count(*) FROM checkpoint_scans sc
                    WHERE sc.occurrence_id = o.id AND sc.execution_id = e.id) AS points_scanned
            FROM patrol_occurrences o
            LEFT JOIN patrol_executions e
                ON e.occurrence_id = o.id AND e.complex_id = o.complex_id
            LEFT JOIN patrol_guards_snapshot g
                ON g.guard_id = e.guard_id AND (g.complex_id = o.complex_id OR g.complex_id IS NULL)
            WHERE o.complex_id = ? AND o.scheduled_at >= ? AND o.scheduled_at < ?
            ORDER BY o.scheduled_at ASC, o.id ASC
            """;

    private final JdbcTemplate jdbc;

    public PatrolShiftRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record RoundFacts(UUID occurrenceId, UUID complexId, UUID routeId, String routeName,
            Instant scheduledAt, Instant earliestStartAt, Instant deadlineAt, UUID guardId,
            Instant startedAt, Instant completedAt, String completionReason, String guardName,
            int pointsExpected, int pointsScanned) {}
    public record IncidentFacts(UUID occurrenceId, UUID reportId, String category, String description,
            Instant reportedAt, String guardName) {}

    public List<RoundFacts> range(UUID complexId, Instant from, Instant to) {
        return jdbc.query(RANGE_SQL, PatrolShiftRepository::roundFacts,
                complexId, Timestamp.from(from), Timestamp.from(to));
    }

    public List<IncidentFacts> incidents(UUID complexId, List<UUID> occurrenceIds) {
        if (occurrenceIds == null || occurrenceIds.isEmpty()) {
            return List.of();
        }

        String sql = """
                SELECT r.occurrence_id, r.id AS report_id, r.category, r.description,
                       r.reported_at, g.full_name AS guard_name
                FROM patrol_reports r
                LEFT JOIN patrol_guards_snapshot g
                    ON g.guard_id = r.guard_id
                   AND (g.complex_id = r.complex_id OR g.complex_id IS NULL)
                WHERE r.complex_id = ?
                  AND r.occurrence_id = ANY (?)
                ORDER BY r.reported_at ASC, r.id ASC
                """;

        UUID[] ids = occurrenceIds.toArray(new UUID[0]);

        return jdbc.query(connection -> {
            var ps = connection.prepareStatement(sql);
            ps.setObject(1, complexId);
            ps.setArray(2, connection.createArrayOf("uuid", ids));
            return ps;
        }, (rs, row) -> new IncidentFacts(
                uuid(rs, "occurrence_id"),
                uuid(rs, "report_id"),
                rs.getString("category"),
                rs.getString("description"),
                instant(rs, "reported_at"),
                rs.getString("guard_name")));
    }

    public Optional<String> guardName(UUID complexId, UUID guardId) {
        return jdbc.query("""
                SELECT full_name
                FROM patrol_guards_snapshot
                WHERE guard_id = ? AND (complex_id = ? OR complex_id IS NULL)
                """, (rs, row) -> rs.getString("full_name"), guardId, complexId)
                .stream().findFirst();
    }

    private static RoundFacts roundFacts(ResultSet rs, int row) throws SQLException {
        return new RoundFacts(uuid(rs, "occurrence_id"), uuid(rs, "complex_id"),
                uuid(rs, "route_id"), rs.getString("route_name_snapshot"),
                instant(rs, "scheduled_at"), instant(rs, "earliest_start_at"),
                instant(rs, "deadline_at"), uuid(rs, "guard_id"),
                instant(rs, "started_at"), instant(rs, "completed_at"),
                rs.getString("completion_reason"), rs.getString("guard_name"),
                rs.getInt("points_expected"), rs.getInt("points_scanned"));
    }

    private static UUID uuid(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, UUID.class);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
