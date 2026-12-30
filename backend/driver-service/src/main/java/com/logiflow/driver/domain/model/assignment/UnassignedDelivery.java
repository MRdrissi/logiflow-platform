package com.logiflow.driver.domain.model.assignment;

import com.logiflow.driver.domain.model.mission.Mission.TimeWindow;

import java.time.Instant;
import java.util.UUID;

// Alert for the administration. The fields are the body of the contract, section 6.13.
public record UnassignedDelivery(
        UUID deliveryId, String reference, String pickupCity, TimeWindow pickupWindow,
        Instant waitingSince,
        // The system no longer looks for a driver: the pickup window is closed, or the day of
        // the route has ended after a breakdown.
        boolean pickupMissed
) {}
