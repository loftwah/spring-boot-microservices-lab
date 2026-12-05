package com.linkarooie.analyticsworker;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
    properties = "logging.level.root=WARN")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AnalyticsReplayTest {
    private static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.1.2")
        .withEnv("KAFKA_NUM_PARTITIONS", "1");
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");
    private static final String GROUP = "linkarooie-analytics";
    private static final TopicPartition PARTITION = new TopicPartition(AnalyticsListener.TOPIC, 0);
    private static final Date DAY = Date.valueOf("2026-12-05");

    @Autowired KafkaTemplate<String, String> producer;
    @Autowired JdbcTemplate database;
    @Autowired KafkaListenerEndpointRegistry listeners;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        POSTGRES.start();
        KAFKA.start();
        properties.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @AfterAll
    void stopServices() {
        listeners.stop();
        KAFKA.stop();
        POSTGRES.stop();
    }

    @Test
    void countsLogicalEventsAndIsolatesTenants() throws Exception {
        try (var fixture = getClass().getResourceAsStream("/deliveries.jsonl");
             var reader = new BufferedReader(new InputStreamReader(fixture, StandardCharsets.UTF_8));
             var admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG,
                 KAFKA.getBootstrapServers()))) {
            List<String> deliveries = reader.lines().toList();
            for (String delivery : deliveries.subList(0, 4)) {
                producer.send(AnalyticsListener.TOPIC, 0, "links", delivery).get(10, TimeUnit.SECONDS);
            }
            awaitCommitted(admin, 4);

            List<String> fern = eventIds("fern");
            List<String> moss = eventIds("moss");
            long fernCount = dailyCount("fern");
            long mossCount = dailyCount("moss");
            System.out.printf("A,A,B → fern ids=%s count=%d; moss ids=%s count=%d%n",
                fern, fernCount, moss, mossCount);

            assertThat(fernCount).as("fern daily logical event count").isEqualTo(2);
            assertThat(fern).containsExactly("A", "B");
            assertThat(moss).containsExactly("A");
            assertThat(mossCount).isEqualTo(1);

            producer.send(AnalyticsListener.TOPIC, 0, "links", deliveries.get(4)).get(10, TimeUnit.SECONDS);
            awaitCommitted(admin, 5);
            System.out.printf("Transfer C → fern ids=%s count=%d; moss count=%d%n",
                eventIds("fern"), dailyCount("fern"), dailyCount("moss"));
            assertThat(eventIds("fern")).containsExactly("A", "B", "C");
            assertThat(dailyCount("fern")).isEqualTo(3);
            assertThat(dailyCount("moss")).isEqualTo(1);
        }
    }

    private void awaitCommitted(Admin admin, long expected) {
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            var offsets = admin.listConsumerGroupOffsets(GROUP).partitionsToOffsetAndMetadata()
                .get(5, TimeUnit.SECONDS);
            assertThat(offsets).containsKey(PARTITION);
            assertThat(offsets.get(PARTITION).offset()).isEqualTo(expected);
        });
    }

    private List<String> eventIds(String tenant) {
        return database.queryForList(
            "SELECT event_id FROM analytics_events WHERE tenant_id = ? ORDER BY event_id",
            String.class, tenant);
    }

    private long dailyCount(String tenant) {
        return database.queryForObject("""
            SELECT event_count FROM profile_analytics_daily
            WHERE tenant_id = ? AND profile_id = 'links' AND occurred_on = ?
            """, Long.class, tenant, DAY);
    }
}
