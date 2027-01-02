package com.logiflow.notification.dto;

import java.time.Instant;

public record ApiError(
        int status,
        String code,
        String message,
        String path,
        Instant timestamp
) {
}
