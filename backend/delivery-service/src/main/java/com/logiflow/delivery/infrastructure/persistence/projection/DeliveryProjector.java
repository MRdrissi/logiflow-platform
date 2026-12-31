package com.logiflow.delivery.infrastructure.persistence.projection;

import com.logiflow.delivery.domain.event.DeliveryEvent;
import com.logiflow.delivery.domain.event.DeliveryResumed;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.valueobjects.location.Address;

import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.ZoneOffset;
import java.util.List;

// Called only with a validated aggregate, inside the append or rebuild transaction.
public final class DeliveryProjector {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final JdbcTemplate jdbc;

    public DeliveryProjector(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // Append supplies the validated history. Streaming rebuild supplies one event at a time.
    public void project(Delivery snapshot, List<DeliveryEvent> events) {
        String id = snapshot.id().toString();
        Integer version = jdbc.queryForObject("""
                SELECT COALESCE(MAX(AGGREGATE_VERSION), 0)
                FROM DELIVERY_READ_MODEL WHERE DELIVERY_ID = ?
                """, Integer.class, id);
        if (version == null) {
            throw new IllegalStateException("Missing projection version");
        }
        if (version >= snapshot.version()) {
            return;
        }

        int nextVersion = version + 1;
        int steps = snapshot.version() - version;
        if (steps > events.size() || (version > 0 && steps != 1)) {
            throw new IllegalStateException("Unexpected projection sequence");
        }

        var assignment = snapshot.assignment();
        String driver = assignment == null ? null : assignment.driverId().toString();
        String route = assignment == null ? null : assignment.routeId().toString();
        var cancellation = snapshot.cancellation();
        String reason = cancellation == null ? null : cancellation.reason().name();
        String comment = cancellation == null ? null : cancellation.comment();
        int rows;
        if (version == 0) {
            // A full snapshot also handles an existing stream first updated after V6.
            rows = jdbc.update("""
                    INSERT INTO DELIVERY_READ_MODEL
                    (DELIVERY_ID, CLIENT_ID, PUBLIC_REFERENCE, PICKUP_JSON, DESTINATION_JSON,
                     PARCEL_JSON, PICKUP_ADDRESS, DESTINATION_ADDRESS, PRICE_MAD, STATUS,
                     AGGREGATE_VERSION, CREATED_AT, UPDATED_AT, CANCEL_REASON, CANCEL_COMMENT,
                     DRIVER_ID, ROUTE_ID)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, snapshot.clientId(), snapshot.reference(),
                    JSON.writeValueAsString(snapshot.pickup()),
                    JSON.writeValueAsString(snapshot.destination()),
                    JSON.writeValueAsString(snapshot.parcel()),
                    format(snapshot.pickup().address()), format(snapshot.destination().address()),
                    snapshot.price().amount(), snapshot.status().name(), snapshot.version(),
                    snapshot.createdAt().atOffset(ZoneOffset.UTC),
                    snapshot.updatedAt().atOffset(ZoneOffset.UTC),
                    reason, comment, driver, route);
        } else {
            rows = jdbc.update("""
                    UPDATE DELIVERY_READ_MODEL SET STATUS = ?, AGGREGATE_VERSION = ?,
                        UPDATED_AT = ?, CANCEL_REASON = ?, CANCEL_COMMENT = ?,
                        DRIVER_ID = ?, ROUTE_ID = ?
                    WHERE DELIVERY_ID = ? AND AGGREGATE_VERSION = ?
                      AND STATUS IN ('REQUESTED', 'SCHEDULED', 'PICKING_UP', 'IN_TRANSIT') AND CLIENT_ID = ?
                    """, snapshot.status().name(), snapshot.version(),
                    snapshot.updatedAt().atOffset(ZoneOffset.UTC), reason, comment,
                    driver, route, id, version, snapshot.clientId());
        }
        if (rows != 1) {
            throw new IllegalStateException("Delivery projection was not applied");
        }

        // A stream predating its read row needs all steps on its first append.
        for (int index = events.size() - steps; index < events.size(); index++) {
            DeliveryEvent event = events.get(index);
            var metadata = event.metadata();
            if (!metadata.deliveryId().equals(snapshot.id()) || metadata.aggregateVersion() != nextVersion) {
                throw new IllegalStateException("Unexpected timeline sequence");
            }
            int written = jdbc.update("""
                    INSERT INTO DELIVERY_TIMELINE
                    (DELIVERY_ID, AGGREGATE_VERSION, EVENT_TYPE, OCCURRED_AT, ESTIMATED_ARRIVAL_AT)
                    VALUES (?, ?, ?, ?, ?)
                    """, id, nextVersion, event.eventType(), metadata.occurredAt().atOffset(ZoneOffset.UTC),
                    event instanceof DeliveryResumed resumed
                            ? resumed.estimatedArrivalAt().atOffset(ZoneOffset.UTC) : null);
            if (written != 1) {
                throw new IllegalStateException("Delivery timeline was not applied");
            }
            nextVersion++;
        }
    }

    private static String format(Address address) {
        String postal = address.postalCode() == null ? "" : address.postalCode() + " ";
        return address.street() + ", " + postal + address.city() + ", " + address.countryCode();
    }
}
