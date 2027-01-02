package com.logiflow.driver.infrastructure.persistence;

import com.logiflow.driver.domain.model.Driver;
import com.logiflow.driver.domain.model.incident.IncidentStepType;
import com.logiflow.driver.domain.model.mission.Mission.Address;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.model.transfer.Receipt;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.service.assignment.DeliveryJob;
import com.logiflow.driver.domain.service.assignment.DriverSelection.Candidate;
import com.logiflow.driver.domain.service.assignment.DriverSelection.Slot;
import com.logiflow.driver.infrastructure.messaging.DeliveryEnvelope;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import java.sql.Date;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class AssignmentStore {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int MAX_ATTEMPTS = 2;
    // Time left to the sender or the recipient to come back.
    private static final Duration RETRY_DELAY = Duration.ofMinutes(30);
    private final JdbcTemplate jdbc;
    private final DriverStore drivers;
    private final RouteStopWriter stops;
    private final BreakdownStore breakdowns;

    AssignmentStore(JdbcTemplate jdbc, DriverStore drivers, RouteStopWriter stops, BreakdownStore breakdowns) {
        this.jdbc = jdbc;
        this.drivers = drivers;
        this.stops = stops;
        this.breakdowns = breakdowns;
    }

    public record Route(UUID id, String reference) {}

    public int lock(UUID delivery) {
        try {
            jdbc.update("INSERT INTO ASSIGNMENT_REQUESTS (DELIVERY_ID) VALUES (?)", delivery.toString());
        } catch (DuplicateKeyException existing) {
            // A concurrent first event must finish before this statement can fail.
        }
        return jdbc.queryForObject("""
                SELECT LAST_VERSION FROM ASSIGNMENT_REQUESTS WHERE DELIVERY_ID = ? FOR UPDATE
                """, Integer.class, delivery.toString());
    }

    public void buffer(DeliveryEnvelope event) {
        try {
            jdbc.update("""
                    INSERT INTO ASSIGNMENT_INBOX (DELIVERY_ID, EVENT_VERSION, CONTENT)
                    VALUES (?, ?, JSON(?))
                    """, event.aggregate().id().toString(), event.aggregate().version(),
                    JSON.writeValueAsString(event));
        } catch (DuplicateKeyException duplicate) {
            // The delivery lock protects the first committed copy of this version.
            var first = buffered(event.aggregate().id(), event.aggregate().version()).orElseThrow();
            if (!first.type().equals(event.type()) || !first.payload().equals(event.payload())) {
                throw new IllegalStateException("Conflicting buffered delivery version");
            }
        }
    }

    public Optional<DeliveryEnvelope> buffered(UUID id, int version) {
        return jdbc.query("""
                SELECT JSON_SERIALIZE(CONTENT RETURNING CLOB) FROM ASSIGNMENT_INBOX
                WHERE DELIVERY_ID = ? AND EVENT_VERSION = ?
                """, (row, n) -> DeliveryEnvelope.parse(row.getString(1)),
                id.toString(), version).stream().findFirst();
    }

    public boolean hasFuture(UUID id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ASSIGNMENT_INBOX WHERE DELIVERY_ID = ?",
                Integer.class, id.toString()) > 0;
    }

    public void advance(UUID delivery, int version) {
        int updated = jdbc.update("""
                UPDATE ASSIGNMENT_REQUESTS SET LAST_VERSION = ?
                WHERE DELIVERY_ID = ? AND LAST_VERSION = ?
                """, version, delivery.toString(), version - 1);
        if (updated != 1) throw new IllegalStateException("Delivery version gap");
        jdbc.update("DELETE FROM ASSIGNMENT_INBOX WHERE DELIVERY_ID = ? AND EVENT_VERSION = ?",
                delivery.toString(), version);
    }

    public record Pending(UUID correlation, DeliveryJob job) {}

    public void remember(UUID id, UUID correlation, DeliveryJob job, Instant now) {
        jdbc.update("""
                UPDATE ASSIGNMENT_REQUESTS SET STATE = 'PENDING', CORRELATION_ID = ?, JOB = JSON(?),
                    WAITING_SINCE = ?, PICKUP_END_AT = ?
                WHERE DELIVERY_ID = ?
                """, correlation.toString(), JSON.writeValueAsString(job),
                utc(now), utc(job.pickup().timeWindow().endAt()), id.toString());
    }

    // The earliest pickup first. Nothing is tried after the pickup window.
    public List<UUID> waiting(Instant now) {
        return jdbc.query("""
                SELECT DELIVERY_ID FROM ASSIGNMENT_REQUESTS
                WHERE STATE = 'PENDING' AND PICKUP_END_AT > ?
                ORDER BY PICKUP_END_AT, DELIVERY_ID
                """, (rs, n) -> UUID.fromString(rs.getString(1)), utc(now));
    }

    public Optional<Pending> pending(UUID id) {
        return jdbc.query("""
                SELECT CORRELATION_ID, JSON_SERIALIZE(JOB RETURNING CLOB) FROM ASSIGNMENT_REQUESTS
                WHERE DELIVERY_ID = ? AND STATE = 'PENDING'
                """, (rs, n) -> new Pending(UUID.fromString(rs.getString(1)),
                        JSON.readValue(rs.getString(2), DeliveryJob.class)),
                id.toString()).stream().findFirst();
    }

    public DeliveryJob job(UUID id) {
        return jdbc.queryForObject("""
                SELECT JSON_SERIALIZE(JOB RETURNING CLOB) FROM ASSIGNMENT_REQUESTS WHERE DELIVERY_ID = ?
                """, (rs, n) -> JSON.readValue(rs.getString(1), DeliveryJob.class), id.toString());
    }

    public void reserve(UUID id, UUID route) {
        int updated = jdbc.update("""
                UPDATE ASSIGNMENT_REQUESTS SET STATE = 'PROPOSED', PROPOSED_ROUTE_ID = ?
                WHERE DELIVERY_ID = ? AND STATE = 'PENDING'
                """, route.toString(), id.toString());
        if (updated != 1) throw new IllegalStateException("Proposal already issued");
    }

    // Lock in a stable order, like shift changes. After acquiring a lock, reload
    // both the driver and the reservations so a waiting selector sees new work.
    public List<Candidate> candidates(DeliveryJob job) {
        var ids = jdbc.query("""
                SELECT d.DRIVER_ID FROM DRIVERS d JOIN DEPOTS p ON p.CODE = d.DEPOT_CODE
                WHERE d.ACCOUNT_STATUS = 'ACTIVE' AND d.AVAILABILITY IN ('AVAILABLE', 'BUSY')
                  AND NLSSORT(TRIM(p.CITY), 'NLS_SORT=BINARY_AI') = NLSSORT(?, 'NLS_SORT=BINARY_AI')
                ORDER BY d.DRIVER_ID
                """, (row, n) -> UUID.fromString(row.getString(1)), job.pickup().address().city().strip());
        List<Candidate> choices = new ArrayList<>();
        for (UUID id : ids) {
            if (drivers.lock(id).isEmpty()) continue;
            var current = drivers.find(id).orElseThrow();
            choices.add(candidate(current, job));
        }
        return choices;
    }

    private Candidate candidate(Driver driver, DeliveryJob job) {
        List<DeliveryJob> reserved = new ArrayList<>();
        List<Slot> otherDays = new ArrayList<>(jdbc.query("""
                SELECT PICKUP_START_AT, DESTINATION_END_AT FROM MISSIONS
                WHERE DRIVER_ID = ? AND REMOVED_AT IS NULL AND COMPLETED_AT IS NULL AND ROUTE_DATE <> ?
                  AND PICKUP_START_AT < ? AND DESTINATION_END_AT > ?
                """, (rs, n) -> new Slot(rs.getObject(1, OffsetDateTime.class).toInstant(),
                        rs.getObject(2, OffsetDateTime.class).toInstant()),
                driver.id().toString(), Date.valueOf(job.routeDate()),
                utc(job.destination().timeWindow().endAt()), utc(job.pickup().timeWindow().startAt())));
        var pending = jdbc.query("""
                SELECT JSON_SERIALIZE(a.JOB RETURNING CLOB)
                FROM ASSIGNMENT_REQUESTS a JOIN ROUTES r ON r.ROUTE_ID = a.PROPOSED_ROUTE_ID
                WHERE r.DRIVER_ID = ? AND a.STATE = 'PROPOSED' ORDER BY a.DELIVERY_ID
                """, (rs, n) -> JSON.readValue(rs.getString(1), DeliveryJob.class), driver.id().toString());
        for (var p : pending) {
            if (p.routeDate().equals(job.routeDate())) {
                reserved.add(p);
            } else {
                otherDays.add(new Slot(p.pickup().timeWindow().startAt(), p.destination().timeWindow().endAt()));
            }
        }
        return new Candidate(driver, stops.of(driver.id(), job.routeDate()), reserved, otherDays);
    }

    public Route route(UUID driver, LocalDate day, UUID expected) {
        var found = jdbc.query("""
                SELECT ROUTE_ID, ROUTE_REFERENCE FROM ROUTES WHERE DRIVER_ID = ? AND ROUTE_DATE = ?
                """, (rs, n) -> new Route(UUID.fromString(rs.getString(1)), rs.getString(2)),
                driver.toString(), Date.valueOf(day)).stream().findFirst();
        if (found.isPresent()) {
            if (expected != null && !found.get().id().equals(expected)) {
                throw new IllegalStateException("Inconsistent driver route");
            }
            return found.get();
        }
        Long number = jdbc.queryForObject("SELECT ROUTE_NUMBER.NEXTVAL FROM DUAL", Long.class);
        var route = new Route(expected == null ? UUID.randomUUID() : expected,
                String.format(Locale.ROOT, "RT-%03d", number));
        jdbc.update("""
                INSERT INTO ROUTES (ROUTE_ID, DRIVER_ID, ROUTE_DATE, ROUTE_REFERENCE, ROUTE_VERSION)
                VALUES (?, ?, ?, ?, 1)
                """, route.id().toString(), driver.toString(), Date.valueOf(day), route.reference());
        return route;
    }

    public void confirm(UUID delivery, UUID driver, UUID routeId, Instant assignedAt) {
        var job = job(delivery);
        drivers.lock(driver).orElseThrow();
        UUID mission = plan(delivery, driver, route(driver, job.routeDate(), routeId), job, "ASSIGNED", assignedAt);
        // The attempts belong to the delivery: another driver does not start them again.
        jdbc.update("""
                UPDATE MISSIONS SET (FAILED_ATTEMPTS, NEXT_ATTEMPT_AT) = (
                    SELECT p.FAILED_ATTEMPTS, p.NEXT_ATTEMPT_AT FROM MISSIONS p
                    WHERE p.DELIVERY_ID = ? AND p.STATUS = 'REASSIGNED'
                    ORDER BY p.REMOVED_AT DESC, p.MISSION_ID FETCH FIRST 1 ROW ONLY)
                WHERE MISSION_ID = ? AND EXISTS (SELECT 1 FROM MISSIONS p
                    WHERE p.DELIVERY_ID = ? AND p.STATUS = 'REASSIGNED')
                """, delivery.toString(), mission.toString(), delivery.toString());
        assigned(delivery);
    }

    // The parcel stays with its driver until the transfer: only the route of the driver who
    // will receive it changes. The pickup of the job is the meeting point.
    public void receive(UUID delivery, UUID driver, DeliveryJob job, Instant at) {
        var holder = currentMission(delivery).orElseThrow();
        UUID mission = plan(delivery, driver, route(driver, job.routeDate(), null), job, "INCOMING", at);
        breakdowns.assignTransfer(holder.id(), mission, delivery, driver, at);
        assigned(delivery);
    }

    private void assigned(UUID delivery) {
        jdbc.update("""
                UPDATE ASSIGNMENT_REQUESTS SET STATE = 'ASSIGNED', PROPOSED_ROUTE_ID = NULL
                WHERE DELIVERY_ID = ?
                """, delivery.toString());
    }

    private UUID plan(UUID delivery, UUID driver, Route route, DeliveryJob job, String status, Instant assignedAt) {
        var p = job.pickup();
        var a = p.address();
        var d = job.destination();
        var b = d.address();
        UUID mission = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO MISSIONS (
                    MISSION_ID, DRIVER_ID, DELIVERY_ID, DELIVERY_REFERENCE, STATUS,
                    ROUTE_REFERENCE, ROUTE_DATE,
                    PICKUP_STREET, PICKUP_CITY, PICKUP_POSTAL_CODE, PICKUP_COUNTRY_CODE,
                    PICKUP_LATITUDE, PICKUP_LONGITUDE, PICKUP_START_AT, PICKUP_END_AT,
                    DESTINATION_STREET, DESTINATION_CITY, DESTINATION_POSTAL_CODE, DESTINATION_COUNTRY_CODE,
                    DESTINATION_LATITUDE, DESTINATION_LONGITUDE, DESTINATION_START_AT, DESTINATION_END_AT,
                    PARCEL_CATEGORY, PARCEL_WEIGHT_KG, PARCEL_FRAGILE, PARCEL_VOLUME_M3, ASSIGNED_AT
                ) VALUES (
                    ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?
                )
                """, mission.toString(), driver.toString(), delivery.toString(), job.reference(), status,
                route.reference(), Date.valueOf(job.routeDate()),
                a.street(), a.city(), a.postalCode(), a.countryCode(), a.latitude(), a.longitude(),
                utc(p.timeWindow().startAt()), utc(p.timeWindow().endAt()),
                b.street(), b.city(), b.postalCode(), b.countryCode(), b.latitude(), b.longitude(),
                utc(d.timeWindow().startAt()), utc(d.timeWindow().endAt()),
                job.parcel().category(), job.parcel().weightKg(), job.parcel().fragile() ? 1 : 0,
                job.parcel().volumeM3(), utc(assignedAt));
        if (job.returnTo() != null) recordReturn(mission, job);
        stops.add(route.reference(), job.stops(mission.toString()));
        return mission;
    }

    // The return has its own address: after a transfer, the pickup of the mission is the
    // meeting point.
    private void recordReturn(UUID mission, DeliveryJob job) {
        var sender = job.returnTo().address();
        jdbc.update("""
                UPDATE MISSIONS SET RETURN_REQUIRED_AT = ?, FAILED_ATTEMPTS = 0, NEXT_ATTEMPT_AT = NULL,
                    RETURN_STREET = ?, RETURN_CITY = ?, RETURN_POSTAL_CODE = ?, RETURN_COUNTRY_CODE = ?,
                    RETURN_LATITUDE = ?, RETURN_LONGITUDE = ?
                WHERE MISSION_ID = ?
                """, utc(job.returnTo().timeWindow().startAt()), sender.street(), sender.city(),
                sender.postalCode(), sender.countryCode(), sender.latitude(), sender.longitude(),
                mission.toString());
    }

    // Like cancel, returns the driver whose route ends with this change.
    public Optional<UUID> reassign(
            UUID delivery, UUID previousDriver, UUID previousRoute, UUID driver, Instant at
    ) {
        var mission = currentMission(delivery, previousDriver, previousRoute);
        breakdowns.latest(previousRoute).ifPresent(breakdown -> breakdowns.addStep(
                breakdown.incident(), IncidentStepType.REASSIGNED, delivery, driver, at));
        return withdraw(mission, "REASSIGNED", at);
    }

    // The driver keeps the mission until another one takes over. A parcel on board needs a
    // transfer, even if another driver was proposed before its collection was known.
    public void interrupt(UUID delivery, UUID driver, UUID route, Instant at) {
        var mission = currentMission(delivery, driver, route);
        var breakdown = breakdowns.latest(route);
        if (breakdown.isEmpty()) return;
        if (stops.isCompleted(mission.id(), StopType.PICKUP)) {
            breakdowns.openTransfer(breakdown.get(), mission.id(), delivery, at);
            jdbc.update("""
                    UPDATE ASSIGNMENT_REQUESTS SET STATE = 'ASSIGNED', PROPOSED_ROUTE_ID = NULL
                    WHERE DELIVERY_ID = ? AND STATE IN ('PENDING', 'PROPOSED')
                    """, delivery.toString());
            // Without another attempt, the delivery service is about to ask for the return.
            // The search starts then, with the right destination.
            if (awaitsReturn(mission.id())) return;
        }
        searchAgain(delivery, at);
    }

    private boolean awaitsReturn(UUID mission) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM MISSIONS WHERE MISSION_ID = ?
                  AND FAILED_ATTEMPTS > 0 AND NEXT_ATTEMPT_AT IS NULL
                """, Integer.class, mission.toString()) > 0;
    }

    // The driver who holds the parcel stays in charge until the other one confirms.
    public void handOver(UUID delivery, Instant at) {
        var holder = currentMission(delivery).orElseThrow();
        breakdowns.confirmHandover(holder.id(), delivery, holder.driver(), at);
    }

    // The parcel leaves one load for the other. The holder is closed first: a delivery has
    // only one current mission.
    public Receipt takeOver(UUID delivery, Instant at) {
        var holder = currentMission(delivery).orElseThrow();
        var receiver = incomingMission(delivery).orElseThrow();
        breakdowns.confirmReceipt(holder.id(), delivery, receiver.driver(), at);
        // The holder broke down and is already off shift: no availability to change.
        withdraw(holder, "REASSIGNED", at);
        // The attempts belong to the delivery, as for a reassignment.
        jdbc.update("""
                UPDATE MISSIONS SET STATUS = 'ACKNOWLEDGED', ACKNOWLEDGED_AT = NVL(ACKNOWLEDGED_AT, ?),
                    (FAILED_ATTEMPTS, NEXT_ATTEMPT_AT) = (
                        SELECT p.FAILED_ATTEMPTS, p.NEXT_ATTEMPT_AT FROM MISSIONS p WHERE p.MISSION_ID = ?)
                WHERE MISSION_ID = ?
                """, utc(at), holder.id().toString(), receiver.id().toString());
        stops.complete(receiver.reference(), receiver.id(), StopType.PICKUP, at);
        // From the meeting point and the actual time, so that the client knows the delay.
        stops.refresh(receiver.reference());
        return new Receipt(receiver.id(), holder.driver(), holder.route(), receiver.driver(), receiver.route(),
                stops.estimatedArrival(receiver.id()));
    }

    // The delivery service now knows the driver who holds the parcel.
    public void resume(UUID delivery, UUID driver, UUID route, Instant at) {
        breakdowns.resumeTransfer(currentMission(delivery, driver, route).id(), at);
    }

    // For the deliveries that need no interruption: their pickup has not started.
    public void release(UUID delivery, Instant now) {
        if (!breakdowns.isAbandoned(delivery)) return;
        releaseIncoming(delivery, now);
        searchAgain(delivery, now);
    }

    // The driver who should have received the parcel is no longer expected.
    private void releaseIncoming(UUID delivery, Instant now) {
        incomingMission(delivery).ifPresent(mission -> {
            breakdowns.releaseTransfer(mission.id());
            withdraw(mission, "REASSIGNED", now);
        });
    }

    // Until the end of the day of the route: the pickup window may already be closed.
    private void searchAgain(UUID delivery, Instant now) {
        var today = now.atZone(DeliveryJob.ROUTE_ZONE).toLocalDate();
        var planned = job(delivery).routeDate();
        var last = planned.isAfter(today) ? planned : today;
        jdbc.update("""
                UPDATE ASSIGNMENT_REQUESTS SET STATE = 'PENDING', WAITING_SINCE = ?, PICKUP_END_AT = ?,
                    NO_REPLACEMENT_AT = NULL
                WHERE DELIVERY_ID = ? AND STATE = 'ASSIGNED'
                """, utc(now), utc(last.plusDays(1).atStartOfDay(DeliveryJob.ROUTE_ZONE).toInstant()),
                delivery.toString());
    }

    // Returns true for the first search without a driver since the breakdown.
    public boolean recordNoReplacement(UUID delivery, Instant now) {
        return jdbc.update("""
                UPDATE ASSIGNMENT_REQUESTS SET NO_REPLACEMENT_AT = ?
                WHERE DELIVERY_ID = ? AND NO_REPLACEMENT_AT IS NULL
                """, utc(now), delivery.toString()) == 1;
    }

    // The driver to replace. The meeting point is null when the parcel is not collected.
    public record Replaced(UUID driver, UUID route, Address meetingPoint) {}

    // Empty for a delivery that never had a driver.
    public Optional<Replaced> replaced(UUID delivery) {
        return currentMission(delivery).map(mission -> {
            Address meetingPoint = null;
            if (stops.isCompleted(mission.id(), StopType.PICKUP)) {
                meetingPoint = breakdowns.meetingPoint(breakdowns.latest(mission.route()).orElseThrow(),
                        mission.reference(), job(delivery).pickup().address());
            }
            return new Replaced(mission.driver(), mission.route(), meetingPoint);
        });
    }

    public void startPickup(UUID delivery, UUID driver, UUID route, Instant at) {
        recordStep("PICKUP_STARTED_AT", delivery, driver, route, at);
    }

    public void reachPickup(UUID delivery, UUID driver, UUID route, Instant at) {
        recordStep("PICKUP_REACHED_AT", delivery, driver, route, at);
    }

    public void startDropOff(UUID delivery, UUID driver, UUID route, Instant at) {
        recordStep("DROP_OFF_STARTED_AT", delivery, driver, route, at);
    }

    public void reachDropOff(UUID delivery, UUID driver, UUID route, Instant at) {
        recordStep("DROP_OFF_REACHED_AT", delivery, driver, route, at);
    }

    // The sender or the recipient was absent. The same driver tries once more, later on the
    // same day. Otherwise what remains leaves the route, so that the driver can go on, and the
    // mission is returned. A return is always planned again: the parcel cannot stay on board.
    public Optional<UUID> failAttempt(
            UUID delivery, UUID driver, UUID route, StopType operation, int attempt, Instant at
    ) {
        var mission = currentMission(delivery, driver, route);
        drivers.lock(driver).orElseThrow();
        boolean returning = operation == StopType.RETURN;
        Instant next = returning || attempt < MAX_ATTEMPTS ? at.plus(RETRY_DELAY) : null;
        String prefix = operation.name();
        jdbc.update("UPDATE MISSIONS SET " + prefix + "_REQUESTED_AT = NULL, " + prefix + "_STARTED_AT = NULL, "
                        + prefix + "_REACHED_AT = NULL, FAILED_ATTEMPTS = ?, NEXT_ATTEMPT_AT = ? WHERE MISSION_ID = ?",
                attempt, next == null ? null : utc(next), mission.id().toString());

        Instant limit = returning ? Instant.MAX : DeliveryJob.endOfDay(at);
        if (next == null || !stops.reschedule(mission.reference(), mission.id(), limit)) {
            next = null;
            jdbc.update("UPDATE MISSIONS SET NEXT_ATTEMPT_AT = NULL WHERE MISSION_ID = ?", mission.id().toString());
            stops.suspend(mission.reference(), mission.id());
        }
        breakdowns.addAttempt(delivery, attempt, next, at);
        return next == null ? Optional.of(mission.id()) : Optional.empty();
    }

    // The driver keeps the parcel and gives it back to the sender during the route.
    public void requireReturn(UUID delivery, UUID driver, UUID route, Instant at) {
        var mission = currentMission(delivery, driver, route);
        drivers.lock(driver).orElseThrow();
        var job = job(delivery).returned(at);
        recordReturn(mission.id(), job);
        stops.addReturn(mission.reference(), mission.id(), job.stops(mission.id().toString()).get(1));
        breakdowns.addOutcome(delivery, IncidentStepType.RETURN_PLANNED, at);
        // After a breakdown, another driver would take the parcel to the sender too.
        jdbc.update("UPDATE ASSIGNMENT_REQUESTS SET JOB = JSON(?) WHERE DELIVERY_ID = ?",
                JSON.writeValueAsString(job), delivery.toString());
        // The vehicle broke down before this decision.
        if (breakdowns.hasTransfer(mission.id())) {
            searchAgain(delivery, at);
        }
    }

    public void startReturn(UUID delivery, UUID driver, UUID route, Instant at) {
        recordStep("RETURN_STARTED_AT", delivery, driver, route, at);
    }

    public void reachReturn(UUID delivery, UUID driver, UUID route, Instant at) {
        recordStep("RETURN_REACHED_AT", delivery, driver, route, at);
    }

    // The sender has the parcel. The delivery is closed by the next event.
    public void completeReturn(UUID delivery, UUID driver, UUID route, Instant at) {
        var mission = currentMission(delivery, driver, route);
        drivers.lock(driver).orElseThrow();
        stops.complete(mission.reference(), mission.id(), StopType.RETURN, at);
    }

    // Like complete, returns the driver when nothing keeps the route open.
    public Optional<UUID> fail(UUID delivery, UUID driver, UUID route, Instant at) {
        var mission = currentMission(delivery, driver, route);
        drivers.lock(driver).orElseThrow();
        jdbc.update("UPDATE MISSIONS SET STATUS = 'FAILED', COMPLETED_AT = ? WHERE MISSION_ID = ?",
                utc(at), mission.id().toString());
        breakdowns.addOutcome(delivery, IncidentStepType.DELIVERY_FAILED, at);
        return stops.ended(mission.reference()) || !stops.started(mission.reference())
                ? Optional.of(driver) : Optional.empty();
    }

    private void recordStep(String column, UUID delivery, UUID driver, UUID route, Instant at) {
        jdbc.update("UPDATE MISSIONS SET " + column + " = ? WHERE MISSION_ID = ?",
                utc(at), currentMission(delivery, driver, route).id().toString());
    }

    // The parcel is on board and the next stop of the route can be executed.
    public void collect(UUID delivery, UUID driver, UUID route, Instant at) {
        var mission = currentMission(delivery, driver, route);
        // Same lock as an assignment or a departure, which read the completed stops.
        drivers.lock(driver).orElseThrow();
        stops.complete(mission.reference(), mission.id(), StopType.PICKUP, at);
        // The drop-off has its own attempts.
        jdbc.update("UPDATE MISSIONS SET FAILED_ATTEMPTS = 0, NEXT_ATTEMPT_AT = NULL WHERE MISSION_ID = ?",
                mission.id().toString());
    }

    // The parcel leaves the load and the mission is closed. Returns the driver when it was
    // the last stop of the route.
    public Optional<UUID> complete(UUID delivery, UUID driver, UUID route, Instant at) {
        var mission = currentMission(delivery, driver, route);
        drivers.lock(driver).orElseThrow();
        jdbc.update("UPDATE MISSIONS SET STATUS = 'COMPLETED', COMPLETED_AT = ? WHERE MISSION_ID = ?",
                utc(at), mission.id().toString());
        stops.complete(mission.reference(), mission.id(), StopType.DROP_OFF, at);
        return stops.ended(mission.reference()) ? Optional.of(driver) : Optional.empty();
    }

    public Optional<UUID> cancel(UUID delivery, Instant at) {
        var released = currentMission(delivery).flatMap(current -> withdraw(current, "CANCELLED", at));
        jdbc.update("""
                UPDATE ASSIGNMENT_REQUESTS SET STATE = 'CANCELLED', PROPOSED_ROUTE_ID = NULL, JOB = NULL
                WHERE DELIVERY_ID = ?
                """, delivery.toString());
        return released;
    }

    private record CurrentMission(UUID id, UUID driver, UUID route, String reference) {}

    private CurrentMission currentMission(UUID delivery, UUID driver, UUID route) {
        return currentMission(delivery)
                .filter(m -> m.driver().equals(driver) && m.route().equals(route))
                .orElseThrow(() -> new IllegalStateException("The current mission does not match"));
    }

    private Optional<CurrentMission> currentMission(UUID delivery) {
        return mission(delivery, "'ASSIGNED', 'ACKNOWLEDGED'");
    }

    private Optional<CurrentMission> incomingMission(UUID delivery) {
        return mission(delivery, "'INCOMING'");
    }

    private Optional<CurrentMission> mission(UUID delivery, String statuses) {
        return jdbc.query("""
                SELECT m.MISSION_ID, m.DRIVER_ID, r.ROUTE_ID, r.ROUTE_REFERENCE
                FROM MISSIONS m JOIN ROUTES r ON r.ROUTE_REFERENCE = m.ROUTE_REFERENCE
                WHERE m.DELIVERY_ID = ? AND m.STATUS IN (%s)
                """.formatted(statuses), (rs, n) -> new CurrentMission(UUID.fromString(rs.getString(1)),
                        UUID.fromString(rs.getString(2)), UUID.fromString(rs.getString(3)), rs.getString(4)),
                delivery.toString()).stream().findFirst();
    }

    // The row stays for the driver, only its stops leave the route.
    private Optional<UUID> withdraw(CurrentMission mission, String status, Instant at) {
        // Same lock as the departure of the driver: the first one saved wins.
        drivers.lock(mission.driver()).orElseThrow();
        jdbc.update("UPDATE MISSIONS SET STATUS = ?, REMOVED_AT = ? WHERE MISSION_ID = ?",
                status, utc(at), mission.id().toString());
        stops.remove(mission.reference(), mission.id());
        if (stops.ended(mission.reference())) {
            return Optional.of(mission.driver());
        }
        // The route had only started with this departure.
        return jdbc.query("""
                SELECT m.DRIVER_ID FROM MISSIONS m
                WHERE m.MISSION_ID = ? AND m.PICKUP_REQUESTED_AT IS NOT NULL AND m.PICKUP_STARTED_AT IS NULL
                  AND NOT EXISTS (SELECT 1 FROM ROUTE_STOPS s
                      WHERE s.ROUTE_REFERENCE = m.ROUTE_REFERENCE AND s.COMPLETED_AT IS NOT NULL)
                """, (rs, n) -> UUID.fromString(rs.getString(1)),
                mission.id().toString()).stream().findFirst();
    }

    private static OffsetDateTime utc(Instant at) {
        return at.atOffset(ZoneOffset.UTC);
    }
}
