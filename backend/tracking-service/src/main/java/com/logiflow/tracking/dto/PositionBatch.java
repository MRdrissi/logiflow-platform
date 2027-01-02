package com.logiflow.tracking.dto;

import com.logiflow.tracking.domain.model.Position;

import java.util.List;
import java.util.Objects;

public record PositionBatch(List<Position> positions) {

    public static final int MAX_POSITIONS = 500;

    public PositionBatch {
        if (positions == null || positions.isEmpty() || positions.size() > MAX_POSITIONS
                || positions.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "A batch contains 1 to " + MAX_POSITIONS + " positions");
        }
    }
}
