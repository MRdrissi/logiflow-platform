package com.logiflow.tracking.dto;

import java.time.Instant;

public record ApiError(
        int status,
        String code,
        String message,
        String path,
        Instant timestamp
) {
}
