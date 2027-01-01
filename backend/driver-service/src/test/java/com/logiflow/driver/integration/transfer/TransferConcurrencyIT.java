package com.logiflow.driver.integration.transfer;

import com.logiflow.driver.application.command.transfer.TransferHandler;
import com.logiflow.driver.domain.model.incident.IncidentStepType;
import com.logiflow.driver.domain.model.transfer.Transfer;
import com.logiflow.driver.infrastructure.messaging.DriverEventPublisher;
import com.logiflow.driver.integration.assignment.DeliveryScenario;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static com.logiflow.driver.DriverFixtures.MISSION;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// The same receipt arrives twice at the same moment, for example after a lost response.
// The transactions are committed, so the test deletes its own rows.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "eureka.client.enabled=false", "logiflow.assignment.enabled=false",
        "routing.openrouteservice.api-key="
})
class TransferConcurrencyIT extends DeliveryScenario {

    // No message may stay in the queue.
    @MockitoBean
    private DriverEventPublisher events;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @AfterEach
    void cleanup() throws InterruptedException {
        executor.shutdown();
        executor.awaitTermination(30, TimeUnit.SECONDS);
        String owners = "(SELECT DRIVER_ID FROM DRIVERS WHERE DEPOT_CODE = ?)";
        for (String table : List.of("TRANSFERS", "INCIDENT_STEPS", "INCIDENT_OPERATIONS", "INCIDENTS")) {
            jdbc.update("DELETE FROM " + table + " WHERE INCIDENT_ID IN "
                    + "(SELECT INCIDENT_ID FROM INCIDENTS WHERE DRIVER_ID IN " + owners + ")", city);
        }
        jdbc.update("DELETE FROM ROUTE_STOPS WHERE ROUTE_REFERENCE IN "
                + "(SELECT ROUTE_REFERENCE FROM ROUTES WHERE DRIVER_ID IN " + owners + ")", city);
        jdbc.update("DELETE FROM ASSIGNMENT_REQUESTS WHERE DELIVERY_ID = ?", delivery.toString());
        for (String table : List.of("MISSIONS", "ROUTES")) {
            jdbc.update("DELETE FROM " + table + " WHERE DRIVER_ID IN " + owners, city);
        }
        jdbc.update("DELETE FROM DRIVERS WHERE DEPOT_CODE = ?", city);
        jdbc.update("DELETE FROM DEPOTS WHERE CODE = ?", city);
    }

    @Test
    void twoReceiptsAtTheSameMomentMoveTheParcelOnce() throws Exception {
        var handler = new TransferHandler(drivers, transfers, routes, activity, events, transactions,
                Clock.fixed(BREAKDOWN.plusSeconds(600), ZoneOffset.UTC));
        UUID sara = transactions.execute(status -> {
            collect();
            UUID receiver = driver("Sara");
            breakDown(omar, HAY_RIAD);
            interrupt(6, BREAKDOWN);
            missions.acknowledgeTransfer(receiver, delivery, BREAKDOWN);
            handler.confirmHandover(omar.toString(), delivery);
            return receiver;
        });

        // The first transaction is still open when the second one starts, so the second one waits.
        Future<Transfer> waiting = transactions.execute(status -> {
            handler.confirmReceipt(sara.toString(), delivery);
            Future<Transfer> submitted = executor.submit(
                    () -> handler.confirmReceipt(sara.toString(), delivery));
            assertThrows(TimeoutException.class, () -> submitted.get(1, TimeUnit.SECONDS));
            return submitted;
        });

        assertEquals(Transfer.Status.COMPLETED, waiting.get(30, TimeUnit.SECONDS).status());
        assertEquals(1, timeline().stream()
                .filter(step -> step.type() == IncidentStepType.RECEIPT_CONFIRMED).count());
        verify(events, times(1)).transferConfirmed(eq(delivery), any(), any());
        var loads = works.find(List.of(omar, sara), MISSION.route().date());
        assertEquals(0, loads.get(omar).load().parcelCount());
        assertEquals(1, loads.get(sara).load().parcelCount());
    }
}
