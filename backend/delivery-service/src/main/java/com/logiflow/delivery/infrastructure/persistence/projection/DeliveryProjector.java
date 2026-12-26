package com.logiflow.delivery.infrastructure.persistence.projection;

import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.valueobjects.location.Address;

import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.ZoneOffset;

// Called only with a validated aggregate, inside the append or rebuild transaction.
public final class DeliveryProjector {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final JdbcTemplate jdbc;

    public DeliveryProjector(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void project(Delivery snapshot) {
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

        var cancellation = snapshot.cancellation();
        int rows;
        if (version == 0) {
            // A full snapshot also handles an existing stream first updated after V6.
            rows = jdbc.update("""
                    INSERT INTO DELIVERY_READ_MODEL
                    (DELIVERY_ID, CLIENT_ID, PUBLIC_REFERENCE, PICKUP_JSON, DESTINATION_JSON,
                     PARCEL_JSON, PICKUP_ADDRESS, DESTINATION_ADDRESS, PRICE_MAD, STATUS,
                     AGGREGATE_VERSION, CREATED_AT, UPDATED_AT, CANCEL_REASON, CANCEL_COMMENT)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, snapshot.clientId(), snapshot.reference(),
                    JSON.writeValueAsString(snapshot.pickup()),
                    JSON.writeValueAsString(snapshot.destination()),
                    JSON.writeValueAsString(snapshot.parcel()),
                    format(snapshot.pickup().address()), format(snapshot.destination().address()),
                    snapshot.price().amount(), snapshot.status().name(), snapshot.version(),
                    snapshot.createdAt().atOffset(ZoneOffset.UTC),
                    snapshot.updatedAt().atOffset(ZoneOffset.UTC),
                    cancellation == null ? null : cancellation.reason().name(),
                    cancellation == null ? null : cancellation.comment());
        } else {
            if (cancellation == null || snapshot.version() != version + 1) {
                throw new IllegalStateException("Unexpected projection sequence");
            }
            rows = jdbc.update("""
                    UPDATE DELIVERY_READ_MODEL SET STATUS = 'CANCELLED',
                        AGGREGATE_VERSION = ?, UPDATED_AT = ?, CANCEL_REASON = ?, CANCEL_COMMENT = ?
                    WHERE DELIVERY_ID = ? AND AGGREGATE_VERSION = ? AND STATUS = 'REQUESTED'
                      AND CLIENT_ID = ?
                    """, snapshot.version(), snapshot.updatedAt().atOffset(ZoneOffset.UTC),
                    cancellation.reason().name(), cancellation.comment(), id, version, snapshot.clientId());
        }
        if (rows != 1) {
            throw new IllegalStateException("Delivery projection was not applied");
        }
    }

    private static String format(Address address) {
        String postal = address.postalCode() == null ? "" : address.postalCode() + " ";
        return address.street() + ", " + postal + address.city() + ", " + address.countryCode();
    }
}
