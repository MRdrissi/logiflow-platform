package com.logiflow.driver.domain.service.assignment;

import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.enums.Availability;
import com.logiflow.driver.domain.model.mission.Mission.Address;
import com.logiflow.driver.domain.model.mission.Mission.Stop;
import com.logiflow.driver.domain.model.mission.Mission.TimeWindow;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.service.assignment.DriverSelection.Candidate;
import com.logiflow.driver.domain.service.planning.PlannedStop;
import com.logiflow.driver.domain.service.planning.RoutePlanner;
import com.logiflow.driver.domain.service.planning.RoutePlanner.Plan;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Position;
import com.logiflow.driver.domain.service.planning.TravelEstimator.Travel;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

// Reference results of the heuristic, to compare with the optimizer of EPIC-07.
// The inputs are listed in docs/epics/epic-03/us-03-04-automatic-assignment.md.
// Approximate distances: no network access, and the same result on every machine.
class ReferenceScenarioTest {

    private static final Instant EIGHT = at("08:00");
    private static final Travel TRAVEL = Position::approximateLegTo;
    private static final Position DEPOT = new Position(RABAT.latitude(), RABAT.longitude());

    private enum Place {
        HAY_RIAD("Rabat", "33.957", "-6.870"), AGDAL("Rabat", "34.000", "-6.848"),
        HASSAN("Rabat", "34.023", "-6.827"), OCEAN("Rabat", "34.027", "-6.850"),
        SOUISSI("Rabat", "33.975", "-6.830"), TECHNOPOLIS("Salé", "33.987", "-6.727"),
        SALE("Salé", "34.038", "-6.807"), TEMARA("Témara", "33.927", "-6.912");

        private final Address address;

        Place(String city, String latitude, String longitude) {
            address = new Address(name(), city, null, "MA", new BigDecimal(latitude), new BigDecimal(longitude));
        }
    }

    // RT-038 of the specifications. They give the windows of 125 only: those of 124 are assumed.
    private static final DeliveryJob D124 = job("124", Place.HAY_RIAD, "09:30", "10:00",
            Place.SALE, "11:00", "11:30", "4", "0.02");
    private static final DeliveryJob D125 = job("125", Place.AGDAL, "09:45", "10:15",
            Place.TECHNOPOLIS, "10:45", "11:15", "2.5", "0.01");

    private static Instant at(String time) {
        return Instant.parse("2026-12-13T" + time + ":00Z");
    }

    private static DeliveryJob job(String reference, Place from, String pickupStart, String pickupEnd,
                                   Place to, String dropOffStart, String dropOffEnd, String kg, String m3) {
        return new DeliveryJob(reference,
                new Stop(from.address, new TimeWindow(at(pickupStart), at(pickupEnd))),
                new Stop(to.address, new TimeWindow(at(dropOffStart), at(dropOffEnd))),
                new DeliveryJob.Load("OTHER", new BigDecimal(kg), false, new BigDecimal(m3)));
    }

    private static List<PlannedStop> route(DeliveryJob... jobs) {
        List<PlannedStop> stops = List.of();
        for (var job : jobs) {
            stops = RoutePlanner.insert(DEPOT, stops, job.stops(job.reference()), TRAVEL, EIGHT).stops();
        }
        return stops;
    }

    private static Plan plan(List<PlannedStop> stops) {
        return RoutePlanner.schedule(DEPOT, stops, TRAVEL, EIGHT);
    }

    private static String order(List<PlannedStop> stops) {
        return String.join(" ", stops.stream()
                .map(s -> (s.type() == StopType.PICKUP ? "+" : "-") + s.mission()).toList());
    }

    private static double kilometers(List<PlannedStop> stops) {
        return plan(stops).visits().stream().mapToDouble(v -> v.kilometers()).sum();
    }

    private static Candidate driver(int number, List<PlannedStop> stops) {
        return new Candidate(new Driver(new UUID(0, number), IDENTITY, RABAT, VEHICLE,
                AccountStatus.ACTIVE, Availability.AVAILABLE, EIGHT, 1, EIGHT, EIGHT),
                stops, List.of(), List.of());
    }

    @Test
    void rt038HasTheOrderOfTheSpecificationsWhicheverDeliveryComesFirst() {
        for (var stops : List.of(route(D124, D125), route(D125, D124))) {
            var plan = plan(stops);
            assertEquals("+124 +125 -125 -124", order(stops));
            assertEquals(List.of(at("09:30"), at("09:48").plusSeconds(31), at("10:45"), at("11:14").plusSeconds(12)),
                    plan.visits().stream().map(v -> v.arrivalAt()).toList());
            assertEquals(5200, plan.travelSeconds());
            assertEquals(43.31, kilometers(stops), 0.01);
            assertEquals(0, plan.lateSeconds());
            assertFalse(plan.overloaded());
        }
    }

    // 6.5 kg are on board between Agdal and Technopolis.
    @Test
    void rt038AcceptsAThirdParcelUpToTheCapacity() {
        var selection = new InsertionDriverSelection(positions -> TRAVEL);
        var youssef = List.of(driver(1, route(D124, D125)));
        assertTrue(selection.select(third("493.5"), youssef, EIGHT).isPresent());
        assertTrue(selection.select(third("493.501"), youssef, EIGHT).isEmpty());
    }

    private static DeliveryJob third(String kg) {
        return job("third", Place.AGDAL, "09:45", "10:15", Place.TECHNOPOLIS, "10:45", "11:15", kg, "0.1");
    }

    @Test
    void referenceDayWithThreeDrivers() {
        var day = List.of(D124, D125,
                job("3", Place.HASSAN, "09:30", "10:00", Place.TEMARA, "10:30", "11:00", "120", "0.8"),
                job("4", Place.OCEAN, "09:30", "10:30", Place.SALE, "10:30", "11:30", "450", "2"),
                job("5", Place.SOUISSI, "10:00", "10:30", Place.HASSAN, "11:00", "12:00", "60", "0.4"),
                job("6", Place.AGDAL, "10:00", "11:00", Place.TEMARA, "11:00", "12:30", "200", "1.5"),
                job("7", Place.HASSAN, "13:00", "14:00", Place.AGDAL, "14:00", "15:00", "300", "1"),
                job("8", Place.OCEAN, "13:00", "13:30", Place.HAY_RIAD, "13:45", "14:30", "250", "1"),
                // The depot is too far for this pickup.
                job("9", Place.HAY_RIAD, "08:00", "08:10", Place.SALE, "09:00", "09:30", "1", "0.01"));
        var selection = new InsertionDriverSelection(positions -> TRAVEL);
        List<List<PlannedStop>> routes = new ArrayList<>(List.of(List.of(), List.of(), List.of()));
        List<String> unassigned = new ArrayList<>();

        for (var job : day) {
            var drivers = new ArrayList<Candidate>();
            for (int i = 0; i < routes.size(); i++) drivers.add(driver(i + 1, routes.get(i)));
            var choice = selection.select(job, drivers, EIGHT);
            Collections.reverse(drivers);
            assertEquals(choice, selection.select(job, drivers, EIGHT));
            if (choice.isEmpty()) {
                unassigned.add(job.reference());
                continue;
            }
            int chosen = (int) choice.get().getLeastSignificantBits() - 1;
            routes.set(chosen, RoutePlanner.insert(DEPOT, routes.get(chosen),
                    job.stops(job.reference()), TRAVEL, EIGHT).stops());
        }

        assertEquals(List.of("+124 +4 -4 -124 +8 -8", "+125 +5 -125 -5 +7 -7", "+3 +6 -3 -6"),
                routes.stream().map(ReferenceScenarioTest::order).toList());
        assertEquals(List.of("9"), unassigned);
        assertEquals(11_700, routes.stream().mapToLong(r -> plan(r).travelSeconds()).sum());
        assertEquals(97.44, routes.stream().mapToDouble(ReferenceScenarioTest::kilometers).sum(), 0.01);
        assertTrue(routes.stream().map(ReferenceScenarioTest::plan)
                .allMatch(p -> p.lateSeconds() == 0 && !p.overloaded()));
    }
}
