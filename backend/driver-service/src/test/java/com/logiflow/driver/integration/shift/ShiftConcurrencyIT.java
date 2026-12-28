package com.logiflow.driver.integration.shift;

import com.logiflow.driver.application.command.shift.DriverActivityHandler;
import com.logiflow.driver.application.command.shift.ShiftHandler;
import com.logiflow.driver.domain.exception.shift.DriverOfflineException;
import com.logiflow.driver.domain.exception.update.DriverBusyException;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.infrastructure.messaging.DriverEventPublisher;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionOperations;

import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.logiflow.driver.DriverFixtures.NOW;
import static org.junit.jupiter.api.Assertions.*;

// A route starts and the shift ends at the same moment: the first change wins.
// The transactions are committed, so the driver is deleted after each test.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class ShiftConcurrencyIT {

    @Autowired
    private ShiftHandler shifts;

    @Autowired
    private DriverActivityHandler activity;

    @Autowired
    private DepotStore depots;

    @Autowired
    private DriverStore drivers;

    @Autowired
    private TransactionOperations transactions;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // These tests commit: no message may stay in the queue.
    @MockitoBean
    private DriverEventPublisher events;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final UUID id = UUID.randomUUID();
    private final String accountId = UUID.randomUUID().toString();

    @BeforeEach
    void startShift() {

        String unique = id.toString().substring(0, 13);

        drivers.insert(Driver.create(id,
                new Driver.Identity("Youssef", "Test",
                        unique + "@example.com", "+212600000003"),
                depots.find("RABAT").orElseThrow(),
                new Vehicle(VehicleType.CAR, "Renault", "Kangoo", unique),
                NOW));
        drivers.linkAccount(id, accountId);
        shifts.start(accountId);
    }

    @AfterEach
    void deleteDriver() {
        executor.shutdownNow();
        jdbcTemplate.update("DELETE FROM DRIVERS WHERE DRIVER_ID = ?", id.toString());
    }

    @Test
    void shouldKeepTheShiftWhenTheRouteStartsFirst() {

        Throwable refusal = secondChangeFailure(
                () -> activity.routeStarted(id), () -> shifts.end(accountId));

        assertInstanceOf(DriverBusyException.class, refusal);
        assertEquals(Availability.BUSY, drivers.find(id).orElseThrow().availability());
    }

    @Test
    void shouldRefuseTheRouteWhenTheShiftEndsFirst() {

        Throwable refusal = secondChangeFailure(
                () -> shifts.end(accountId), () -> activity.routeStarted(id));

        assertInstanceOf(DriverOfflineException.class, refusal);
        assertEquals(Availability.OFFLINE, drivers.find(id).orElseThrow().availability());
    }

    // The first change is not committed yet when the second one starts.
    private Throwable secondChangeFailure(Runnable first, Callable<Driver> second) {

        Future<Driver> waiting = transactions.execute(status -> {
            first.run();
            Future<Driver> submitted = executor.submit(second);
            assertThrows(TimeoutException.class,
                    () -> submitted.get(1, TimeUnit.SECONDS));
            return submitted;
        });

        return assertThrows(ExecutionException.class,
                () -> waiting.get(30, TimeUnit.SECONDS)).getCause();
    }
}
