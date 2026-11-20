package co.edu.unicauca.security_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.edu.unicauca.security_service.entity.PatrolComplianceNotificationEntity;
import co.edu.unicauca.security_service.entity.PatrolEventOutboxEntity;
import co.edu.unicauca.security_service.repository.PatrolComplianceNotificationRepository;
import co.edu.unicauca.security_service.repository.PatrolEventOutboxJpaRepository;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class PatrolRoundReminderNotifierTest {

    private static final Instant NOW = Instant.parse("2026-11-19T22:00:00Z");
    private static final UUID COMPLEX = UUID.randomUUID();
    private static final UUID OCCURRENCE = UUID.randomUUID();
    private static final UUID ROUTE = UUID.randomUUID();

    private final ObjectMapper mapper = new ObjectMapper();
    private JdbcTemplate db;
    private PatrolComplianceNotificationRepository notifications;
    private PatrolEventOutboxJpaRepository outbox;
    private PatrolRoundReminderNotifier notifier;

    @BeforeEach
    void setUp() {
        db = mock(JdbcTemplate.class);
        notifications = mock(PatrolComplianceNotificationRepository.class);
        outbox = mock(PatrolEventOutboxJpaRepository.class);
        notifier = new PatrolRoundReminderNotifier(db, notifications, outbox,
                Clock.fixed(NOW, ZoneOffset.UTC), mapper);
    }

    @Test
    @SuppressWarnings("unchecked")
    void notifiesOnlyRoundDueWhenDeadlineIsMoreThanTenMinutesAway() throws Exception {
        PatrolRoundReminderNotifier.ActiveRoundRow row = new PatrolRoundReminderNotifier.ActiveRoundRow(
                OCCURRENCE, COMPLEX, ROUTE, "Ronda Perimetral",
                NOW.minusSeconds(60), NOW.plusSeconds(1800), null, 0, 5);
        when(db.query(anyString(), any(RowMapper.class), any(Timestamp.class), any(Timestamp.class)))
                .thenReturn(List.of(row));
        when(notifications.existsByComplexIdAndOccurrenceIdAndType(COMPLEX, OCCURRENCE, "ROUND_DUE"))
                .thenReturn(false);

        notifier.notifyActiveRounds();

        ArgumentCaptor<PatrolEventOutboxEntity> outboxCaptor = ArgumentCaptor.forClass(PatrolEventOutboxEntity.class);
        verify(outbox, times(1)).save(outboxCaptor.capture());
        PatrolEventOutboxEntity saved = outboxCaptor.getValue();
        assertThat(saved.routingKey).isEqualTo("security.patrol.round_due");

        JsonNode payload = mapper.readTree(saved.payloadJson);
        assertThat(payload.get("eventType").asString()).isEqualTo("security.patrol.round_due");
        assertThat(payload.at("/audience/type").asString()).isEqualTo("ROLE");
        assertThat(payload.at("/audience/role").asString()).isEqualTo("GUARD");
        assertThat(payload.at("/notification/channel").asString()).isEqualTo("patrol");
        assertThat(payload.at("/notification/priority").asString()).isEqualTo("HIGH");
        assertThat(payload.at("/notification/title").asString()).contains("Ronda disponible");
        assertThat(payload.at("/data/deepLink").asString()).isEqualTo("urbanguard://patrol/guard");
        verify(notifications).save(any(PatrolComplianceNotificationEntity.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void notifiesRoundExpiringWhenWithinTenMinutesAndPointsRemain() throws Exception {
        PatrolRoundReminderNotifier.ActiveRoundRow row = new PatrolRoundReminderNotifier.ActiveRoundRow(
                OCCURRENCE, COMPLEX, ROUTE, "Ronda Torre Norte",
                NOW.minusSeconds(1200), NOW.plusSeconds(480), UUID.randomUUID(), 2, 5);
        when(db.query(anyString(), any(RowMapper.class), any(Timestamp.class), any(Timestamp.class)))
                .thenReturn(List.of(row));
        when(notifications.existsByComplexIdAndOccurrenceIdAndType(COMPLEX, OCCURRENCE, "ROUND_DUE"))
                .thenReturn(true);
        when(notifications.existsByComplexIdAndOccurrenceIdAndType(COMPLEX, OCCURRENCE, "ROUND_EXPIRING"))
                .thenReturn(false);

        notifier.notifyActiveRounds();

        ArgumentCaptor<PatrolEventOutboxEntity> outboxCaptor = ArgumentCaptor.forClass(PatrolEventOutboxEntity.class);
        verify(outbox, times(1)).save(outboxCaptor.capture());
        PatrolEventOutboxEntity saved = outboxCaptor.getValue();
        assertThat(saved.routingKey).isEqualTo("security.patrol.round_expiring");

        JsonNode payload = mapper.readTree(saved.payloadJson);
        assertThat(payload.at("/notification/title").asString()).contains("Ronda por vencer");
        assertThat(payload.at("/notification/body").asString()).contains("2/5 puntos NFC");
        assertThat(payload.at("/notification/priority").asString()).isEqualTo("HIGH");
    }

    @Test
    @SuppressWarnings("unchecked")
    void skipsRoundExpiringWhenAllPointsAlreadyScanned() {
        PatrolRoundReminderNotifier.ActiveRoundRow row = new PatrolRoundReminderNotifier.ActiveRoundRow(
                OCCURRENCE, COMPLEX, ROUTE, "Ronda Completa",
                NOW.minusSeconds(1200), NOW.plusSeconds(300), UUID.randomUUID(), 4, 4);
        when(db.query(anyString(), any(RowMapper.class), any(Timestamp.class), any(Timestamp.class)))
                .thenReturn(List.of(row));
        when(notifications.existsByComplexIdAndOccurrenceIdAndType(COMPLEX, OCCURRENCE, "ROUND_DUE"))
                .thenReturn(true);

        notifier.notifyActiveRounds();

        verify(notifications, never())
                .existsByComplexIdAndOccurrenceIdAndType(eq(COMPLEX), eq(OCCURRENCE), eq("ROUND_EXPIRING"));
        verifyNoInteractions(outbox);
    }

    @Test
    @SuppressWarnings("unchecked")
    void handlesOutboxFailureGracefullyWithoutThrowing() {
        PatrolRoundReminderNotifier.ActiveRoundRow row = new PatrolRoundReminderNotifier.ActiveRoundRow(
                OCCURRENCE, COMPLEX, ROUTE, "Ronda Fallo",
                NOW.minusSeconds(60), NOW.plusSeconds(300), null, 0, 3);
        when(db.query(anyString(), any(RowMapper.class), any(Timestamp.class), any(Timestamp.class)))
                .thenReturn(List.of(row));
        when(notifications.existsByComplexIdAndOccurrenceIdAndType(eq(COMPLEX), eq(OCCURRENCE), anyString()))
                .thenReturn(false);
        when(outbox.save(any())).thenThrow(new IllegalStateException("db down"));

        notifier.notifyActiveRounds();

        verify(notifications, never()).save(any());
    }
}
