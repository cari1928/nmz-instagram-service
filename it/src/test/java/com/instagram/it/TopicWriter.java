package com.instagram.it;

import java.util.Map;

import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;

/** A plain producer on the shared broker, for raw messages (duplicates, garbage) that bypass the outbox. */
public class TopicWriter implements AutoCloseable {

    private final KafkaProducer<String, String> producer = new KafkaProducer<>(
            Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, SharedContainers.KAFKA.getBootstrapServers()),
            new StringSerializer(), new StringSerializer());

    /**
     * Sends one message to {@code post-published} and waits for the acknowledgement.
     *
     * @param key the record key
     * @param value the record value
     */
    public void send(String key, String value) {
        try {
            producer.send(new ProducerRecord<>(SharedContainers.TOPIC, key, value)).get();
        } catch (Exception e) {
            throw new IllegalStateException("Could not send the message", e);
        }
    }

    @Override
    public void close() {
        producer.close();
    }
}
