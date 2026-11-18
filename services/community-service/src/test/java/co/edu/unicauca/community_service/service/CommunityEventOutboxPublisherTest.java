package co.edu.unicauca.community_service.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import co.edu.unicauca.community_service.config.RabbitProperties;
import co.edu.unicauca.community_service.entity.CommunityEventOutboxEntity;
import co.edu.unicauca.community_service.repository.CommunityEventOutboxJpaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

@ExtendWith(MockitoExtension.class)
class CommunityEventOutboxPublisherTest {

    private static final String EXCHANGE = "urbanguard.events";
    private static final String ROUTING_KEY = "community.pqrs.created";
    private static final String PAYLOAD = "{\"eventType\":\"community.pqrs.created\"}";

    @Mock CommunityEventOutboxJpaRepository outbox;
    @Mock RabbitTemplate rabbit;

    private CommunityEventOutboxPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new CommunityEventOutboxPublisher(outbox, rabbit, new RabbitProperties(EXCHANGE));
    }

    @Test
    void enqueuePersistsAPendingEvent() {
        publisher.enqueue(ROUTING_KEY, PAYLOAD);

        ArgumentCaptor<CommunityEventOutboxEntity> captor =
                ArgumentCaptor.forClass(CommunityEventOutboxEntity.class);
        verify(outbox).save(captor.capture());
        CommunityEventOutboxEntity saved = captor.getValue();
        assertThat(saved.eventId).isNotNull();
        assertThat(saved.routingKey).isEqualTo(ROUTING_KEY);
        assertThat(saved.payloadJson).isEqualTo(PAYLOAD);
        assertThat(saved.createdAt).isNotNull();
        assertThat(saved.publishedAt).isNull();
        assertThat(saved.attempts).isZero();
    }

    @Test
    void publishPendingMarksTheEventAsPublishedAndDoesNotResendIt() {
        CommunityEventOutboxEntity event = event();
        when(outbox.findPending(any(), any())).thenReturn(List.of(event));
        when(outbox.findById(event.eventId)).thenReturn(Optional.of(event));
        when(outbox.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        confirmSend();

        publisher.publishPending();
        publisher.publishPending();

        assertThat(event.publishedAt).isNotNull();
        verify(rabbit, times(1)).convertAndSend(eq(EXCHANGE), eq(ROUTING_KEY), eq(PAYLOAD),
                any(CorrelationData.class));
    }

    @Test
    void brokerFailureLeavesTheEventPendingAndRetriesLater() {
        CommunityEventOutboxEntity event = event();
        when(outbox.findPending(any(), any())).thenReturn(List.of(event));
        when(outbox.findById(event.eventId)).thenReturn(Optional.of(event));
        when(outbox.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new AmqpException("broker caído"))
                .when(rabbit).convertAndSend(eq(EXCHANGE), eq(ROUTING_KEY), eq(PAYLOAD),
                        any(CorrelationData.class));

        publisher.publishPending();

        assertThat(event.publishedAt).isNull();
        assertThat(event.claimToken).isNull();
        assertThat(event.claimUntil).isNull();
        assertThat(event.attempts).isEqualTo(1);

        confirmSend();
        publisher.publishPending();

        assertThat(event.publishedAt).isNotNull();
        assertThat(event.attempts).isEqualTo(2);
        verify(rabbit, times(2)).convertAndSend(eq(EXCHANGE), eq(ROUTING_KEY), eq(PAYLOAD),
                any(CorrelationData.class));
    }

    @Test
    void emptyQueueDoesNothing() {
        when(outbox.findPending(any(), any())).thenReturn(List.of());

        publisher.publishPending();

        verifyNoInteractions(rabbit);
    }

    @Test
    void skipsMissingPublishedOrClaimedEventsButSendsExpiredClaims() {
        CommunityEventOutboxEntity missing = event();
        CommunityEventOutboxEntity published = event();
        published.publishedAt = Instant.now();
        CommunityEventOutboxEntity claimed = event();
        claimed.claimUntil = Instant.now().plusSeconds(30);
        CommunityEventOutboxEntity expiredClaim = event();
        expiredClaim.claimUntil = Instant.now().minusSeconds(30);
        when(outbox.findPending(any(), any()))
                .thenReturn(List.of(missing, published, claimed, expiredClaim));
        when(outbox.findById(missing.eventId)).thenReturn(Optional.empty());
        when(outbox.findById(published.eventId)).thenReturn(Optional.of(published));
        when(outbox.findById(claimed.eventId)).thenReturn(Optional.of(claimed));
        when(outbox.findById(expiredClaim.eventId)).thenReturn(Optional.of(expiredClaim));
        when(outbox.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        confirmSend();

        publisher.publishPending();

        assertThat(expiredClaim.publishedAt).isNotNull();
        verify(rabbit, times(1)).convertAndSend(eq(EXCHANGE), eq(ROUTING_KEY), eq(PAYLOAD),
                any(CorrelationData.class));
    }

    @Test
    void negativeAckLeavesTheEventPending() {
        CommunityEventOutboxEntity event = event();
        when(outbox.findPending(any(), any())).thenReturn(List.of(event));
        when(outbox.findById(event.eventId)).thenReturn(Optional.of(event));
        when(outbox.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        doAnswer(invocation -> {
            CorrelationData correlation = invocation.getArgument(3);
            correlation.getFuture().complete(new CorrelationData.Confirm(false, "nack"));
            return null;
        }).when(rabbit).convertAndSend(eq(EXCHANGE), eq(ROUTING_KEY), eq(PAYLOAD),
                any(CorrelationData.class));

        publisher.publishPending();

        assertThat(event.publishedAt).isNull();
        assertThat(event.claimToken).isNull();
        assertThat(event.attempts).isEqualTo(1);
    }

    @Test
    void returnedMessageLeavesTheEventPending() {
        CommunityEventOutboxEntity event = event();
        when(outbox.findPending(any(), any())).thenReturn(List.of(event));
        when(outbox.findById(event.eventId)).thenReturn(Optional.of(event));
        when(outbox.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        doAnswer(invocation -> {
            CorrelationData correlation = invocation.getArgument(3);
            correlation.setReturned(new ReturnedMessage(
                    new Message("sin ruta".getBytes(StandardCharsets.UTF_8), new MessageProperties()),
                    312, "NO_ROUTE", EXCHANGE, ROUTING_KEY));
            correlation.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(rabbit).convertAndSend(eq(EXCHANGE), eq(ROUTING_KEY), eq(PAYLOAD),
                any(CorrelationData.class));

        publisher.publishPending();

        assertThat(event.publishedAt).isNull();
        assertThat(event.claimToken).isNull();
    }

    @Test
    void failureWithMissingReloadDoesNotTouchAnything() {
        CommunityEventOutboxEntity event = event();
        when(outbox.findPending(any(), any())).thenReturn(List.of(event));
        when(outbox.findById(event.eventId)).thenReturn(Optional.of(event), Optional.empty());
        when(outbox.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new AmqpException("broker caído"))
                .when(rabbit).convertAndSend(eq(EXCHANGE), eq(ROUTING_KEY), eq(PAYLOAD),
                        any(CorrelationData.class));

        publisher.publishPending();

        assertThat(event.publishedAt).isNull();
    }

    @Test
    void failureDoesNotReleaseAClaimFromAnotherInstance() {
        CommunityEventOutboxEntity event = event();
        CommunityEventOutboxEntity other = event();
        other.claimToken = UUID.randomUUID();
        when(outbox.findPending(any(), any())).thenReturn(List.of(event));
        when(outbox.findById(event.eventId)).thenReturn(Optional.of(event), Optional.of(other));
        when(outbox.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new AmqpException("broker caído"))
                .when(rabbit).convertAndSend(eq(EXCHANGE), eq(ROUTING_KEY), eq(PAYLOAD),
                        any(CorrelationData.class));

        publisher.publishPending();

        assertThat(other.claimToken).isNotNull();
    }

    @Test
    void failureWithNoClaimOnReloadDoesNotRelease() {
        CommunityEventOutboxEntity event = event();
        CommunityEventOutboxEntity reloaded = event();
        when(outbox.findPending(any(), any())).thenReturn(List.of(event));
        when(outbox.findById(event.eventId)).thenReturn(Optional.of(event), Optional.of(reloaded));
        when(outbox.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        doThrow(new AmqpException("broker caído"))
                .when(rabbit).convertAndSend(eq(EXCHANGE), eq(ROUTING_KEY), eq(PAYLOAD),
                        any(CorrelationData.class));

        publisher.publishPending();

        assertThat(reloaded.claimToken).isNull();
    }

    private void confirmSend() {
        doAnswer(invocation -> {
            CorrelationData correlation = invocation.getArgument(3);
            correlation.getFuture().complete(new CorrelationData.Confirm(true, null));
            return null;
        }).when(rabbit).convertAndSend(eq(EXCHANGE), eq(ROUTING_KEY), eq(PAYLOAD),
                any(CorrelationData.class));
    }

    private static CommunityEventOutboxEntity event() {
        return new CommunityEventOutboxEntity(UUID.randomUUID(), ROUTING_KEY, PAYLOAD, Instant.now());
    }
}
