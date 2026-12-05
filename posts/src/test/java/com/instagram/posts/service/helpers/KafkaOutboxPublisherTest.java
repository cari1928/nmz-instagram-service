package com.instagram.posts.service.helpers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import com.instagram.posts.dto.PendingEvent;

@SuppressWarnings("unchecked")
class KafkaOutboxPublisherTest {

    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    private final KafkaOutboxPublisher publisher = new KafkaOutboxPublisher(kafka);

    @Test
    void sendsToTheTopicWithTheAuthorAsKeyThePayloadAsValueAndTheEventIdHeader() {
        UUID eventId = UUID.randomUUID();
        String payload = "{\"postId\":\"p1\",\"authorId\":\"a1\",\"createdAt\":\"2026-12-05T10:00:00Z\"}";
        when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        publisher.publish(new PendingEvent(eventId, "PostPublished", payload));

        ArgumentCaptor<ProducerRecord<String, String>> sent = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka).send(sent.capture());
        assertThat(sent.getValue().topic()).isEqualTo("post-published");
        assertThat(sent.getValue().key()).isEqualTo("a1");
        assertThat(sent.getValue().value()).isEqualTo(payload);
        assertThat(sent.getValue().headers().lastHeader("eventId").value())
                .isEqualTo(eventId.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void aFailedSendIsReportedAsAnException() {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("broker down")));

        assertThatThrownBy(() -> publisher.publish(new PendingEvent(UUID.randomUUID(), "PostPublished",
                "{\"authorId\":\"a1\"}"))).isInstanceOf(IllegalStateException.class);
    }
}
