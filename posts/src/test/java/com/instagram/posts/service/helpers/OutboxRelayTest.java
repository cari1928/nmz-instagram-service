package com.instagram.posts.service.helpers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import com.instagram.posts.dao.repository.OutboxRelayRepository;
import com.instagram.posts.dto.PendingEvent;

class OutboxRelayTest {

    private final OutboxRelayRepository repository = mock(OutboxRelayRepository.class);
    private final OutboxPublisher publisher = mock(OutboxPublisher.class);
    private final TransactionTemplate tx = mock(TransactionTemplate.class);
    private OutboxRelay relay;

    @BeforeEach
    void setUp() {
        doAnswer(inv -> {
            inv.<Consumer<TransactionStatus>>getArgument(0).accept(null);
            return null;
        }).when(tx).executeWithoutResult(any());
        relay = new OutboxRelay(repository, publisher, tx, new OutboxProperties(Duration.ofMillis(500), 100));
    }

    @Test
    void sendsInRepositoryOrderAndMarksOnlyAfterTheAcknowledgements() {
        List<PendingEvent> batch = events(3);
        when(repository.lockBatch(100)).thenReturn(batch);

        relay.run();

        InOrder order = inOrder(publisher, repository);
        batch.forEach(e -> order.verify(publisher).publish(e));
        order.verify(repository).markPublished(ids(batch));
    }

    @Test
    void anEmptyBatchSendsAndUpdatesNothing() {
        when(repository.lockBatch(100)).thenReturn(List.of());

        relay.run();

        verifyNoInteractions(publisher);
        verify(repository).markPublished(List.of());
    }

    @Test
    void aFailureOnTheNthEventMarksTheEarlierOnesAndNeverThrows() {
        List<PendingEvent> batch = events(4);
        when(repository.lockBatch(100)).thenReturn(batch);
        doThrow(new IllegalStateException("kafka down")).when(publisher).publish(batch.get(2));

        assertThatCode(relay::run).doesNotThrowAnyException();

        verify(repository).markPublished(ids(batch.subList(0, 2)));
        verify(publisher, never()).publish(batch.get(3));
    }

    @Test
    void aPublisherTimeoutIsTreatedLikeAFailure() {
        List<PendingEvent> batch = events(2);
        when(repository.lockBatch(100)).thenReturn(batch);
        doThrow(new IllegalStateException("not acknowledged", new java.util.concurrent.TimeoutException()))
                .when(publisher).publish(batch.get(0));

        assertThatCode(relay::run).doesNotThrowAnyException();

        verify(repository).markPublished(List.of());
        verify(publisher, never()).publish(batch.get(1));
    }

    @Test
    void anUnknownEventTypeStopsTheBatchWithNothingMarkedFromThatPoint() {
        PendingEvent good = new PendingEvent(UUID.randomUUID(), "PostPublished", "{}");
        PendingEvent unknown = new PendingEvent(UUID.randomUUID(), "SomethingElse", "{}");
        PendingEvent after = new PendingEvent(UUID.randomUUID(), "PostPublished", "{}");
        when(repository.lockBatch(100)).thenReturn(List.of(good, unknown, after));

        relay.run();

        verify(publisher).publish(good);
        verify(publisher, never()).publish(unknown);
        verify(publisher, never()).publish(after);
        verify(repository).markPublished(List.of(good.id()));
    }

    @Test
    void theConfiguredBatchSizeIsPassedToTheQuery() {
        relay = new OutboxRelay(repository, publisher, tx, new OutboxProperties(Duration.ofMillis(500), 7));
        when(repository.lockBatch(7)).thenReturn(List.of());

        relay.run();

        verify(repository).lockBatch(7);
    }

    @Test
    void aDatabaseFailureDoesNotEscapeTheScheduler() {
        when(repository.lockBatch(100)).thenThrow(new IllegalStateException("db down"));

        assertThatCode(relay::run).doesNotThrowAnyException();
    }

    @Test
    void theRelayIsNotCreatedWhenDisabledAndIsCreatedByDefault() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withBean(OutboxRelayRepository.class, () -> repository)
                .withBean(OutboxPublisher.class, () -> publisher)
                .withBean(TransactionTemplate.class, () -> tx)
                .withUserConfiguration(OutboxRelay.class)
                .withPropertyValues("app.outbox.poll-interval=PT0.5S", "app.outbox.batch-size=100");

        runner.run(ctx -> assertThat(ctx).hasSingleBean(OutboxRelay.class));
        runner.withPropertyValues("app.outbox.relay.enabled=false")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(OutboxRelay.class));
        assertThat(OutboxRelay.class.getAnnotation(ConditionalOnProperty.class).matchIfMissing()).isTrue();
    }

    private static List<PendingEvent> events(int n) {
        return java.util.stream.IntStream.range(0, n)
                .mapToObj(i -> new PendingEvent(UUID.randomUUID(), "PostPublished", "{\"authorId\":\"a\"}")).toList();
    }

    private static List<UUID> ids(List<PendingEvent> events) {
        return events.stream().map(PendingEvent::id).toList();
    }
}
