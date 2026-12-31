package com.logiflow.delivery.application.code;

import com.logiflow.delivery.application.code.CodeCheck.Result;
import com.logiflow.delivery.domain.exception.code.CodeResendRefusedException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.entities.OneTimeCode;
import com.logiflow.delivery.domain.model.enums.CodePurpose;
import com.logiflow.delivery.domain.repository.OneTimeCodeStore;
import com.logiflow.delivery.domain.service.SmsSender;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(OutputCaptureExtension.class)
class OneTimeCodesTest {

    private static final Instant NOW = Instant.parse("2027-01-11T10:03:00Z");

    private final Delivery delivery = Delivery.from(Delivery.create(
            createCommand(UUID.randomUUID(), "client", PICKUP, DESTINATION, PARCEL),
            UUID.randomUUID(), REFERENCE, PRICE, UUID.randomUUID(), NOW));
    private final Map<CodePurpose, OneTimeCode> rows = new EnumMap<>(CodePurpose.class);
    private final List<String> messages = new ArrayList<>();
    private final Deque<Integer> values = new ArrayDeque<>(List.of(1234, 1234, 987654, 555555));

    private Instant now = NOW;
    private SmsSender sms = (phone, text) -> messages.add(phone + " " + text);

    private final OneTimeCodes codes = new OneTimeCodes(new OneTimeCodeStore() {
        @Override
        public List<OneTimeCode> lock(UUID deliveryId) {
            return deliveryId.equals(delivery.id()) ? List.copyOf(rows.values()) : List.of();
        }

        @Override
        public void insert(OneTimeCode code) {
            assertNull(rows.put(code.purpose(), code));
        }

        @Override
        public void update(OneTimeCode code) {
            assertNotNull(rows.put(code.purpose(), code));
        }
    }, (phone, text) -> sms.send(phone, text), new Clock() {
        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }, new Random() {
        @Override
        public int nextInt(int bound) {
            assertEquals(1_000_000, bound);
            return values.pop();
        }
    });

    @BeforeEach
    void beginTransaction() {
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    private void commit() {
        TransactionSynchronizationManager.getSynchronizations()
                .forEach(TransactionSynchronization::afterCommit);
        clearTransaction();
        beginTransaction();
    }

    private Result verify(CodePurpose purpose, String value) {
        return codes.verify(delivery.id(), purpose, value).result();
    }

    @Test
    void sendsTheCodeToTheSenderOnlyAfterTheCommit() {
        CodeStatus status = codes.send(delivery, CodePurpose.PICKUP);
        assertEquals(List.of(), messages);
        commit();

        assertEquals(1, messages.size());
        assertTrue(messages.get(0).startsWith(PICKUP.contact().phoneNumber() + " "));
        assertTrue(messages.get(0).contains("001234"));
        assertEquals(new CodeStatus(NOW.plusSeconds(600), 3, 3, NOW.plusSeconds(60)), status);
        assertFalse(rows.toString().contains("001234"));
    }

    @Test
    void theRecipientReceivesAnotherCode() {
        codes.send(delivery, CodePurpose.PICKUP);
        // The generator gives 1234 again, which is refused.
        codes.send(delivery, CodePurpose.DROP_OFF);
        commit();

        assertTrue(messages.get(1).startsWith(DESTINATION.contact().phoneNumber() + " "));
        assertTrue(messages.get(1).contains("987654"));
        assertEquals(Result.WRONG, verify(CodePurpose.DROP_OFF, "001234"));
        assertEquals(Result.ACCEPTED, verify(CodePurpose.DROP_OFF, "987654"));
        assertEquals(Result.ACCEPTED, verify(CodePurpose.PICKUP, "001234"));
    }

    @Test
    void theSenderReceivesTheCodeOfTheReturn() {
        codes.send(delivery, CodePurpose.RETURN);
        commit();
        assertTrue(messages.get(0).startsWith(PICKUP.contact().phoneNumber() + " "));
        assertTrue(messages.get(0).contains("return code"));
        assertEquals(Result.WRONG, verify(CodePurpose.RETURN, "000000"));
        assertEquals(Result.ACCEPTED, verify(CodePurpose.RETURN, "001234"));
    }

    @Test
    void aCodeIsUsedOnce() {
        codes.send(delivery, CodePurpose.PICKUP);
        assertEquals(new CodeCheck(Result.WRONG, 2),
                codes.verify(delivery.id(), CodePurpose.PICKUP, "000000"));
        assertEquals(Result.ACCEPTED, verify(CodePurpose.PICKUP, "001234"));
        assertEquals(NOW, rows.get(CodePurpose.PICKUP).consumedAt());
        assertEquals(Result.ALREADY_USED, verify(CodePurpose.PICKUP, "001234"));
    }

    @Test
    void threeErrorsBlockEvenTheRightCode() {
        codes.send(delivery, CodePurpose.PICKUP);
        for (int attemptsLeft = 2; attemptsLeft >= 0; attemptsLeft--) {
            assertEquals(new CodeCheck(Result.WRONG, attemptsLeft),
                    codes.verify(delivery.id(), CodePurpose.PICKUP, "000000"));
        }
        assertEquals(Result.BLOCKED, verify(CodePurpose.PICKUP, "001234"));
    }

    // Another driver arrives after a breakdown.
    @Test
    void aNewArrivalReplacesTheCodeOfThePreviousDriver() {
        codes.start(delivery, CodePurpose.PICKUP);
        for (int error = 0; error < 3; error++) {
            codes.verify(delivery.id(), CodePurpose.PICKUP, "000000");
        }
        CodeStatus status = codes.start(delivery, CodePurpose.PICKUP);
        assertEquals(new CodeStatus(NOW.plusSeconds(600), 3, 3, NOW.plusSeconds(60)), status);
        assertEquals(Result.WRONG, verify(CodePurpose.PICKUP, "001234"));
        assertEquals(Result.ACCEPTED, verify(CodePurpose.PICKUP, "987654"));
    }

    @Test
    void anExpiredCodeIsRefused() {
        codes.send(delivery, CodePurpose.PICKUP);
        now = NOW.plusSeconds(600);
        assertEquals(Result.EXPIRED, verify(CodePurpose.PICKUP, "001234"));
    }

    @Test
    void aResendInvalidatesThePreviousCode() {
        codes.send(delivery, CodePurpose.PICKUP);
        assertThrows(CodeResendRefusedException.class,
                () -> codes.send(delivery, CodePurpose.PICKUP));

        now = NOW.plusSeconds(60);
        assertEquals(2, codes.send(delivery, CodePurpose.PICKUP).resendsLeft());
        assertEquals(Result.WRONG, verify(CodePurpose.PICKUP, "001234"));
        assertEquals(Result.ACCEPTED, verify(CodePurpose.PICKUP, "987654"));
    }

    @Test
    void aMalformedValueIsNotCounted() {
        codes.send(delivery, CodePurpose.PICKUP);
        for (String value : new String[]{null, "", "12345", "1234567", "12a456"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> codes.verify(delivery.id(), CodePurpose.PICKUP, value));
        }
        assertEquals(3, rows.get(CodePurpose.PICKUP).attemptsLeft());
        assertEquals(Result.NOT_SENT, verify(CodePurpose.DROP_OFF, "001234"));
    }

    @Test
    void onlyTheConsumedValueIsRecognized() {
        codes.send(delivery, CodePurpose.PICKUP);
        assertFalse(codes.wasUsedWith(delivery.id(), CodePurpose.PICKUP, "001234"));
        verify(CodePurpose.PICKUP, "001234");
        assertTrue(codes.wasUsedWith(delivery.id(), CodePurpose.PICKUP, "001234"));
        assertFalse(codes.wasUsedWith(delivery.id(), CodePurpose.PICKUP, "000000"));
        assertFalse(codes.wasUsedWith(delivery.id(), CodePurpose.PICKUP, null));
        assertFalse(codes.wasUsedWith(delivery.id(), CodePurpose.DROP_OFF, "001234"));
    }

    @Test
    void theStatusIsReadWithoutSendingAnything() {
        assertTrue(codes.status(delivery.id(), CodePurpose.PICKUP).isEmpty());
        CodeStatus sent = codes.send(delivery, CodePurpose.PICKUP);
        commit();
        assertEquals(sent, codes.status(delivery.id(), CodePurpose.PICKUP).orElseThrow());
        assertEquals(1, messages.size());
    }

    @Test
    void aFailedMessageNeverRevealsTheCode(CapturedOutput output) {
        sms = (phone, text) -> {
            throw new IllegalStateException(phone + " " + text);
        };
        codes.send(delivery, CodePurpose.PICKUP);
        commit();

        assertTrue(output.getAll().contains("Code not sent"));
        assertFalse(output.getAll().contains("001234"));
        assertFalse(output.getAll().contains(PICKUP.contact().phoneNumber()));
        // The code stays valid, and can be sent again.
        assertEquals(Result.ACCEPTED, verify(CodePurpose.PICKUP, "001234"));
    }
}
