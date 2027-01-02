package com.logiflow.driver.infrastructure.messaging.tracking;

import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.infrastructure.messaging.DriverEventPublisher;
import com.logiflow.driver.infrastructure.messaging.MessageEnvelope;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

// Tells the tracking service which stops a driver visits, and in which order. Each message
// contains the whole route, so the latest one is always enough.
@Component
public class RoutePublisher {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JdbcTemplate jdbc;

    public RoutePublisher(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Stop(
            UUID deliveryId, StopType type, BigDecimal latitude, BigDecimal longitude,
            Instant startAt, Instant endAt, Instant completedAt
    ) {}

    public record Route(UUID driverId, LocalDate date, List<Stop> stops) {}

    @Transactional(propagation = Propagation.MANDATORY)
    public void updated(UUID routeId, int version, Route route, Instant now) {
        UUID messageId = UUID.randomUUID();
        var message = new MessageEnvelope(messageId, "RouteUpdated", 1,
                new MessageEnvelope.Aggregate("Route", routeId, version), now, messageId, route);
        jdbc.update(DriverEventPublisher.ENQUEUE, messageId.toString(), JSON.writeValueAsString(message));
    }
}
