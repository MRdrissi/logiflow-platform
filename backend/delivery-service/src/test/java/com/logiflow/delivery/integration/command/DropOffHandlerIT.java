package com.logiflow.delivery.integration.command;

import com.logiflow.delivery.application.command.DropOffHandler;
import com.logiflow.delivery.application.command.ReturnHandler;
import com.logiflow.delivery.domain.command.AssignDelivery;
import com.logiflow.delivery.domain.command.CollectParcel;
import com.logiflow.delivery.domain.command.FailAttempt;
import com.logiflow.delivery.domain.command.ReachPickup;
import com.logiflow.delivery.domain.command.RequireReturn;
import com.logiflow.delivery.domain.command.StartDropOff;
import com.logiflow.delivery.domain.command.StartPickup;
import com.logiflow.delivery.domain.command.StartReturn;
import com.logiflow.delivery.domain.event.DeliveryCompleted;
import com.logiflow.delivery.domain.event.DeliveryFailed;
import com.logiflow.delivery.domain.event.DeliveryRecipientVerified;
import com.logiflow.delivery.domain.exception.code.CodeRefusedException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.exception.delivery.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.model.enums.DeliveryOperation;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;
import com.logiflow.delivery.domain.model.valueobjects.DriverContact;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.domain.repository.DriverContactStore;
import com.logiflow.delivery.domain.service.SmsSender;
import com.logiflow.delivery.dto.DropOffView;
import com.logiflow.delivery.dto.ReturnView;
import com.logiflow.delivery.infrastructure.messaging.publisher.DeliveryEventPublisher;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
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
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;

// The transactions are really committed, so the test deletes its rows.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class DropOffHandlerIT {

    @MockitoBean
    private SmsSender sms;

    // A committed message would outlive its deleted delivery.
    @MockitoBean
    private DeliveryEventPublisher publisher;

    @Autowired
    private DropOffHandler dropOff;

    @Autowired
    private ReturnHandler returns;

    @Autowired
    private DeliveryEventStore store;

    @Autowired
    private DriverContactStore drivers;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final UUID id = UUID.randomUUID();
    private final UUID driver = UUID.randomUUID();
    private final String account = UUID.randomUUID().toString();

    @BeforeEach
    void leaveForTheDropOff() {
        var assignment = new DeliveryAssignment(driver, UUID.randomUUID());
        drivers.save(new DriverContact(driver, 1, "Youssef", "Alami",
                "+212600000004", "Renault", "Kangoo", account));
        store.append(Delivery.create(
                createCommand(UUID.randomUUID(), account, PICKUP, DESTINATION, PARCEL),
                id, "LF-" + id.toString().substring(0, 13), PRICE, UUID.randomUUID(), Instant.now()));
        store.append(store.load(id).orElseThrow().assign(
                new AssignDelivery(UUID.randomUUID(), id, 1, assignment), UUID.randomUUID(), Instant.now()));
        store.append(store.load(id).orElseThrow().startPickup(
                new StartPickup(UUID.randomUUID(), id, 2, assignment), UUID.randomUUID(), Instant.now()));
        store.append(store.load(id).orElseThrow().reachPickup(
                new ReachPickup(UUID.randomUUID(), id, 3, driver), UUID.randomUUID(), Instant.now()));
        store.append(store.load(id).orElseThrow().collect(
                new CollectParcel(UUID.randomUUID(), id, 4, driver), UUID.randomUUID(), Instant.now()));
        store.append(store.load(id).orElseThrow().startDropOff(
                new StartDropOff(UUID.randomUUID(), id, 5, assignment), UUID.randomUUID(), Instant.now()));
    }

    @AfterEach
    void cleanup() {
        executor.shutdownNow();
        for (String table : new String[]{"ONE_TIME_CODES", "DELIVERY_READ_MODEL", "DELIVERY_EVENTS"}) {
            jdbcTemplate.update("DELETE FROM " + table + " WHERE DELIVERY_ID = ?", id.toString());
        }
        jdbcTemplate.update("DELETE FROM DRIVER_CONTACTS WHERE DRIVER_ID = ?", driver.toString());
    }

    private String arrive() {
        dropOff.arrive(account, id);
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(sms).send(eq(DESTINATION.contact().phoneNumber()), text.capture());
        Matcher value = Pattern.compile("LogiFlow: ([0-9]{6}) is").matcher(text.getValue());
        assertTrue(value.find());
        return value.group(1);
    }

    @Test
    void shouldCountAnErrorAndVerifyTheCodeOfTheMessage() {

        String value = arrive();
        String wrong = value.equals("000000") ? "000001" : "000000";

        assertThrows(CodeRefusedException.class, () -> dropOff.verify(account, id, wrong));
        assertEquals(2, dropOff.find(account, id).code().attemptsLeft());

        DropOffView verified = dropOff.verify(account, id, value);
        assertEquals(DeliveryStatus.IN_TRANSIT, verified.status());
        assertEquals(verified, dropOff.verify(account, id, value));
        verify(publisher).publish(any(DeliveryRecipientVerified.class));
    }

    @Test
    void shouldVerifyOnceForTwoSimultaneousRequests() throws Exception {

        String value = arrive();

        // The first request holds the code while the second one starts.
        Future<DropOffView> second = new TransactionTemplate(transactionManager).execute(status -> {
            assertNotNull(dropOff.verify(account, id, value).verifiedAt());
            Future<DropOffView> submitted = executor.submit(() -> dropOff.verify(account, id, value));
            assertThrows(TimeoutException.class, () -> submitted.get(1, TimeUnit.SECONDS));
            return submitted;
        });

        assertNotNull(second.get(30, TimeUnit.SECONDS).verifiedAt());
        assertEquals(8, store.loadEvents(id).size());
    }

    @Test
    void shouldSendAnotherCodeForTheSecondAttempt() {

        String first = arrive();
        dropOff.verify(account, id, first);

        var delivery = store.load(id).orElseThrow();
        store.append(delivery.failAttempt(new FailAttempt(UUID.randomUUID(), id, delivery.version(),
                delivery.assignment(), DeliveryOperation.DROP_OFF), UUID.randomUUID(), Instant.now()));
        DropOffView waiting = dropOff.find(account, id);
        assertNull(waiting.arrivedAt());
        assertNull(waiting.code());
        assertEquals(DESTINATION.contact(), waiting.contact());
        assertThrows(InvalidDeliveryStateException.class, () -> dropOff.confirm(account, id));

        delivery = store.load(id).orElseThrow();
        store.append(delivery.startDropOff(new StartDropOff(UUID.randomUUID(), id, delivery.version(),
                delivery.assignment()), UUID.randomUUID(), Instant.now()));
        clearInvocations(sms);
        String second = arrive();
        assertThrows(CodeRefusedException.class, () -> dropOff.verify(account, id, first));
        assertNotNull(dropOff.verify(account, id, second).verifiedAt());
        assertEquals(DeliveryStatus.DELIVERED, dropOff.confirm(account, id).status());
    }

    // The recipient refuses the parcel. The sender takes it back with a code of its own.
    @Test
    void shouldCloseTheDeliveryOnlyWithTheCodeOfTheSender() {

        dropOff.arrive(account, id);
        assertThrows(InvalidDeliveryStateException.class, () -> returns.find(account, id));
        var delivery = store.load(id).orElseThrow();
        var assignment = delivery.assignment();
        store.append(delivery.requireReturn(new RequireReturn(UUID.randomUUID(), id, delivery.version(),
                assignment), UUID.randomUUID(), Instant.now()));
        assertThrows(InvalidDeliveryStateException.class, () -> dropOff.confirm(account, id));
        assertThrows(InvalidDeliveryStateException.class, () -> returns.arrive(account, id));

        delivery = store.load(id).orElseThrow();
        store.append(delivery.startReturn(new StartReturn(UUID.randomUUID(), id, delivery.version(),
                assignment), UUID.randomUUID(), Instant.now()));
        assertThrows(InvalidDeliveryStateException.class, () -> returns.confirm(account, id, "123456"));
        ReturnView leaving = returns.find(account, id);
        assertNull(leaving.code());
        assertEquals(PICKUP.contact(), leaving.contact());
        returns.arrive(account, id);
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(sms).send(eq(PICKUP.contact().phoneNumber()), text.capture());
        String value = text.getValue().replaceAll("(?s)^LogiFlow: ([0-9]{6}) is your return code.*", "$1");
        String wrong = value.equals("000000") ? "000001" : "000000";

        assertThrows(CodeRefusedException.class, () -> returns.confirm(account, id, wrong));
        assertEquals(2, returns.arrive(account, id).code().attemptsLeft());
        assertEquals(DeliveryStatus.IN_TRANSIT, returns.find(account, id).status());

        ReturnView closed = returns.confirm(account, id, value);
        assertEquals(DeliveryStatus.FAILED, closed.status());
        assertNotNull(closed.returnedAt());
        assertNull(closed.code());
        assertNull(closed.contact());
        assertEquals(closed, returns.confirm(account, id, value));
        assertThrows(CodeRefusedException.class, () -> returns.confirm(account, id, wrong));
        assertEquals(12, store.loadEvents(id).size());
        verify(publisher).publish(any(DeliveryFailed.class));
    }

    @Test
    void shouldHandOverOnceForTwoSimultaneousRequests() throws Exception {

        dropOff.verify(account, id, arrive());

        Future<DropOffView> second = new TransactionTemplate(transactionManager).execute(status -> {
            assertEquals(DeliveryStatus.DELIVERED, dropOff.confirm(account, id).status());
            Future<DropOffView> submitted = executor.submit(() -> dropOff.confirm(account, id));
            assertThrows(TimeoutException.class, () -> submitted.get(1, TimeUnit.SECONDS));
            return submitted;
        });

        DropOffView delivered = second.get(30, TimeUnit.SECONDS);
        assertEquals(DeliveryStatus.DELIVERED, delivered.status());
        assertEquals(delivered, dropOff.find(account, id));
        assertEquals(9, store.loadEvents(id).size());
        verify(publisher).publish(any(DeliveryCompleted.class));
    }
}
