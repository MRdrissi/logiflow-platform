package com.logiflow.driver.domain.service.assignment;

import com.logiflow.driver.domain.model.Depot;
import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.service.assignment.DriverSelection.Candidate;
import com.logiflow.driver.domain.service.assignment.DriverSelection.Slot;
import com.logiflow.driver.domain.service.planning.PlannedStop;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Position;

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

class InsertionDriverSelectionTest {
    private final DriverSelection selection = new InsertionDriverSelection(
            positions -> Position::approximateLegTo);
    private final DeliveryJob job = job("1", "0.03");
    private final Candidate first = candidate(1, ACTIVE, AVAILABLE, RABAT);
    private final Candidate second = candidate(2, ACTIVE, AVAILABLE, RABAT);

    private static DeliveryJob job(String kg, String volume) {
        return new DeliveryJob(MISSION.reference(), MISSION.pickup(), MISSION.destination(),
                new DeliveryJob.Load("DOCUMENTS", new BigDecimal(kg), false, new BigDecimal(volume)));
    }

    private static Candidate candidate(int number, AccountStatus account, Availability status, Depot depot) {
        return new Candidate(new Driver(new UUID(0, number), IDENTITY, depot, VEHICLE, account, status,
                status == OFFLINE ? null : NOW, 1, NOW, NOW), List.of(), List.of(), List.of());
    }

    private static Candidate with(Candidate c, List<PlannedStop> stops, List<DeliveryJob> reserved, List<Slot> days) {
        return new Candidate(c.driver(), stops, reserved, days);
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
    void serviceMustFitBeforeClosing() {
        Instant lastMinute = job.pickup().timeWindow().endAt().minusSeconds(60);
        assertTrue(selection.select(job, List.of(first), lastMinute).isEmpty());
    }

    @Test
    void theDriverAlreadyPassingByIsPreferred() {
        var passing = with(second, job.stops("other"), List.of(), List.of());
        assertEquals(Optional.of(second.driver().id()), selection.select(job, List.of(first, passing), NOW));
    }

    @Test
    void reservedParcelsUseCapacityLikeConfirmedOnes() {
        var heavy = job("300", "1");
        var confirmed = with(first, heavy.stops("other"), List.of(), List.of());
        var reserved = with(first, List.of(), List.of(heavy), List.of());
        for (var full : List.of(confirmed, reserved)) {
            assertEquals(Optional.of(first.driver().id()), selection.select(job("200", "2"), List.of(full), NOW));
            assertTrue(selection.select(job("200.001", "1"), List.of(full), NOW).isEmpty());
            assertTrue(selection.select(job("1", "2.000001"), List.of(full), NOW).isEmpty());
        }
    }

    @Test
    void aMissionOfAnotherDayBlocksItsWholeWindow() {
        var start = job.pickup().timeWindow().startAt();
        var overnight = with(first, List.of(), List.of(), List.of(new Slot(start.minusSeconds(3600), start.plusSeconds(1))));
        var finished = with(first, List.of(), List.of(), List.of(new Slot(start.minusSeconds(3600), start)));
        assertTrue(selection.select(job, List.of(overnight), NOW).isEmpty());
        assertTrue(selection.select(job, List.of(finished), NOW).isPresent());
    }

    @Test
    void anOverdueStopDoesNotExcludeTheDriver() {
        var overdue = job.stops("other").stream().map(s -> new PlannedStop(s.mission(), s.type(), s.position(),
                NOW.minusSeconds(7200), NOW.minusSeconds(3600), s.weightKg(), s.volumeM3(), null, null)).toList();
        assertTrue(selection.select(job, List.of(with(first, overdue, List.of(), List.of())), NOW).isPresent());
    }

    @Test
    void cityComparisonIsAccentAndCaseInsensitive() {
        var depot = new Depot("RABAT", "Rabat depot", " RÁbât ", RABAT.latitude(), RABAT.longitude());
        assertTrue(selection.select(job, List.of(candidate(3, ACTIVE, AVAILABLE, depot)), NOW).isPresent());
    }
}
