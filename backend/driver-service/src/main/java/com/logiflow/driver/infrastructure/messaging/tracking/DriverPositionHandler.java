package com.logiflow.driver.infrastructure.messaging.tracking;

import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.infrastructure.messaging.DeliveryEnvelope;
import com.logiflow.driver.infrastructure.messaging.consumer.MessageHandler;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;

// Keeps the latest position of each driver, which becomes the meeting point after a breakdown.
@Component
@ConditionalOnProperty(name = "logiflow.assignment.enabled", havingValue = "true")
public class DriverPositionHandler implements MessageHandler {

    private static final String TYPE = "DriverPositionRecorded";
    // For the notifications: the route of the driver does not depend on a forecast.
    private static final Set<String> FORECASTS = Set.of("DeliveryDelayForecast", "DeliveryDelayResolved");
    private static final Duration RETENTION = Duration.ofHours(24);

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public DriverPositionHandler(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public String queue() {
        return "LOGIFLOW_MESSAGING.TRACKING_EVENTS_Q";
    }

    @Override
    public String subscriber() {
        return "DRIVER_SERVICE";
    }

    @Override
    public void handle(DeliveryEnvelope event) {
        if (event.schemaVersion() != 1 || !TYPE.equals(event.type()) && !FORECASTS.contains(event.type())) {
            throw new IllegalArgumentException("Unsupported tracking event");
        }
        if (FORECASTS.contains(event.type())) {
            return;
        }

        UUID driver;
        Incident.Position position;
        Instant measuredAt;
        try {
            JsonNode body = event.payload();
            driver = UUID.fromString(body.path("driverId").stringValue());
            position = new Incident.Position(
                    body.path("latitude").decimalValue(), body.path("longitude").decimalValue());
            measuredAt = Instant.parse(body.path("measuredAt").stringValue());
        } catch (RuntimeException malformed) {
            // The cause may quote the position, and this exception is logged.
            throw new IllegalArgumentException("Invalid tracking event");
        }

        jdbc.update("""
                MERGE INTO DRIVER_POSITIONS p
                USING (SELECT ? DRIVER_ID, ? LATITUDE, ? LONGITUDE, ? MEASURED_AT FROM DUAL) n
                ON (p.DRIVER_ID = n.DRIVER_ID)
                WHEN MATCHED THEN UPDATE SET p.LATITUDE = n.LATITUDE, p.LONGITUDE = n.LONGITUDE,
                    p.MEASURED_AT = n.MEASURED_AT WHERE p.MEASURED_AT < n.MEASURED_AT
                WHEN NOT MATCHED THEN INSERT (DRIVER_ID, LATITUDE, LONGITUDE, MEASURED_AT)
                    VALUES (n.DRIVER_ID, n.LATITUDE, n.LONGITUDE, n.MEASURED_AT)
                """, driver.toString(), position.latitude(), position.longitude(), utc(measuredAt));
    }

    // One message every ten seconds and for each driver: their identifiers are deleted too.
    @Scheduled(initialDelayString = "${logiflow.assignment.retry-interval}",
            fixedDelayString = "${logiflow.assignment.retry-interval}")
    public void purge() {
        OffsetDateTime limit = utc(clock.instant().minus(RETENTION));
        jdbc.update("DELETE FROM DRIVER_POSITIONS WHERE MEASURED_AT < ?", limit);
        jdbc.update("DELETE FROM PROCESSED_MESSAGES WHERE MESSAGE_TYPE = ? AND PROCESSED_AT < ?",
                TYPE, limit);
    }

    private static OffsetDateTime utc(Instant at) {
        return at.atOffset(ZoneOffset.UTC);
    }
}
