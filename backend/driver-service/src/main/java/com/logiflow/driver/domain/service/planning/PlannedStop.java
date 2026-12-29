package com.logiflow.driver.domain.service.planning;

import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Position;

import java.math.BigDecimal;
import java.time.Instant;

// The mission is only an identifier shared by a pickup and its drop-off.
public record PlannedStop(
        String mission, StopType type, Position position,
        Instant startAt, Instant endAt,
        BigDecimal weightKg, BigDecimal volumeM3, Instant completedAt
) {}
