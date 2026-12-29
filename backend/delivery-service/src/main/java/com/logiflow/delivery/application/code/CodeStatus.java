package com.logiflow.delivery.application.code;

import com.logiflow.delivery.domain.model.entities.OneTimeCode;

import java.time.Instant;

// What the driver may see: never the value or its hash.
public record CodeStatus(Instant expiresAt, int attemptsLeft, int resendsLeft, Instant resendAt) {

    static CodeStatus of(OneTimeCode code) {
        return new CodeStatus(code.expiresAt(), code.attemptsLeft(),
                code.resendsLeft(), code.resendAt());
    }
}
