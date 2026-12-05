package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.common.ConsumerGroupState;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

/** The fan-out consumer is set up as configured. */
class FanoutWiringIT extends AbstractIT {

    @Autowired
    private FanoutBarrier barrier;

    @Value("${app.fanout.group-id}")
    private String group;

    @Test
    void theGroupIsStableWithAllThreePartitionsAssigned() throws Exception {
        try (AdminClient admin = AdminClient.create(
                Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, SharedContainers.KAFKA.getBootstrapServers()))) {
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
                var description = admin.describeConsumerGroups(List.of(group)).all().get().get(group);
                assertThat(description.state().toString()).isEqualToIgnoringCase("STABLE");
                long assigned = description.members().stream()
                        .flatMap(m -> m.assignment().topicPartitions().stream())
                        .filter(p -> p.topic().equals(SharedContainers.TOPIC)).count();
                assertThat(assigned).isEqualTo(3);
            });
        }
    }

    @Test
    void afterAPostIsProcessedTheCommittedOffsetsEqualTheEndOffsets() {
        new PostFlow(client, auth, SeedUsers.ANN).newPost("wired");

        barrier.awaitIdle();

        assertThat(barrier.lag()).isZero();
    }
}
