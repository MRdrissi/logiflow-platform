package com.logiflow.driver.support;

import com.logiflow.driver.domain.model.mission.MissionStatus;

import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

public final class MissionRows {

    // Assignment belongs to US-03-04, so the tests write the rows themselves.
    private static final String INSERT = """
            INSERT INTO MISSIONS (
                MISSION_ID, DRIVER_ID, DELIVERY_ID, DELIVERY_REFERENCE, STATUS,
                ROUTE_REFERENCE, ROUTE_DATE,
                PICKUP_STREET, PICKUP_CITY, PICKUP_POSTAL_CODE, PICKUP_COUNTRY_CODE,
                PICKUP_LATITUDE, PICKUP_LONGITUDE, PICKUP_START_AT, PICKUP_END_AT,
                DESTINATION_STREET, DESTINATION_CITY, DESTINATION_COUNTRY_CODE,
                DESTINATION_LATITUDE, DESTINATION_LONGITUDE,
                DESTINATION_START_AT, DESTINATION_END_AT,
                PARCEL_CATEGORY, PARCEL_WEIGHT_KG, PARCEL_VOLUME_M3, PARCEL_FRAGILE,
                ASSIGNED_AT, ACKNOWLEDGED_AT, REMOVED_AT
            )
            VALUES (
                ?, ?, ?, ?, ?,
                'RT-038', DATE '2027-01-11',
                'Avenue Mohammed V', 'Rabat', '10000', 'MA',
                34.016, -6.835, ?, TIMESTAMP '2027-01-11 10:15:00 +00:00',
                'Avenue Hassan II', 'Salé', 'MA',
                34.038, -6.807,
                TIMESTAMP '2027-01-11 10:45:00 +00:00',
                TIMESTAMP '2027-01-11 11:15:00 +00:00',
                'DOCUMENTS', 0.5, 0.001536, 0,
                ?, ?, ?
            )
            """;

    private MissionRows() {
    }

    // Returns the mission identifier.
    public static String insert(
            JdbcTemplate jdbcTemplate, UUID driver, UUID delivery, String reference,
            MissionStatus status, Instant pickupStart, Instant assignedAt
    ) {
        String mission = UUID.randomUUID().toString();
        OffsetDateTime assigned = assignedAt.atOffset(ZoneOffset.UTC);
        boolean removed = status == MissionStatus.CANCELLED
                || status == MissionStatus.REASSIGNED;

        jdbcTemplate.update(INSERT,
                mission, driver.toString(), delivery.toString(),
                reference, status.name(),
                pickupStart.atOffset(ZoneOffset.UTC),
                assigned,
                status == MissionStatus.ACKNOWLEDGED ? assigned.plusSeconds(30) : null,
                removed ? assigned.plusSeconds(30) : null);

        return mission;
    }
}
