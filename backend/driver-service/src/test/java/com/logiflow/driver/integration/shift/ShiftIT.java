package com.logiflow.driver.integration.shift;

import com.logiflow.driver.application.command.shift.ShiftHandler;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.NOW;
import static org.junit.jupiter.api.Assertions.*;

// Each test is rolled back: no driver remains in the schema.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
@Transactional
class ShiftIT {

    @Autowired
    private ShiftHandler shifts;

    @Autowired
    private DepotStore depots;

    @Autowired
    private DriverStore drivers;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final UUID id = UUID.randomUUID();
    private final String accountId = UUID.randomUUID().toString();

    @BeforeEach
    void insertDriver() {

        String unique = id.toString().substring(0, 13);

        drivers.insert(Driver.create(id,
                new Driver.Identity("Youssef", "Test",
                        unique + "@example.com", "+212600000003"),
                depots.find("RABAT").orElseThrow(),
                new Vehicle(VehicleType.CAR, "Renault", "Kangoo", unique),
                NOW));
        drivers.linkAccount(id, accountId);
    }

    @Test
    void shouldStoreTheShift() {

        Driver started = shifts.start(accountId);

        assertEquals(AccountStatus.ACTIVE, started.accountStatus());
        assertEquals(Availability.AVAILABLE, started.availability());
        assertNotNull(started.shiftStartedAt());
        assertEquals(started, drivers.find(id).orElseThrow());

        // A repeated command keeps the start time and the version.
        assertEquals(started, shifts.start(accountId));

        Driver ended = shifts.end(accountId);

        assertEquals(Availability.OFFLINE, ended.availability());
        assertEquals(3, ended.version());
        assertEquals(ended, drivers.find(id).orElseThrow());
    }

    @Test
    void shouldRefuseAnAvailabilityWithoutShift() {
        assertThrows(DataIntegrityViolationException.class, () -> jdbcTemplate.update(
                "UPDATE DRIVERS SET AVAILABILITY = 'AVAILABLE' WHERE DRIVER_ID = ?",
                id.toString()));
    }
}
