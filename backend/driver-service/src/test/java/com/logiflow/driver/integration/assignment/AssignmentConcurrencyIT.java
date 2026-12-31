package com.logiflow.driver.integration.assignment;

import com.logiflow.driver.application.command.shift.DriverActivityHandler;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.service.MissionEvents;
import com.logiflow.driver.domain.service.assignment.DriverSelection;
import com.logiflow.driver.infrastructure.messaging.AssignmentPublisher;
import com.logiflow.driver.infrastructure.messaging.DeliveryEnvelope;
import com.logiflow.driver.infrastructure.messaging.assignment.AssignmentProposer;
import com.logiflow.driver.infrastructure.messaging.consumer.DeliveryAssignmentHandler;
import com.logiflow.driver.infrastructure.persistence.AssignmentStore;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionOperations;

import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.logiflow.driver.DriverFixtures.*;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

// Two consumers work at the same moment, for example two instances of the service.
// The transactions are committed, so the test deletes its own rows.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "eureka.client.enabled=false", "logiflow.assignment.enabled=false",
        "routing.openrouteservice.api-key="
})
class AssignmentConcurrencyIT {

    @Autowired AssignmentStore assignments;
    @Autowired DriverSelection selection;
    @Autowired DriverStore drivers;
    @Autowired DepotStore depots;
    @Autowired DriverActivityHandler activity;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionOperations transactions;

    private final AssignmentPublisher publisher = mock(AssignmentPublisher.class);
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final JsonMapper json = JsonMapper.builder().build();
    private final UUID driver = randomUUID();
    private final UUID first = randomUUID();
    private final UUID second = randomUUID();
    private final String city = "TEST" + driver.toString().substring(0, 10);
    private DeliveryAssignmentHandler handler;

    @BeforeEach
    void setup() {
        jdbc.update("""
                INSERT INTO DEPOTS (CODE, NAME, CITY, LATITUDE, LONGITUDE)
                VALUES (?, 'Test depot', ?, 34.0209, -6.8416)
                """, city, city);
        var key = driver.toString().substring(0, 13);
        transactions.executeWithoutResult(status -> {
            drivers.insert(Driver.create(driver, new Driver.Identity("Test", "Test",
                    key + "@example.com", "+212600000003"), depots.find(city).orElseThrow(),
                    new Vehicle(VehicleType.CAR, "Renault", "Kangoo", key), NOW));
            drivers.linkAccount(driver, driver.toString());
            drivers.activate(driver.toString());
            drivers.update(drivers.lock(driver).orElseThrow().startShift(NOW));
        });
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        handler = new DeliveryAssignmentHandler(assignments,
                new AssignmentProposer(assignments, selection, publisher, clock), activity,
                mock(MissionEvents.class), clock);
    }

    @AfterEach
    void cleanup() throws InterruptedException {
        executor.shutdown();
        executor.awaitTermination(30, TimeUnit.SECONDS);
        jdbc.update("DELETE FROM ASSIGNMENT_REQUESTS WHERE DELIVERY_ID IN (?, ?)", first.toString(), second.toString());
        jdbc.update("DELETE FROM ROUTES WHERE DRIVER_ID = ?", driver.toString());
        jdbc.update("DELETE FROM DRIVERS WHERE DRIVER_ID = ?", driver.toString());
        jdbc.update("DELETE FROM DEPOTS WHERE CODE = ?", city);
    }

    // 300 kg each: the driver can carry only one of them in these windows.
    private DeliveryEnvelope created(UUID delivery) {
        var pickup = Map.of("address", Map.of("city", city, "street", "Street",
                        "countryCode", "MA", "latitude", 34.016, "longitude", -6.835),
                "timeWindow", MISSION.pickup().timeWindow());
        var parcel = Map.of("lengthCm", 32, "widthCm", 24, "heightCm", 2,
                "fragile", false, "weightKg", 300, "category", "DOCUMENTS");
        var envelope = new DeliveryEnvelope(randomUUID(), "DeliveryCreated", 1,
                new DeliveryEnvelope.Aggregate("Delivery", delivery, 1), NOW, randomUUID(),
                json.valueToTree(Map.of("reference", MISSION.reference(), "pickup", pickup,
                        "destination", MISSION.destination(), "parcel", parcel)));
        return DeliveryEnvelope.parse(json.writeValueAsString(envelope));
    }

    // The first transaction is still open when the second one starts, so the second one waits.
    private void handleTogether(DeliveryEnvelope one, DeliveryEnvelope other) throws Exception {
        Future<?> waiting = transactions.execute(status -> {
            handler.handle(one);
            Future<?> submitted = executor.submit(() ->
                    transactions.executeWithoutResult(inner -> handler.handle(other)));
            assertThrows(TimeoutException.class, () -> submitted.get(1, TimeUnit.SECONDS));
            return submitted;
        });
        waiting.get(30, TimeUnit.SECONDS);
    }

    private String state(UUID delivery) {
        return jdbc.queryForObject("SELECT STATE FROM ASSIGNMENT_REQUESTS WHERE DELIVERY_ID = ?",
                String.class, delivery.toString());
    }

    @Test
    void theLastPlaceIsGivenOnce() throws Exception {
        handleTogether(created(first), created(second));
        verify(publisher).propose(eq(first), any(), eq(driver), any(), eq(NOW));
        verifyNoMoreInteractions(publisher);
        assertEquals("PROPOSED", state(first));
        assertEquals("PENDING", state(second));
    }

    @Test
    void theSameDeliveryReceivedTwiceIsProposedOnce() throws Exception {
        handleTogether(created(first), created(first));
        verify(publisher, times(1)).propose(eq(first), any(), eq(driver), any(), eq(NOW));
        assertEquals("PROPOSED", state(first));
    }
}
