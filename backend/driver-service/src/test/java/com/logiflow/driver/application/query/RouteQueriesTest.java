package com.logiflow.driver.application.query;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.exception.route.RouteNotFoundException;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.route.Route;
import com.logiflow.driver.domain.model.route.RouteStop;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.route.RouteStore;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RouteQueriesTest {

    private final DriverStore drivers = mock(DriverStore.class);
    private final RouteStore routes = mock(RouteStore.class);

    // Already 11 July in Morocco. A past date does not depend on the JDK time zone data.
    private final RouteQueries queries = new RouteQueries(drivers, routes,
            Clock.fixed(Instant.parse("2025-07-10T23:30:00Z"), ZoneOffset.UTC));

    @BeforeEach
    void storeDriver() {
        when(drivers.findByAccount("account-1"))
                .thenReturn(Optional.of(driver(AccountStatus.ACTIVE)));
    }

    @Test
    void usesTheMoroccanDay() {
        when(routes.findCurrent(DRIVER_ID, LocalDate.of(2025, 7, 11)))
                .thenReturn(Optional.of(ROUTE));

        assertEquals(ROUTE, queries.current("account-1"));
    }

    @Test
    void hidesTheAddressesOfAFinishedRouteFromTheDriverOnly() {
        var id = UUID.randomUUID();
        var finished = new Route("RT-001", LocalDate.of(2025, 7, 10), 3, List.of(ROUTE.stops().get(0),
                new RouteStop(2, StopType.DROP_OFF, MISSION.deliveryId(), MISSION.reference(),
                        MISSION.destination(), BigDecimal.ONE, BigDecimal.ONE, true, BigDecimal.ONE,
                        null, NOW)));
        when(routes.find(DRIVER_ID, "RT-001")).thenReturn(Optional.of(finished));
        when(routes.findById(id)).thenReturn(Optional.of(finished));

        assertTrue(queries.detail("account-1", "RT-001").stops().stream()
                .allMatch(stop -> stop.place().address().street() == null));
        assertEquals(finished, queries.detail(id));
    }

    @Test
    void refusesAnUnknownDriverOrRoute() {
        assertThrows(DriverNotFoundException.class, () -> queries.current("other"));
        assertThrows(RouteNotFoundException.class, () -> queries.current("account-1"));
        assertThrows(RouteNotFoundException.class,
                () -> queries.detail("account-1", "RT-999"));
    }
}
