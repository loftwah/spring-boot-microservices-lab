package com.linkarooie.analyticsworker;

import java.time.LocalDate;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.CommonContainerStoppingErrorHandler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@SpringBootApplication
public class AnalyticsWorker {
    public static void main(String[] args) {
        SpringApplication.run(AnalyticsWorker.class, args);
    }

    @Bean
    CommonContainerStoppingErrorHandler stopAfterFailedDelivery() {
        // Preserve the failed record for replay after an operator restores the dependency.
        return new CommonContainerStoppingErrorHandler();
    }
}

@Component
class AnalyticsListener {
    static final String TOPIC = "linkarooie.analytics.events.v1";

    private final JdbcTemplate database;
    private final ObjectMapper json;

    AnalyticsListener(JdbcTemplate database, ObjectMapper json) {
        this.database = database;
        this.json = json;
    }

    @KafkaListener(topics = TOPIC)
    @Transactional
    public void accept(String delivery) {
        AnalyticsEvent event = json.readValue(delivery, AnalyticsEvent.class);
        int inserted = database.update("""
            INSERT INTO analytics_events (tenant_id, event_id, profile_id, occurred_on, event_type)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (tenant_id, event_id) DO NOTHING
            """, event.tenantId(), event.eventId(), event.profileId(), event.occurredOn(), event.eventType());

        if (inserted == 0) {
            return;
        }

        database.update("""
            INSERT INTO profile_analytics_daily (tenant_id, profile_id, occurred_on, event_count)
            VALUES (?, ?, ?, 1)
            ON CONFLICT (tenant_id, profile_id, occurred_on)
            DO UPDATE SET event_count = profile_analytics_daily.event_count + 1
            """, event.tenantId(), event.profileId(), event.occurredOn());
    }

    record AnalyticsEvent(String tenantId, String eventId, String profileId,
                          LocalDate occurredOn, String eventType) {}
}
