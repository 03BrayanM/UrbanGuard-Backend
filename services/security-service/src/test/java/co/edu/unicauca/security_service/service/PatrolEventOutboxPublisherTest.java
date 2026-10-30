package co.edu.unicauca.security_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import co.edu.unicauca.security_service.entity.PatrolEventOutboxEntity;
import co.edu.unicauca.security_service.repository.PatrolEventOutboxJpaRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.domain.PageRequest;

class PatrolEventOutboxPublisherTest {
    private static final Instant NOW = Instant.parse("2026-10-28T12:00:00Z");
    private PatrolEventOutboxJpaRepository outbox;
    private RabbitTemplate rabbit;
    private PatrolEventOutboxPublisher publisher;

    @BeforeEach
    void setUp() {
        outbox = mock(PatrolEventOutboxJpaRepository.class);
        rabbit = mock(RabbitTemplate.class);
        publisher = new PatrolEventOutboxPublisher(outbox, rabbit,
                Clock.fixed(NOW, ZoneOffset.UTC), "urbanguard.events");
    }

    @Test
    void publishesPendingEventAndMarksItPublishedAfterBrokerConfirmation() {
        PatrolEventOutboxEntity event = event();
        when(outbox.findPending(NOW, PageRequest.of(0, 20))).thenReturn(List.of(event));
        when(outbox.findById(event.eventId)).thenReturn(Optional.of(event));
        confirm(true);

        publisher.publishPending();

        assertThat(event.publishedAt).isEqualTo(NOW);
        assertThat(event.claimToken).isNull();
        assertThat(event.claimUntil).isNull();
        assertThat(event.attempts).isEqualTo(1);
        verify(rabbit).convertAndSend(anyString(), anyString(), anyString(), any(CorrelationData.class));
        verify(outbox).findPending(NOW, PageRequest.of(0, 20));
    }

    @Test
    void doesNotReadOutboxWhenClockIsUnavailable() {
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(null);
        publisher = new PatrolEventOutboxPublisher(outbox, rabbit, clock, "urbanguard.events");

        publisher.publishPending();

        verifyNoInteractions(outbox, rabbit);
    }

    @Test
    void skipsMissingAndCurrentlyClaimedEvents() {
        PatrolEventOutboxEntity claimed = event();
        claimed.claimUntil = NOW.plusSeconds(60);
        PatrolEventOutboxEntity missing = event();
        when(outbox.findPending(NOW, PageRequest.of(0, 20))).thenReturn(List.of(missing, claimed));
        when(outbox.findById(missing.eventId)).thenReturn(Optional.empty());
        when(outbox.findById(claimed.eventId)).thenReturn(Optional.of(claimed));

        publisher.publishPending();

        verify(rabbit, never()).convertAndSend(anyString(), anyString(), anyString(), any(CorrelationData.class));
    }

    @Test
    void releasesClaimWhenBrokerDoesNotAcknowledge() {
        PatrolEventOutboxEntity event = event();
        when(outbox.findPending(NOW, PageRequest.of(0, 20))).thenReturn(List.of(event));
        when(outbox.findById(event.eventId)).thenReturn(Optional.of(event));
        confirm(false);

        publisher.publishPending();

        assertThat(event.publishedAt).isNull();
        assertThat(event.claimToken).isNull();
        assertThat(event.claimUntil).isNull();
        assertThat(event.attempts).isEqualTo(1);
        verify(outbox, times(2)).save(event);
    }

    private PatrolEventOutboxEntity event() {
        return new PatrolEventOutboxEntity(UUID.randomUUID(), "security.patrol.non_compliant",
                "{\"eventType\":\"security.patrol.non_compliant\"}", NOW);
    }

    private void confirm(boolean acknowledged) {
        doAnswer(invocation -> {
            CorrelationData correlation = invocation.getArgument(3);
            correlation.getFuture().complete(new CorrelationData.Confirm(acknowledged, "test"));
            return null;
        }).when(rabbit).convertAndSend(anyString(), anyString(), anyString(), any(CorrelationData.class));
    }
}
