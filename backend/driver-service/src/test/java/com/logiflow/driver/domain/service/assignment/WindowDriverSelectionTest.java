package com.logiflow.driver.domain.service.assignment;

import com.logiflow.driver.domain.model.Depot;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.service.assignment.DriverSelection.Candidate;
import com.logiflow.driver.domain.service.assignment.DriverSelection.Position;
import com.logiflow.driver.domain.service.assignment.DriverSelection.Reservation;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.*;
import static com.logiflow.driver.domain.model.enums.AccountStatus.*;
import static com.logiflow.driver.domain.model.enums.Availability.*;
import static org.junit.jupiter.api.Assertions.*;

class WindowDriverSelectionTest {
    private final DriverSelection selection = new WindowDriverSelection();
    private final DeliveryJob job = job("1", "0.03");
    private final Candidate first = candidate(1, ACTIVE, AVAILABLE, RABAT);
    private final Candidate second = candidate(2, ACTIVE, AVAILABLE, RABAT);

    private static DeliveryJob job(String kg, String volume) {
        return new DeliveryJob(MISSION.reference(), MISSION.pickup(), MISSION.destination(),
                new DeliveryJob.Load("DOCUMENTS", new BigDecimal(kg), false, new BigDecimal(volume)));
    }

    private static Candidate candidate(int number, AccountStatus account, Availability status, Depot depot) {
        return new Candidate(new Driver(new UUID(0, number), IDENTITY, depot, VEHICLE, account, status,
                status == OFFLINE ? null : NOW, 1, NOW, NOW), List.of());
    }

    @Test
    void tiesUseTheSameIdRegardlessOfInputOrder() {
        var expected = Optional.of(first.driver().id());
        assertEquals(expected, selection.select(job, List.of(first, second), NOW));
        assertEquals(expected, selection.select(job, List.of(second, first), NOW));
    }

    @Test
    void onlyActiveOnShiftDriversOfThePickupDepotAreEligible() {
        Depot sale = new Depot("SALE", "Salé depot", "Salé", RABAT.latitude(), RABAT.longitude());
        var rejected = List.of(candidate(1, ACTIVE, OFFLINE, RABAT),
                candidate(2, SUSPENDED, AVAILABLE, RABAT), candidate(3, SENT, AVAILABLE, RABAT),
                candidate(4, ACTIVE, AVAILABLE, sale));
        assertTrue(selection.select(job, rejected, NOW).isEmpty());
        var busy = candidate(5, ACTIVE, BUSY, RABAT);
        assertEquals(Optional.of(busy.driver().id()), selection.select(job, List.of(busy), NOW));
    }

    @Test
    void capacityIsInclusiveOnBothAxes() {
        assertTrue(selection.select(job("500", "3"), List.of(first), NOW).isPresent());
        assertTrue(selection.select(job("500.001", "1"), List.of(first), NOW).isEmpty());
        assertTrue(selection.select(job("5", "3.000001"), List.of(first), NOW).isEmpty());
    }

    @Test
    void serviceAndTransferMustFitBeforeClosing() {
        Instant lastMinute = job.pickup().timeWindow().endAt().minusSeconds(60);
        assertTrue(selection.select(job, List.of(first), lastMinute).isEmpty());
        var p = new Position(RABAT.latitude(), RABAT.longitude());
        var overlap = new Reservation(job.pickup().timeWindow().startAt(),
                job.destination().timeWindow().endAt(), p, p);
        var blocked = new Candidate(first.driver(), List.of(overlap));
        assertEquals(Optional.of(second.driver().id()), selection.select(job, List.of(blocked, second), NOW));
    }

    @Test
    void cityComparisonIsAccentAndCaseInsensitive() {
        var depot = new Depot("RABAT", "Rabat depot", " RÁbât ", RABAT.latitude(), RABAT.longitude());
        assertTrue(selection.select(job, List.of(candidate(3, ACTIVE, AVAILABLE, depot)), NOW).isPresent());
    }
}
