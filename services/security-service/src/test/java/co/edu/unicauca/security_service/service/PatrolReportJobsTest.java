package co.edu.unicauca.security_service.service;

import co.edu.unicauca.security_service.client.MediaStorage;
import co.edu.unicauca.security_service.repository.PatrolReportRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.assertj.core.api.Assertions.assertThat;

class PatrolReportJobsTest {
    private static final Instant NOW = Instant.parse("2026-10-23T16:00:00Z");

    @Test void publishesOnlyAfterRabbitConfirmsAndRetriesAfterFailure() {
        var repository = mock(PatrolReportRepository.class);
        var rabbit = mock(RabbitTemplate.class);
        var clock = Clock.fixed(NOW, java.time.ZoneOffset.UTC);
        UUID eventId = UUID.randomUUID();
        var publisher = new PatrolReportOutboxPublisher(repository, rabbit, clock, "urbanguard.events");
        when(repository.claimOutbox(any(), eq(NOW), eq(NOW.plusSeconds(60))))
                .thenAnswer(call -> List.of(new PatrolReportRepository.Outbox(eventId,
                        "security.patrol-report.created", "{}", call.getArgument(0))));
        doAnswer(call -> {
            CorrelationData correlation = call.getArgument(3);
            correlation.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(rabbit).convertAndSend(eq("urbanguard.events"),
                eq("security.patrol-report.created"), eq("{}"), any(CorrelationData.class));
        publisher.publishPending();
        verify(repository).markPublished(eq(eventId), any(), eq(NOW));

        var failedRepository = mock(PatrolReportRepository.class);
        var failedRabbit = mock(RabbitTemplate.class);
        var failed = new PatrolReportOutboxPublisher(failedRepository, failedRabbit, clock, "urbanguard.events");
        when(failedRepository.claimOutbox(any(), eq(NOW), eq(NOW.plusSeconds(60))))
                .thenAnswer(call -> List.of(new PatrolReportRepository.Outbox(eventId,
                        "security.patrol-report.created", "{}", call.getArgument(0))));
        doAnswer(call -> {
            CorrelationData correlation = call.getArgument(3);
            correlation.getFuture().complete(new CorrelationData.Confirm(false, "unroutable"));
            return null;
        }).when(failedRabbit).convertAndSend(eq("urbanguard.events"),
                eq("security.patrol-report.created"), eq("{}"), any(CorrelationData.class));
        failed.publishPending();
        verify(failedRepository).releaseClaim(eq(eventId), any());
        verify(failedRepository, never()).markPublished(any(), any(), any());
    }

    @Test void reconciliationDeletesOrphansAndKeepsFailedCleanupForRetry() {
        var repository = mock(PatrolReportRepository.class);
        var media = mock(MediaStorage.class);
        var recovery = new PatrolReportRecovery(repository, media,
                Clock.fixed(NOW, java.time.ZoneOffset.UTC));
        UUID id = UUID.randomUUID();
        var reservation = new PatrolReportRepository.Reservation(id, UUID.randomUUID(), UUID.randomUUID(),
                "key", "hash", UUID.randomUUID(), "patrol-reports/orphan", NOW.minusSeconds(700),
                "CLEANUP_PENDING", UUID.randomUUID(), NOW.minusSeconds(100), null, null);
        when(repository.claimStale(any(), eq(NOW), eq(NOW.plusSeconds(120))))
                .thenReturn(List.of(reservation));
        when(media.find("patrol-reports/orphan")).thenReturn(Optional.of(new MediaStorage.Asset(
                "asset", "patrol-reports/orphan", "image", "authenticated", "png", 42, 2, 2)));
        recovery.reconcile();
        verify(media).delete("patrol-reports/orphan");
        verify(repository).resetAfterCleanup(eq(id), any(), eq(NOW));
        verify(repository).deleteExpired(NOW);
    }

    @Test void interruptedPublishReleasesClaimAndStopsCurrentBatch() {
        var repository = mock(PatrolReportRepository.class);
        var rabbit = mock(RabbitTemplate.class);
        var publisher = new PatrolReportOutboxPublisher(repository, rabbit,
                Clock.fixed(NOW, java.time.ZoneOffset.UTC), "urbanguard.events");
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        when(repository.claimOutbox(any(), eq(NOW), eq(NOW.plusSeconds(60))))
                .thenAnswer(call -> List.of(
                        new PatrolReportRepository.Outbox(first, "security.patrol-report.created", "{}",
                                call.getArgument(0)),
                        new PatrolReportRepository.Outbox(second, "security.patrol-report.created", "{}",
                                call.getArgument(0))));
        doAnswer(call -> {
            Thread.currentThread().interrupt();
            return null;
        }).when(rabbit).convertAndSend(eq("urbanguard.events"),
                eq("security.patrol-report.created"), eq("{}"), any(CorrelationData.class));

        try {
            publisher.publishPending();
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            verify(repository).releaseClaim(eq(first), any());
            verify(repository, never()).markPublished(any(), any(), any());
            verify(rabbit, times(1)).convertAndSend(eq("urbanguard.events"),
                    eq("security.patrol-report.created"), eq("{}"), any(CorrelationData.class));
        } finally {
            Thread.interrupted();
        }
    }
}
