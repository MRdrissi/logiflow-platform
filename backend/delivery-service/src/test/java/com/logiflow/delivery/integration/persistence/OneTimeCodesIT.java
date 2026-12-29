package com.logiflow.delivery.integration.persistence;

import com.logiflow.delivery.application.code.CodeCheck;
import com.logiflow.delivery.application.code.CodeCheck.Result;
import com.logiflow.delivery.application.code.OneTimeCodes;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.entities.OneTimeCode;
import com.logiflow.delivery.domain.model.enums.CodePurpose;
import com.logiflow.delivery.domain.repository.OneTimeCodeStore;
import com.logiflow.delivery.domain.service.SmsSender;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

// The transactions are committed, so each test deletes its codes.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class OneTimeCodesIT {

    @MockitoBean
    private SmsSender sms;

    @Autowired
    private OneTimeCodes codes;

    @Autowired
    private OneTimeCodeStore store;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Delivery delivery = Delivery.from(Delivery.create(
            createCommand(UUID.randomUUID(), "client", PICKUP, DESTINATION, PARCEL),
            UUID.randomUUID(), REFERENCE, PRICE, UUID.randomUUID(), Instant.now()));

    private TransactionTemplate transaction() {
        return new TransactionTemplate(transactionManager);
    }

    @AfterEach
    void cleanup() {
        executor.shutdownNow();
        jdbcTemplate.update("DELETE FROM ONE_TIME_CODES WHERE DELIVERY_ID = ?",
                delivery.id().toString());
    }

    private String sendPickupCode() {
        transaction().executeWithoutResult(status -> codes.send(delivery, CodePurpose.PICKUP));

        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(sms).send(eq(PICKUP.contact().phoneNumber()), text.capture());
        Matcher value = Pattern.compile("LogiFlow: ([0-9]{6}) is").matcher(text.getValue());
        assertTrue(value.find());
        return value.group(1);
    }

    private CodeCheck check(String value) {
        return transaction().execute(status ->
                codes.verify(delivery.id(), CodePurpose.PICKUP, value));
    }

    private static String wrong(String value) {
        return value.equals("000000") ? "000001" : "000000";
    }

    @Test
    void shouldStoreOnlyTheHashAndConsumeTheCodeOnce() {

        String value = sendPickupCode();

        String hash = jdbcTemplate.queryForObject(
                "SELECT CODE_HASH FROM ONE_TIME_CODES WHERE DELIVERY_ID = ?",
                String.class, delivery.id().toString());
        assertFalse(hash.contains(value));

        assertEquals(new CodeCheck(Result.WRONG, 2), check(wrong(value)));
        assertEquals(Result.ACCEPTED, check(value).result());
        assertEquals(Result.ALREADY_USED, check(value).result());
    }

    @Test
    void shouldRestoreAStoredCode() {

        Instant sentAt = Instant.parse("2027-01-11T10:03:00.123456789Z");
        OneTimeCode first = OneTimeCode.first(delivery.id(), CodePurpose.DROP_OFF, "hash", sentAt);
        OneTimeCode used = first.replace("other", sentAt.plusSeconds(60)).fail()
                .consume(sentAt.plusSeconds(90));

        transaction().executeWithoutResult(status -> {
            store.insert(first);
            assertEquals(List.of(first), store.lock(delivery.id()));
            store.update(used);
            assertEquals(List.of(used), store.lock(delivery.id()));
        });
    }

    @Test
    void shouldSendNothingAfterARollback() {

        transaction().executeWithoutResult(status -> {
            codes.send(delivery, CodePurpose.PICKUP);
            status.setRollbackOnly();
        });

        verify(sms, never()).send(any(), any());
        assertEquals(Result.NOT_SENT, check("123456").result());
    }

    @Test
    void shouldRequireTheTransactionOfTheCaller() {
        assertThrows(IllegalTransactionStateException.class,
                () -> codes.send(delivery, CodePurpose.PICKUP));
        assertThrows(IllegalTransactionStateException.class,
                () -> codes.verify(delivery.id(), CodePurpose.PICKUP, "123456"));
    }

    @Test
    void shouldAcceptOnlyOneOfTwoSimultaneousChecks() throws Exception {

        String value = sendPickupCode();

        Future<CodeCheck> second = transaction().execute(status -> {
            assertTrue(codes.verify(delivery.id(), CodePurpose.PICKUP, value).accepted());
            Future<CodeCheck> submitted = executor.submit(() -> check(value));
            assertThrows(TimeoutException.class, () -> submitted.get(1, TimeUnit.SECONDS));
            return submitted;
        });

        assertEquals(Result.ALREADY_USED, second.get(30, TimeUnit.SECONDS).result());
    }
}
