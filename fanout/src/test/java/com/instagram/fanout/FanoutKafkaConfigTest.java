package com.instagram.fanout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.MessageListenerContainer;

import com.instagram.fanout.service.helpers.FanoutProperties;
import com.instagram.fanout.service.helpers.InvalidEventException;

class FanoutKafkaConfigTest {

    private final AtomicInteger skipped = new AtomicInteger();
    private final DefaultErrorHandler handler = FanoutKafkaConfig.build(
            new FanoutProperties("fanout", 3, 800, Duration.ofMillis(1)), (record, ex) -> skipped.incrementAndGet());
    private final ConsumerRecord<String, String> record = new ConsumerRecord<>("post-published", 0, 5L, "k", "v");

    /** Simulates the container redelivering the record after each failure; returns the number of deliveries. */
    private int deliveriesUntilSkipped(Exception failure) {
        int deliveries = 0;
        while (skipped.get() == 0 && deliveries < 10) {
            deliveries++;
            try {
                handler.handleRemaining(failure, List.of(record), mock(Consumer.class),
                        mock(MessageListenerContainer.class));
            } catch (RuntimeException retry) {
                // "record in retry": the container will redeliver it
            }
        }
        return deliveries;
    }

    @Test
    void aRetryableFailureIsRetriedThreeTimesThenSkipped() {
        // 1 first attempt + 3 retries = 4 deliveries, then the recoverer skips the record
        assertThat(deliveriesUntilSkipped(new IllegalStateException("redis down"))).isEqualTo(4);
        assertThat(skipped).hasValue(1);
    }

    @Test
    void aBadPayloadIsSkippedAtOnceWithoutRetries() {
        assertThat(deliveriesUntilSkipped(new InvalidEventException("bad"))).isEqualTo(1);
        assertThat(skipped).hasValue(1);
    }
}
