package com.logiflow.delivery.integration.command;

import com.logiflow.delivery.application.command.PickupHandler;
import com.logiflow.delivery.domain.command.AssignDelivery;
import com.logiflow.delivery.domain.command.ReassignDelivery;
import com.logiflow.delivery.domain.command.StartPickup;
import com.logiflow.delivery.domain.event.DeliveryCollected;
import com.logiflow.delivery.domain.exception.code.CodeRefusedException;
import com.logiflow.delivery.domain.exception.delivery.DeliveryNotFoundException;
import com.logiflow.delivery.domain.exception.delivery.InvalidDeliveryStateException;
import com.logiflow.delivery.domain.exception.event.DeliveryVersionConflictException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.DeliveryAssignment;
import com.logiflow.delivery.domain.model.valueobjects.DriverContact;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.domain.repository.DriverContactStore;
import com.logiflow.delivery.domain.service.SmsSender;
import com.logiflow.delivery.dto.PickupView;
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
import java.util.concurrent.ExecutionException;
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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

// The transactions are really committed, so the test deletes its rows.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class PickupHandlerIT {

    @MockitoBean
    private SmsSender sms;

    // A committed message would outlive its deleted delivery.
    @MockitoBean
    private DeliveryEventPublisher publisher;

    @Autowired
    private PickupHandler pickup;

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
    void leaveForThePickup() {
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
        pickup.arrive(account, id);
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(sms).send(eq(PICKUP.contact().phoneNumber()), text.capture());
        Matcher value = Pattern.compile("LogiFlow: ([0-9]{6}) is").matcher(text.getValue());
        assertTrue(value.find());
        return value.group(1);
    }

    @Test
    void shouldCountAnErrorAndCollectWithTheCodeOfTheMessage() {

        String value = arrive();
        String wrong = value.equals("000000") ? "000001" : "000000";

        assertThrows(CodeRefusedException.class, () -> pickup.confirm(account, id, wrong));
        assertEquals(2, pickup.find(account, id).code().attemptsLeft());

        PickupView collected = pickup.confirm(account, id, value);
        assertEquals(DeliveryStatus.IN_TRANSIT, collected.status());
        assertEquals(collected, pickup.confirm(account, id, value));
        verify(publisher).publish(any(DeliveryCollected.class));
    }

    @Test
    void shouldLetAnotherDriverStartThePickupAgain() {

        arrive();
        UUID otherDriver = UUID.randomUUID();
        String otherAccount = UUID.randomUUID().toString();
        var replacement = new DeliveryAssignment(otherDriver, UUID.randomUUID());
        drivers.save(new DriverContact(otherDriver, 1, "Sara", "Amrani",
                "+212600000005", "Renault", "Kangoo", otherAccount));
        try {
            store.append(store.load(id).orElseThrow().reassign(new ReassignDelivery(
                    UUID.randomUUID(), id, 4, replacement), UUID.randomUUID(), Instant.now()));

            // The arrival of the first driver no longer counts.
            assertThrows(DeliveryNotFoundException.class, () -> pickup.find(account, id));
            // The new driver already reads the sender, but not the code of the first one.
            PickupView waiting = pickup.find(otherAccount, id);
            assertEquals(PICKUP.contact(), waiting.contact());
            assertNull(waiting.code());
            assertThrows(InvalidDeliveryStateException.class, () -> pickup.arrive(otherAccount, id));
            store.append(store.load(id).orElseThrow().startPickup(
                    new StartPickup(UUID.randomUUID(), id, 5, replacement), UUID.randomUUID(), Instant.now()));
            assertNull(pickup.find(otherAccount, id).arrivedAt());
            assertNull(pickup.find(otherAccount, id).code());

            // Less than a minute after the first code.
            PickupView arrived = pickup.arrive(otherAccount, id);
            assertNotNull(arrived.arrivedAt());
            assertEquals(3, arrived.code().resendsLeft());
            verify(sms, times(2)).send(eq(PICKUP.contact().phoneNumber()), anyString());
        } finally {
            jdbcTemplate.update("DELETE FROM DRIVER_CONTACTS WHERE DRIVER_ID = ?", otherDriver.toString());
        }
    }

    @Test
    void shouldSendOneCodeForTwoSimultaneousArrivals() throws Exception {

        Future<PickupView> second = new TransactionTemplate(transactionManager).execute(status -> {
            pickup.arrive(account, id);
            Future<PickupView> submitted = executor.submit(() -> pickup.arrive(account, id));
            assertThrows(TimeoutException.class, () -> submitted.get(1, TimeUnit.SECONDS));
            return submitted;
        });

        // The driver sends the command again and reads the first arrival.
        assertInstanceOf(DeliveryVersionConflictException.class, assertThrows(
                ExecutionException.class, () -> second.get(30, TimeUnit.SECONDS)).getCause());
        assertNotNull(pickup.arrive(account, id).arrivedAt());
        assertEquals(4, store.loadEvents(id).size());
        verify(sms).send(any(), any());
    }

    @Test
    void shouldCollectOnceForTwoSimultaneousConfirmations() throws Exception {

        String value = arrive();

        // The first confirmation holds the code while the second one starts.
        Future<PickupView> second = new TransactionTemplate(transactionManager).execute(status -> {
            assertEquals(DeliveryStatus.IN_TRANSIT, pickup.confirm(account, id, value).status());
            Future<PickupView> submitted = executor.submit(() -> pickup.confirm(account, id, value));
            assertThrows(TimeoutException.class, () -> submitted.get(1, TimeUnit.SECONDS));
            return submitted;
        });

        assertEquals(DeliveryStatus.IN_TRANSIT, second.get(30, TimeUnit.SECONDS).status());
        assertEquals(5, store.loadEvents(id).size());
    }
}
