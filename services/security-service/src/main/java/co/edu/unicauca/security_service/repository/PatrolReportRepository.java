package co.edu.unicauca.security_service.repository;

import co.edu.unicauca.security_service.exception.PatrolApiException;
import co.edu.unicauca.security_service.entity.PatrolReport;
import co.edu.unicauca.security_service.entity.PatrolReportEntity;
import co.edu.unicauca.security_service.entity.PatrolReportOutboxEntity;
import co.edu.unicauca.security_service.repository.PatrolReportJpaRepository;
import co.edu.unicauca.security_service.repository.PatrolReportOutboxJpaRepository;
import co.edu.unicauca.security_service.repository.PatrolReportRequestJpaRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PatrolReportRepository {
    private static final String LIST_BY_RANGE_SQL =
            "SELECT * FROM patrol_reports WHERE complex_id=? AND reported_at>=? AND reported_at<? ORDER BY reported_at DESC,id DESC";
    private static final String LIST_BY_RANGE_AND_GUARD_SQL =
            "SELECT * FROM patrol_reports WHERE complex_id=? AND reported_at>=? AND reported_at<? AND guard_id=? ORDER BY reported_at DESC,id DESC";
    private static final String LIST_BY_RANGE_AND_EXECUTION_SQL =
            "SELECT * FROM patrol_reports WHERE complex_id=? AND reported_at>=? AND reported_at<? AND execution_id=? ORDER BY reported_at DESC,id DESC";
    private static final String LIST_BY_RANGE_GUARD_AND_EXECUTION_SQL =
            "SELECT * FROM patrol_reports WHERE complex_id=? AND reported_at>=? AND reported_at<? AND guard_id=? AND execution_id=? ORDER BY reported_at DESC,id DESC";

    private final JdbcTemplate db;
    private final PatrolReportJpaRepository reports;
    private final PatrolReportOutboxJpaRepository outbox;
    private final PatrolReportRequestJpaRepository requests;

    public PatrolReportRepository(JdbcTemplate db, PatrolReportJpaRepository reports,
            PatrolReportOutboxJpaRepository outbox, PatrolReportRequestJpaRepository requests) {
        this.db = db;
        this.reports = reports;
        this.outbox = outbox;
        this.requests = requests;
    }

    public record Reservation(UUID id, UUID complexId, UUID guardId, String key, String hash,
            UUID reportId, String publicId, Instant reportedAt, String status, UUID leaseToken,
            Instant leaseUntil, String assetId, String responseJson) { }
    public record Execution(UUID occurrenceId, UUID guardId, Instant startedAt, Instant completedAt,
            Instant deadlineAt) { }
    public record Outbox(UUID eventId, String routingKey, String payload, UUID claimToken) { }

    public boolean insertReservation(Reservation r, Instant expiresAt) {
        return db.update("""
                INSERT INTO patrol_report_requests(id,complex_id,guard_id,idempotency_key,request_hash,
                    report_id,public_id,reported_at,status,lease_token,lease_until,updated_at,expires_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT (complex_id,guard_id,idempotency_key) DO NOTHING
                """, r.id(), r.complexId(), r.guardId(), r.key(), r.hash(), r.reportId(), r.publicId(),
                at(r.reportedAt()), r.status(), r.leaseToken(), at(r.leaseUntil()), at(r.reportedAt()),
                at(expiresAt)) == 1;
    }

    public Reservation lockReservation(UUID complexId, UUID guardId, String key) {
        return db.query("""
                SELECT * FROM patrol_report_requests
                WHERE complex_id=? AND guard_id=? AND idempotency_key=? FOR UPDATE
                """, PatrolReportRepository::reservation, complexId, guardId, key).stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("Reserva no encontrada"));
    }

    public Reservation reservation(UUID id) {
        return db.query("SELECT * FROM patrol_report_requests WHERE id=?", PatrolReportRepository::reservation, id)
                .stream().findFirst().orElseThrow(() -> new IllegalStateException("Reserva no encontrada"));
    }

    public void renew(UUID id, UUID token, Instant until, Instant now) {
        db.update("""
                UPDATE patrol_report_requests SET status='RESERVED',lease_token=?,lease_until=?,updated_at=?
                WHERE id=?
                """, token, at(until), at(now), id);
    }

    public void releaseReservation(UUID id, UUID token, Instant now) {
        db.update("""
                UPDATE patrol_report_requests SET lease_token=NULL,lease_until=NULL,updated_at=?
                WHERE id=? AND lease_token=? AND status='RESERVED'
                """, at(now), id, token);
    }

    public boolean uploaded(UUID id, UUID token, String assetId, Instant now) {
        return db.update("""
                UPDATE patrol_report_requests SET status='UPLOADED',asset_id=?,updated_at=?
                WHERE id=? AND lease_token=? AND status='RESERVED'
                """, assetId, at(now), id, token) == 1;
    }

    public boolean completed(UUID id, UUID token, String responseJson, Instant now, Instant expiresAt) {
        return db.update("""
                UPDATE patrol_report_requests SET status='COMPLETED',response_json=?,lease_token=NULL,
                    lease_until=NULL,updated_at=?,expires_at=? WHERE id=? AND lease_token=? AND status='UPLOADED'
                """, responseJson, at(now), at(expiresAt), id, token) == 1;
    }

    public boolean cleanupPending(UUID id, UUID token, String assetId, Instant now) {
        return db.update("""
                UPDATE patrol_report_requests SET status='CLEANUP_PENDING',asset_id=?,
                    lease_until=?,updated_at=? WHERE id=? AND lease_token=? AND status<>'COMPLETED'
                """, assetId, at(now.plusSeconds(600)), at(now), id, token) == 1;
    }

    public void resetAfterCleanup(UUID id, UUID token, Instant now) {
        db.update("""
                UPDATE patrol_report_requests SET status='RESERVED',asset_id=NULL,public_id=concat(
                    'patrol-reports/',complex_id,'/',report_id,'/',?::text),lease_token=NULL,
                    lease_until=NULL,updated_at=? WHERE id=? AND lease_token=? AND status='CLEANUP_PENDING'
                """, UUID.randomUUID(), at(now), id, token);
    }

    public List<Reservation> claimStale(UUID token, Instant now, Instant until) {
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(until, "until");
        return db.query("""
                WITH stale AS (
                    SELECT id FROM patrol_report_requests
                    WHERE status IN ('RESERVED','UPLOADED','CLEANUP_PENDING')
                      AND (lease_until IS NULL OR lease_until<?)
                      AND updated_at<?
                    ORDER BY updated_at FOR UPDATE SKIP LOCKED LIMIT 20
                )
                UPDATE patrol_report_requests r SET status='CLEANUP_PENDING',lease_token=?,lease_until=?
                FROM stale s WHERE r.id=s.id RETURNING r.*
                """, PatrolReportRepository::reservation, at(now), at(now.minusSeconds(60)), token, at(until));
    }

    public void deferCleanup(UUID id, UUID token, Instant now) {
        db.update("""
                UPDATE patrol_report_requests SET lease_token=NULL,lease_until=NULL,updated_at=?
                WHERE id=? AND lease_token=? AND status='CLEANUP_PENDING'
                """, at(now), id, token);
    }

    public int deleteExpired(Instant now) {
        return requests.deleteCompletedExpired(now);
    }

    public Execution lockExecution(UUID complexId, UUID executionId) {
        return db.query("""
                SELECT e.occurrence_id,e.guard_id,e.started_at,e.completed_at,o.deadline_at
                FROM patrol_executions e JOIN patrol_occurrences o
                  ON o.id=e.occurrence_id AND o.complex_id=e.complex_id
                WHERE e.complex_id=? AND e.id=? FOR UPDATE OF e
                """, (rs, row) -> new Execution(id(rs,"occurrence_id"), id(rs,"guard_id"),
                time(rs,"started_at"), timeOrNull(rs,"completed_at"), time(rs,"deadline_at")),
                complexId, executionId).stream().findFirst().orElseThrow(PatrolReportRepository::notFound);
    }

    public void lockGuardClaim(UUID guardId) {
        db.query("SELECT execution_id FROM guard_active_claims WHERE guard_id=? FOR UPDATE",
                (rs, row) -> id(rs,"execution_id"), guardId);
    }

    public boolean snapshotContains(UUID complexId, UUID occurrenceId, UUID checkpointId) {
        return !db.query("""
                SELECT 1 FROM occurrence_checkpoints WHERE complex_id=? AND occurrence_id=? AND checkpoint_id=?
                """, (rs, row) -> rs.getInt(1), complexId, occurrenceId, checkpointId).isEmpty();
    }

    public void insertReport(PatrolReport r) {
        reports.saveAndFlush(new PatrolReportEntity(r));
    }

    public void insertOutbox(UUID eventId, UUID reportId, String routingKey, String payload, Instant now) {
        outbox.saveAndFlush(new PatrolReportOutboxEntity(eventId, reportId, routingKey, payload, now));
    }

    public Optional<PatrolReport> find(UUID complexId, UUID reportId) {
        return reports.findByIdAndComplexId(reportId, complexId).map(PatrolReportEntity::toDomain);
    }

    public List<PatrolReport> list(UUID complexId, UUID guardId, UUID executionId,
            Instant from, Instant toExclusive) {
        java.util.ArrayList<Object> args = new java.util.ArrayList<>(List.of(complexId, at(from), at(toExclusive)));
        if (guardId == null) {
            if (executionId == null) {
                return db.query(LIST_BY_RANGE_SQL, PatrolReportRepository::report, args.toArray());
            }
            args.add(executionId);
            return db.query(LIST_BY_RANGE_AND_EXECUTION_SQL, PatrolReportRepository::report, args.toArray());
        }
        args.add(guardId);
        if (executionId == null) {
            return db.query(LIST_BY_RANGE_AND_GUARD_SQL, PatrolReportRepository::report, args.toArray());
        }
        args.add(executionId);
        return db.query(LIST_BY_RANGE_GUARD_AND_EXECUTION_SQL, PatrolReportRepository::report, args.toArray());
    }

    public List<Outbox> claimOutbox(UUID claim, Instant now, Instant until) {
        return db.query("""
                WITH pending AS (
                    SELECT event_id FROM patrol_report_outbox
                    WHERE published_at IS NULL AND (claim_until IS NULL OR claim_until<?)
                    ORDER BY created_at,event_id FOR UPDATE SKIP LOCKED LIMIT 20
                )
                UPDATE patrol_report_outbox o SET claim_token=?,claim_until=?,attempts=attempts+1
                FROM pending p WHERE o.event_id=p.event_id
                RETURNING o.event_id,o.routing_key,o.payload_json,o.claim_token
                """, (rs, row) -> new Outbox(id(rs,"event_id"),rs.getString("routing_key"),
                rs.getString("payload_json"),id(rs,"claim_token")), at(now), claim, at(until));
    }

    public void markPublished(UUID eventId, UUID token, Instant now) {
        db.update("""
                UPDATE patrol_report_outbox SET published_at=?,claim_token=NULL,claim_until=NULL
                WHERE event_id=? AND claim_token=? AND published_at IS NULL
                """, at(now), eventId, token);
    }

    public void releaseClaim(UUID eventId, UUID token) {
        db.update("""
                UPDATE patrol_report_outbox SET claim_token=NULL,claim_until=NULL
                WHERE event_id=? AND claim_token=? AND published_at IS NULL
                """, eventId, token);
    }

    private static Reservation reservation(ResultSet rs, int row) throws SQLException {
        return new Reservation(id(rs,"id"),id(rs,"complex_id"),id(rs,"guard_id"),
                rs.getString("idempotency_key"),rs.getString("request_hash"),id(rs,"report_id"),
                rs.getString("public_id"),time(rs,"reported_at"),rs.getString("status"),
                idOrNull(rs,"lease_token"),timeOrNull(rs,"lease_until"),rs.getString("asset_id"),
                rs.getString("response_json"));
    }

    private static PatrolReport report(ResultSet rs, int row) throws SQLException {
        return new PatrolReport(id(rs,"id"),id(rs,"complex_id"),id(rs,"guard_id"),
                rs.getString("category"),rs.getString("description"),time(rs,"reported_at"),idOrNull(rs,"execution_id"),
                idOrNull(rs,"occurrence_id"),idOrNull(rs,"checkpoint_id"),rs.getString("asset_id"),
                rs.getString("public_id"),rs.getString("resource_type"),rs.getString("delivery_type"),
                rs.getString("format"),rs.getLong("bytes"),rs.getInt("width"),rs.getInt("height"));
    }

    private static Timestamp at(Instant instant) { return instant == null ? null : Timestamp.from(instant); }
    private static UUID id(ResultSet rs, String field) throws SQLException { return rs.getObject(field, UUID.class); }
    private static UUID idOrNull(ResultSet rs, String field) throws SQLException { return rs.getObject(field, UUID.class); }
    private static Instant time(ResultSet rs, String field) throws SQLException { return rs.getTimestamp(field).toInstant(); }
    private static Instant timeOrNull(ResultSet rs, String field) throws SQLException {
        Timestamp value = rs.getTimestamp(field); return value == null ? null : value.toInstant();
    }
    private static PatrolApiException notFound() {
        return new PatrolApiException(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "Recurso no encontrado");
    }
}
