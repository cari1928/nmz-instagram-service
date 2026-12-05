package com.instagram.fanout;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import com.instagram.fanout.service.helpers.FanoutProperties;
import com.instagram.fanout.service.helpers.InvalidEventException;

import java.nio.charset.StandardCharsets;

/** Error handling of the fan-out listener: 3 retries with a fixed back-off, then log and skip (no DLQ yet). */
@Configuration
@EnableConfigurationProperties(FanoutProperties.class)
public class FanoutKafkaConfig {

    static final long RETRIES = 3;

    private static final Logger LOG = LoggerFactory.getLogger(FanoutKafkaConfig.class);

    /**
     * Builds the error handler used by every {@code @KafkaListener}. Bad payloads are skipped at once; other
     * failures are retried {@value #RETRIES} times, then skipped.
     *
     * @param properties the fan-out settings (back-off)
     * @return the handler
     */
    @Bean
    public DefaultErrorHandler fanoutErrorHandler(FanoutProperties properties) {
        return build(properties, FanoutKafkaConfig::logAndSkip);
    }

    static DefaultErrorHandler build(FanoutProperties properties, ConsumerRecordRecoverer recoverer) {
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer,
                new FixedBackOff(properties.retryBackoff().toMillis(), RETRIES));
        handler.addNotRetryableExceptions(InvalidEventException.class);
        return handler;
    }

    private static void logAndSkip(ConsumerRecord<?, ?> record, Exception failure) {
        var header = record.headers().lastHeader("eventId");
        String eventId = header == null ? "?" : new String(header.value(), StandardCharsets.UTF_8);
        LOG.error("Skipping PostPublished event {} (key {}, offset {}-{}@{}): {}", eventId, record.key(),
                record.topic(), record.partition(), record.offset(), record.value(), failure);
    }
}
