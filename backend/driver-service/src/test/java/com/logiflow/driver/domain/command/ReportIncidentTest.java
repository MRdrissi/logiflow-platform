package com.logiflow.driver.domain.command;

import com.logiflow.driver.domain.model.incident.Incident;
import com.logiflow.driver.domain.model.incident.IncidentReason;
import com.logiflow.driver.domain.model.incident.IncidentScope;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ReportIncidentTest {

    private static final UUID DELIVERY = UUID.randomUUID();

    private static ReportIncident report(
            IncidentScope scope, IncidentReason reason, String description, UUID delivery
    ) {
        return new ReportIncident(UUID.randomUUID(), scope, reason, description, delivery, null);
    }

    private static void refused(
            IncidentScope scope, IncidentReason reason, String description, UUID delivery
    ) {
        assertThrows(IllegalArgumentException.class,
                () -> report(scope, reason, description, delivery));
    }

    @ParameterizedTest
    @EnumSource(value = IncidentReason.class, names = {"VEHICLE_BREAKDOWN", "OTHER"},
            mode = EnumSource.Mode.EXCLUDE)
    void aReasonOfOneParcelNeedsItsDelivery(IncidentReason reason) {
        assertNull(report(IncidentScope.DELIVERY, reason, "  ", DELIVERY).description());
        refused(IncidentScope.DELIVERY, reason, null, null);
        refused(IncidentScope.ROUTE, reason, null, null);
    }

    @Test
    void aBreakdownConcernsTheWholeRoute() {
        report(IncidentScope.ROUTE, IncidentReason.VEHICLE_BREAKDOWN, null, null);
        refused(IncidentScope.DELIVERY, IncidentReason.VEHICLE_BREAKDOWN, null, DELIVERY);
        refused(IncidentScope.ROUTE, IncidentReason.VEHICLE_BREAKDOWN, null, DELIVERY);
    }

    @Test
    void anotherReasonNeedsADescription() {
        assertEquals("Road closed", report(
                IncidentScope.ROUTE, IncidentReason.OTHER, " Road closed ", null).description());
        report(IncidentScope.DELIVERY, IncidentReason.OTHER, "Wrong street", DELIVERY);
        refused(IncidentScope.ROUTE, IncidentReason.OTHER, null, null);
        refused(IncidentScope.DELIVERY, IncidentReason.OTHER, "   ", DELIVERY);
    }

    @Test
    void refusesAMissingFieldOrATooLongDescription() {
        refused(null, IncidentReason.OTHER, "Text", null);
        refused(IncidentScope.ROUTE, null, "Text", null);
        report(IncidentScope.ROUTE, IncidentReason.OTHER, "x".repeat(1000), null);
        refused(IncidentScope.ROUTE, IncidentReason.OTHER, "x".repeat(1001), null);
    }

    @Test
    void aPositionIsCompleteAndRounded() {
        assertEquals(new Incident.Position(new BigDecimal("33.957"), new BigDecimal("-6.87")),
                new Incident.Position(new BigDecimal("33.9570001"), new BigDecimal("-6.8700000")));
        assertThrows(IllegalArgumentException.class,
                () -> new Incident.Position(new BigDecimal("33.957"), null));
        assertThrows(IllegalArgumentException.class,
                () -> new Incident.Position(new BigDecimal("90.1"), BigDecimal.ONE));
        assertThrows(IllegalArgumentException.class,
                () -> new Incident.Position(BigDecimal.ONE, new BigDecimal("-180.1")));
    }
}
