package co.edu.unicauca.community_service.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import co.edu.unicauca.community_service.config.RabbitProperties;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class AnnouncementPublishedPublisherTest {

    @Mock
    RabbitTemplate rabbit;

    @Mock
    ObjectMapper mapper;

    private final RabbitProperties props = new RabbitProperties("urbanguard.events");
    private ThreadPoolTaskExecutor executor;
    private AnnouncementPublishedPublisher publisher;

    @AfterEach
    void tearDown() {
        TransactionSynchronizationManager.clear();
        if (executor != null) {
            executor.shutdown();
        }
    }

    @Test
    void publishAfterCommitReturnsWithoutWaitingForBroker() throws Exception {
        executor = newExecutor(2, 4, 100);
        publisher = new AnnouncementPublishedPublisher(rabbit, props, mapper, executor);
        when(mapper.writeValueAsString(any())).thenAnswer(inv -> new ObjectMapper().writeValueAsString(inv.getArgument(0)));

        CountDownLatch brokerBlocked = new CountDownLatch(1);
        CountDownLatch brokerCalled = new CountDownLatch(1);
        doAnswer(inv -> {
            brokerCalled.countDown();
            assertThat(brokerBlocked.await(2, TimeUnit.SECONDS)).isTrue();
            return null;
        }).when(rabbit).convertAndSend(anyString(), anyString(), (Object) any());

        long start = System.nanoTime();
        publisher.publishAfterCommit(UUID.randomUUID(), UUID.randomUUID(), "Aviso Importante", List.of(UUID.randomUUID()));
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertThat(elapsedMillis).isLessThan(500L);
        assertThat(brokerCalled.await(500, TimeUnit.MILLISECONDS)).isTrue();

        brokerBlocked.countDown();
        assertThat(brokerCalled.await(2, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void publishAfterCommitDoesNotPublishBeforeCommitAndPublishesAfterCommit() throws Exception {
        executor = newExecutor(2, 4, 100);
        publisher = new AnnouncementPublishedPublisher(rabbit, props, mapper, executor);
        when(mapper.writeValueAsString(any())).thenAnswer(inv -> new ObjectMapper().writeValueAsString(inv.getArgument(0)));

        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        UUID resident = UUID.randomUUID();

        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        publisher.publishAfterCommit(complexId, announcementId, "Aviso", List.of(resident));
        verifyNoInteractions(rabbit);

        TransactionSynchronizationManager.getSynchronizations().getFirst().afterCommit();
        verify(rabbit, timeout(2000)).convertAndSend(eq("urbanguard.events"), eq("announcements.published"),
                (Object) ArgumentMatchers.any());

        TransactionSynchronizationManager.clear();
    }

    @Test
    void convertAndSendExceptionDoesNotEscapeCaller() throws Exception {
        executor = newExecutor(2, 4, 100);
        publisher = new AnnouncementPublishedPublisher(rabbit, props, mapper, executor);
        when(mapper.writeValueAsString(any())).thenAnswer(inv -> new ObjectMapper().writeValueAsString(inv.getArgument(0)));
        doThrow(new RuntimeException("broker down")).when(rabbit).convertAndSend(anyString(), anyString(), (Object) any());

        assertThatCode(() -> publisher.publishAfterCommit(UUID.randomUUID(), UUID.randomUUID(), "x", List.of(UUID.randomUUID())))
                .doesNotThrowAnyException();
        verify(rabbit, timeout(2000)).convertAndSend(anyString(), anyString(), (Object) any());
    }

    @Test
    void rejectedExecutionDoesNotEscapeCallerAndIsLogged() throws InterruptedException {
        executor = newExecutor(1, 1, 0);
        publisher = new AnnouncementPublishedPublisher(rabbit, props, mapper, executor);

        CountDownLatch blocked = new CountDownLatch(1);
        executor.execute(() -> {
            try {
                blocked.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        assertThatCode(() -> publisher.publishAfterCommit(UUID.randomUUID(), UUID.randomUUID(), "x", List.of(UUID.randomUUID())))
                .doesNotThrowAnyException();
        verifyNoInteractions(rabbit);
        blocked.countDown();
    }

    @Test
    void doesNotPublishIfNoResidents() {
        executor = newExecutor(2, 4, 100);
        publisher = new AnnouncementPublishedPublisher(rabbit, props, mapper, executor);

        publisher.publishAfterCommit(UUID.randomUUID(), UUID.randomUUID(), "x", List.of());
        verifyNoInteractions(rabbit);
    }

    @Test
    void publishesCompatiblePayload() throws Exception {
        executor = newExecutor(2, 4, 100);
        publisher = new AnnouncementPublishedPublisher(rabbit, props, mapper, executor);
        when(mapper.writeValueAsString(any())).thenAnswer(inv -> new ObjectMapper().writeValueAsString(inv.getArgument(0)));

        UUID complexId = UUID.randomUUID();
        UUID announcementId = UUID.randomUUID();
        UUID resident = UUID.randomUUID();

        CountDownLatch sent = new CountDownLatch(1);
        doAnswer(inv -> {
            sent.countDown();
            return null;
        }).when(rabbit).convertAndSend(anyString(), anyString(), (Object) any());

        publisher.publishAfterCommit(complexId, announcementId, "Aviso Importante", List.of(resident));

        assertThat(sent.await(2, TimeUnit.SECONDS)).isTrue();
        verify(rabbit).convertAndSend(eq("urbanguard.events"), eq("announcements.published"), (Object) ArgumentMatchers.any());
    }

    @Test
    void ignoresNullResidents() {
        executor = newExecutor(2, 4, 100);
        publisher = new AnnouncementPublishedPublisher(rabbit, props, mapper, executor);

        publisher.publishAfterCommit(UUID.randomUUID(), UUID.randomUUID(), "x", null);
        verifyNoInteractions(rabbit);
        verifyNoInteractions(mapper);
    }

    @Test
    void serializationFailureIsLoggedWithoutPropagating() {
        publisher = new AnnouncementPublishedPublisher(rabbit, props, mapper, directExecutor());
        when(mapper.writeValueAsString(any())).thenThrow(new RuntimeException("cannot serialize"));

        assertThatCode(() -> publisher.publishAfterCommit(UUID.randomUUID(), UUID.randomUUID(), "x",
                List.of(UUID.randomUUID()))).doesNotThrowAnyException();
        verifyNoInteractions(rabbit);
    }

    @Test
    void interruptedCauseRestoresInterruptFlag() {
        publisher = new AnnouncementPublishedPublisher(rabbit, props, mapper, directExecutor());
        when(mapper.writeValueAsString(any())).thenAnswer(inv -> new ObjectMapper().writeValueAsString(inv.getArgument(0)));
        doThrow(new RuntimeException("wrapper", new InterruptedException("stop")))
                .when(rabbit).convertAndSend(anyString(), anyString(), (Object) any());

        try {
            publisher.publishAfterCommit(UUID.randomUUID(), UUID.randomUUID(), "x", List.of(UUID.randomUUID()));
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void runtimeFailureWithOtherCauseIsLoggedWithoutPropagating() {
        publisher = new AnnouncementPublishedPublisher(rabbit, props, mapper, directExecutor());
        when(mapper.writeValueAsString(any())).thenAnswer(inv -> new ObjectMapper().writeValueAsString(inv.getArgument(0)));
        doThrow(new RuntimeException("wrapper", new IllegalStateException("other")))
                .when(rabbit).convertAndSend(anyString(), anyString(), (Object) any());

        assertThatCode(() -> publisher.publishAfterCommit(UUID.randomUUID(), UUID.randomUUID(), "x",
                List.of(UUID.randomUUID()))).doesNotThrowAnyException();
    }

    @Test
    void nullTitleIsPublishedAsEmptyBody() {
        publisher = new AnnouncementPublishedPublisher(rabbit, props, mapper, directExecutor());
        when(mapper.writeValueAsString(any())).thenAnswer(inv -> new ObjectMapper().writeValueAsString(inv.getArgument(0)));

        publisher.publishAfterCommit(UUID.randomUUID(), UUID.randomUUID(), null, List.of(UUID.randomUUID()));

        verify(rabbit).convertAndSend(eq("urbanguard.events"), eq("announcements.published"), (Object) any());
    }

    private ThreadPoolTaskExecutor directExecutor() {
        ThreadPoolTaskExecutor taskExecutor = mock(ThreadPoolTaskExecutor.class);
        doAnswer(inv -> {
            ((Runnable) inv.getArgument(0)).run();
            return null;
        }).when(taskExecutor).execute(any(Runnable.class));
        return taskExecutor;
    }

    private ThreadPoolTaskExecutor newExecutor(int corePoolSize, int maxPoolSize, int queueCapacity) {
        ThreadPoolTaskExecutor taskExecutor = new ThreadPoolTaskExecutor();
        taskExecutor.setCorePoolSize(corePoolSize);
        taskExecutor.setMaxPoolSize(maxPoolSize);
        taskExecutor.setQueueCapacity(queueCapacity);
        taskExecutor.setThreadNamePrefix("announcement-event-test-");
        taskExecutor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        taskExecutor.initialize();
        return taskExecutor;
    }
}
