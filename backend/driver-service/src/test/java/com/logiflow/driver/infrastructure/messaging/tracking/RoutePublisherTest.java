package com.logiflow.driver.infrastructure.messaging.tracking;

import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.infrastructure.messaging.DeliveryEnvelope;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// Both directions between this service and the tracking service.
class RoutePublisherTest {

    private static final Instant NOW = Instant.parse("2027-01-11T10:00:00Z");

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void theStopsArePublishedInOrderWithTheirWindow() {
        UUID route = UUID.randomUUID();
        UUID driver = UUID.randomUUID();
        UUID delivery = UUID.randomUUID();
        new RoutePublisher(jdbc).updated(route, 7, new RoutePublisher.Route(driver, LocalDate.of(2027, 1, 11),
                List.of(new RoutePublisher.Stop(delivery, StopType.DROP_OFF, new BigDecimal("34.010000"),
                        new BigDecimal("-6.830000"), NOW, NOW.plusSeconds(1800), null))), NOW);

        var content = ArgumentCaptor.forClass(Object.class);
        verify(jdbc).update(anyString(), anyString(), content.capture());
        var message = json.readTree((String) content.getValue());
        assertEquals("RouteUpdated", message.path("type").stringValue());
        assertEquals(json.valueToTree(Map.of("type", "Route", "id", route, "version", 7)),
                message.path("aggregate"));
        assertEquals(json.readTree("""
                {"driverId": "%s", "date": "2027-01-11", "stops": [{"deliveryId": "%s", "type": "DROP_OFF",
                 "latitude": 34.010000, "longitude": -6.830000, "startAt": "2027-01-11T10:00:00Z",
                 "endAt": "2027-01-11T10:30:00Z", "completedAt": null}]}
                """.formatted(driver, delivery)), message.path("payload"));
    }

    @Test
    void aForecastDelayNeverMovesTheDriver() {
        var handler = new DriverPositionHandler(jdbc, Clock.systemUTC());
        for (String type : List.of("DeliveryDelayForecast", "DeliveryDelayResolved")) {
            handler.handle(event(type));
        }
        assertThrows(IllegalArgumentException.class, () -> handler.handle(event("Unknown")));
        verifyNoInteractions(jdbc);
    }

    private DeliveryEnvelope event(String type) {
        return json.readValue("""
                {"messageId": "%1$s", "type": "%2$s", "schemaVersion": 1,
                 "aggregate": {"type": "Tour", "id": "%1$s", "version": 1},
                 "occurredAt": "2027-01-11T10:00:00Z", "correlationId": "%1$s", "payload": {}}
                """.formatted(UUID.randomUUID(), type), DeliveryEnvelope.class);
    }
}
