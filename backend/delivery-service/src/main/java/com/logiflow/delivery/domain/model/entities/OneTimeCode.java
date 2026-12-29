package com.logiflow.delivery.domain.model.entities;

import com.logiflow.delivery.domain.exception.code.CodeResendRefusedException;
import com.logiflow.delivery.domain.exception.code.CodeResendRefusedException.Reason;
import com.logiflow.delivery.domain.model.enums.CodePurpose;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

// The current code of one delivery for one purpose. Only its hash is known here.
public record OneTimeCode(
        UUID deliveryId,
        CodePurpose purpose,
        String hash,
        Instant sentAt,
        int resends,
        int errors,
        Instant consumedAt
) {

    // Set by the SFD.
    public static final Duration VALIDITY = Duration.ofMinutes(10);
    public static final int MAX_ERRORS = 3;

    // Not set by the SFD: decided in SDA-186.
    public static final int MAX_RESENDS = 3;
    public static final Duration RESEND_DELAY = Duration.ofMinutes(1);

    public enum State {
        USABLE,
        CONSUMED,
        EXPIRED,
        BLOCKED
    }

    public static OneTimeCode first(UUID deliveryId, CodePurpose purpose, String hash, Instant now) {
        return new OneTimeCode(deliveryId, purpose, hash, now, 0, 0, null);
    }

    // An expired or blocked code can be replaced, within the limit.
    public void requireResendable(Instant now) {
        if (consumedAt != null) {
            throw new CodeResendRefusedException(Reason.ALREADY_USED);
        }
        if (resends >= MAX_RESENDS) {
            throw new CodeResendRefusedException(Reason.LIMIT_REACHED);
        }
        if (now.isBefore(resendAt())) {
            throw new CodeResendRefusedException(Reason.TOO_SOON);
        }
    }

    public OneTimeCode replace(String newHash, Instant now) {
        requireResendable(now);
        return new OneTimeCode(deliveryId, purpose, newHash, now, resends + 1, 0, null);
    }

    public State state(Instant now) {
        if (consumedAt != null) {
            return State.CONSUMED;
        }
        if (errors >= MAX_ERRORS) {
            return State.BLOCKED;
        }
        return now.isBefore(expiresAt()) ? State.USABLE : State.EXPIRED;
    }

    public OneTimeCode fail() {
        return new OneTimeCode(deliveryId, purpose, hash, sentAt, resends, errors + 1, null);
    }

    public OneTimeCode consume(Instant now) {
        return new OneTimeCode(deliveryId, purpose, hash, sentAt, resends, errors, now);
    }

    public Instant expiresAt() {
        return sentAt.plus(VALIDITY);
    }

    public Instant resendAt() {
        return sentAt.plus(RESEND_DELAY);
    }

    public int attemptsLeft() {
        return Math.max(0, MAX_ERRORS - errors);
    }

    public int resendsLeft() {
        return MAX_RESENDS - resends;
    }
}
