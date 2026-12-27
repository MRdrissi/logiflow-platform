package com.logiflow.driver.integration.persistence;

import com.logiflow.driver.domain.exception.account.EmailAlreadyUsedException;
import com.logiflow.driver.domain.exception.driver.RegistrationNumberAlreadyUsedException;
import com.logiflow.driver.domain.model.Depot;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverStore;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.NOW;
import static org.junit.jupiter.api.Assertions.*;

// Each test is rolled back: no driver remains in the schema.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
@Transactional
class JdbcDriverStoreIT {

    @Autowired
    private DepotStore depots;

    @Autowired
    private DriverStore drivers;

    @Test
    void shouldProvideTheThreeDepots() {

        assertEquals(List.of("RABAT", "SALE", "TEMARA"),
                depots.findAll().stream().map(Depot::code).toList());
        assertEquals("Salé", depots.find("SALE").orElseThrow().city());
        assertTrue(depots.find("PARIS").isEmpty());
        assertTrue(depots.find(null).isEmpty());
    }

    @Test
    void shouldRestoreTheSavedDriver() {

        Driver driver = driver(unique(), unique());
        drivers.insert(driver);

        assertEquals(driver, drivers.find(driver.id()).orElseThrow());
    }

    @Test
    void shouldRefuseUsedEmailAndRegistrationNumber() {

        String email = unique();
        String registration = unique();
        drivers.insert(driver(email, registration));

        assertThrows(EmailAlreadyUsedException.class,
                () -> drivers.insert(driver(email, unique())));
        assertThrows(RegistrationNumberAlreadyUsedException.class,
                () -> drivers.insert(driver(unique(), registration)));
    }

    @Test
    void shouldFollowTheInvitation() {

        Driver driver = driver(unique(), unique());
        drivers.insert(driver);

        drivers.linkAccount(driver.id(), UUID.randomUUID().toString());
        drivers.markInvitationSent(driver.id());

        // A linked profile is never deleted.
        drivers.deleteWithoutAccount(driver.id());

        assertEquals(AccountStatus.SENT,
                drivers.find(driver.id()).orElseThrow().accountStatus());
    }

    @Test
    void shouldDeleteAProfileWithoutAccount() {

        Driver driver = driver(unique(), unique());
        drivers.insert(driver);

        drivers.deleteWithoutAccount(driver.id());

        assertTrue(drivers.find(driver.id()).isEmpty());
    }

    private Driver driver(String email, String registration) {
        return Driver.create(UUID.randomUUID(),
                new Driver.Identity("Youssef", "Test", email + "@example.com", "+212600000003"),
                depots.find("SALE").orElseThrow(),
                new Vehicle(VehicleType.CAR, "Renault", "Kangoo", registration),
                NOW);
    }

    private static String unique() {
        return UUID.randomUUID().toString().substring(0, 18);
    }
}
