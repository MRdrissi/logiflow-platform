package com.logiflow.delivery.domain.model.entities;

import com.logiflow.delivery.domain.exception.code.CodeResendRefusedException;
import com.logiflow.delivery.domain.exception.code.CodeResendRefusedException.Reason;
import com.logiflow.delivery.domain.model.entities.OneTimeCode.State;
import com.logiflow.delivery.domain.model.enums.CodePurpose;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OneTimeCodeTest {

    private static final Instant SENT = Instant.parse("2027-01-11T10:03:00Z");
    private static final Duration MINUTE = Duration.ofMinutes(1);

    private final OneTimeCode code =
            OneTimeCode.first(UUID.randomUUID(), CodePurpose.PICKUP, "first", SENT);

    @Test
    void expiresAfterTenMinutes() {
        assertEquals(State.USABLE, code.state(SENT.plusSeconds(599)));
        assertEquals(State.EXPIRED, code.state(SENT.plusSeconds(600)));
    }

    @Test
    void isBlockedByTheThirdError() {
        OneTimeCode twice = code.fail().fail();
        assertEquals(State.USABLE, twice.state(SENT));
        assertEquals(1, twice.attemptsLeft());
        assertEquals(State.BLOCKED, twice.fail().state(SENT));
    }

    @Test
    void aNewCodeStartsAgainWithoutErrors() {
        Instant later = SENT.plus(Duration.ofMinutes(20));
        OneTimeCode replaced = code.fail().fail().fail().replace("second", later);

        assertEquals("second", replaced.hash());
        assertEquals(State.USABLE, replaced.state(later));
        assertEquals(3, replaced.attemptsLeft());
        assertEquals(2, replaced.resendsLeft());
    }

    @Test
    void limitsTheResends() {
        assertRefused(Reason.TOO_SOON, code, SENT.plusSeconds(59));
        assertRefused(Reason.ALREADY_USED, code.consume(SENT), SENT.plus(MINUTE));

        OneTimeCode last = code;
        for (int resend = 1; resend <= 3; resend++) {
            last = last.replace("code" + resend, SENT.plus(MINUTE.multipliedBy(resend)));
        }
        assertEquals(0, last.resendsLeft());
        assertRefused(Reason.LIMIT_REACHED, last, SENT.plus(Duration.ofHours(1)));
    }

    private static void assertRefused(Reason reason, OneTimeCode code, Instant now) {
        assertEquals(reason, assertThrows(CodeResendRefusedException.class,
                () -> code.replace("other", now)).reason());
    }
}
