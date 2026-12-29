package com.logiflow.driver.integration.persistence;

import com.logiflow.driver.application.command.OpenProfileHandler;
import com.logiflow.driver.application.query.DriverQueries;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.Vehicle;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.enums.VehicleType;
import com.logiflow.driver.domain.repository.DepotStore;
import com.logiflow.driver.domain.repository.DriverFilter;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.dto.DriverPage;
import com.logiflow.driver.dto.DriverView;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.NOW;
import static org.junit.jupiter.api.Assertions.*;

// Each test is rolled back. Every search uses a unique text, so existing drivers never count.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
@Transactional
class DriverSearchIT {

    @Autowired
    private DriverQueries queries;

    @Autowired
    private OpenProfileHandler openProfile;

    @Autowired
    private DepotStore depots;

    @Autowired
    private DriverStore drivers;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final String unique = UUID.randomUUID().toString().substring(0, 13);

    private Driver helene;
    private Driver youssef;
    private Driver adam;

    @BeforeEach
    void insertDrivers() {
        helene = insert("Hélène", unique + " Élan", 1);
        youssef = insert("Youssef", unique + " Drissi", 2);
        adam = insert("Adam", unique + " drissi", 3);
    }

    @Test
    void shouldOrderAndCountEveryPage() {

        assertPage(page(0, 2), 3, adam, youssef);
        assertPage(page(1, 2), 3, helene);
        assertPage(page(5, 2), 3);
        assertEquals(2, page(0, 2).totalPages());
    }

    @Test
    void shouldSearchEveryField() {

        assertPage(search("  HELENE " + unique + " elan "), 1, helene);
        assertPage(search("MAIL1." + unique), 1, helene);
        assertPage(search("p2-" + unique), 1, youssef);
        assertPage(search("%" + unique), 0);

        String phoneNumber = "+99" + UUID.randomUUID().toString().replaceAll("\\D", "0")
                .substring(0, 12);
        jdbcTemplate.update("UPDATE DRIVERS SET PHONE_NUMBER = ? WHERE DRIVER_ID = ?",
                phoneNumber, adam.id().toString());
        assertTrue(search(phoneNumber.substring(1)).content().stream()
                .anyMatch(view -> view.id().equals(adam.id())));
    }

    @Test
    void shouldCombineFilters() {

        drivers.linkAccount(youssef.id(), UUID.randomUUID().toString());
        drivers.markInvitationSent(youssef.id());
        jdbcTemplate.update("UPDATE DRIVERS SET AVAILABILITY = 'AVAILABLE', "
                        + "SHIFT_STARTED_AT = SYSTIMESTAMP WHERE DRIVER_ID IN (?, ?)",
                youssef.id().toString(), adam.id().toString());

        assertPage(filter(AccountStatus.SENT, null), 1, youssef);
        assertPage(filter(null, Availability.AVAILABLE), 2, adam, youssef);
        assertPage(filter(AccountStatus.PENDING, Availability.AVAILABLE), 1, adam);
        assertPage(filter(AccountStatus.ACTIVE, null), 0);
    }

    @Test
    void shouldActivateTheAccountAtTheFirstAccess() {

        String accountId = UUID.randomUUID().toString();
        drivers.linkAccount(adam.id(), accountId);
        drivers.markInvitationSent(adam.id());

        Driver first = openProfile.handle(accountId);

        assertEquals(adam.id(), first.id());
        assertEquals(AccountStatus.ACTIVE, first.accountStatus());
        assertEquals(1, first.version());
        assertEquals(first, openProfile.handle(accountId));
    }

    @Test
    void shouldNotReactivateASuspendedAccount() {

        String accountId = UUID.randomUUID().toString();
        drivers.linkAccount(adam.id(), accountId);
        jdbcTemplate.update("UPDATE DRIVERS SET ACCOUNT_STATUS = 'SUSPENDED' WHERE DRIVER_ID = ?",
                adam.id().toString());

        assertEquals(AccountStatus.SUSPENDED, openProfile.handle(accountId).accountStatus());
    }

    private Driver insert(String firstName, String lastName, int number) {

        Driver driver = Driver.create(UUID.randomUUID(),
                new Driver.Identity(firstName, lastName,
                        "mail" + number + "." + unique + "@example.com", "+212600000003"),
                depots.find("RABAT").orElseThrow(),
                new Vehicle(VehicleType.CAR, "Renault", "Kangoo", "P" + number + "-" + unique),
                NOW);

        drivers.insert(driver);
        return driver;
    }

    private DriverPage page(int page, int size) {
        return queries.list(new DriverFilter(page, size, unique, null, null, VehicleType.CAR));
    }

    private DriverPage search(String text) {
        return queries.list(new DriverFilter(0, 20, text, null, null, null));
    }

    private DriverPage filter(AccountStatus accountStatus, Availability availability) {
        return queries.list(new DriverFilter(
                0, 20, unique, accountStatus, availability, null));
    }

    private static void assertPage(DriverPage page, long total, Driver... expected) {
        assertEquals(total, page.totalElements());
        assertEquals(List.of(expected).stream().map(Driver::id).toList(),
                page.content().stream().map(DriverView::id).toList());
    }
}
