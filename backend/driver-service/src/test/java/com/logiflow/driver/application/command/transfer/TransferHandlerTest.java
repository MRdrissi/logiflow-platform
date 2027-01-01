package com.logiflow.driver.application.command.transfer;

import com.logiflow.driver.application.command.shift.DriverActivityHandler;
import com.logiflow.driver.domain.exception.route.RouteUpdateNotAcknowledgedException;
import com.logiflow.driver.domain.exception.route.StopNotNextException;
import com.logiflow.driver.domain.exception.shift.DriverOfflineException;
import com.logiflow.driver.domain.exception.transfer.HandoverNotConfirmedException;
import com.logiflow.driver.domain.exception.transfer.TransferNotFoundException;
import com.logiflow.driver.domain.model.enums.AccountStatus;
import com.logiflow.driver.domain.model.route.Route;
import com.logiflow.driver.domain.model.route.RouteStop;
import com.logiflow.driver.domain.model.route.StopType;
import com.logiflow.driver.domain.model.transfer.Receipt;
import com.logiflow.driver.domain.model.transfer.Transfer;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.route.RouteStore;
import com.logiflow.driver.domain.repository.transfer.TransferStore;
import com.logiflow.driver.domain.service.MissionEvents;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.support.TransactionOperations;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.logiflow.driver.DriverFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class TransferHandlerTest {

    private static final UUID DELIVERY_ID = MISSION.deliveryId();
    private static final Transfer.Role SENDER = Transfer.Role.SENDER;
    private static final Transfer.Role RECEIVER = Transfer.Role.RECEIVER;

    private final DriverStore drivers = mock(DriverStore.class);
    private final TransferStore transfers = mock(TransferStore.class);
    private final RouteStore routes = mock(RouteStore.class);
    private final DriverActivityHandler activity = mock(DriverActivityHandler.class);
    private final MissionEvents events = mock(MissionEvents.class);

    private final TransferHandler handler = new TransferHandler(
            drivers, transfers, routes, activity, events,
            TransactionOperations.withoutTransaction(), Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void storeDriver() {
        when(drivers.findByAccount("account-1")).thenReturn(Optional.of(driver(AccountStatus.ACTIVE)));
    }

    private void stored(Transfer before, Transfer after) {
        when(transfers.find(DRIVER_ID, DELIVERY_ID))
                .thenReturn(Optional.of(before)).thenReturn(Optional.of(after));
    }

    private void nextPickup(UUID delivery) {
        when(routes.findCurrent(eq(DRIVER_ID), any(LocalDate.class))).thenReturn(Optional.of(
                new Route("RT-041", LocalDate.of(2027, 1, 10), 1, List.of(new RouteStop(
                        1, StopType.PICKUP, delivery, "LF-1", MISSION.pickup(), BigDecimal.ONE,
                        BigDecimal.ONE, true, BigDecimal.ONE, null, null)))));
    }

    private void nothingSaved() {
        verify(transfers, never()).confirmHandover(any(), any());
        verify(transfers, never()).confirmReceipt(any(), any());
        verifyNoInteractions(events);
    }

    @Test
    void savesTheHandoverUnderTheLock() {

        Transfer after = transfer(SENDER, NOW, null);
        stored(transfer(SENDER, null, null), after);

        assertEquals(after, handler.confirmHandover("account-1", DELIVERY_ID));

        InOrder order = inOrder(transfers);
        order.verify(transfers).lock(DELIVERY_ID);
        order.verify(transfers).find(DRIVER_ID, DELIVERY_ID);
        order.verify(transfers).confirmHandover(DELIVERY_ID, NOW);
        // The sender broke down: no shift is required.
        verifyNoInteractions(activity, events);
    }

    @Test
    void savesTheReceiptWhenTheMeetingIsTheNextStop() {

        Transfer after = transfer(RECEIVER, NOW, NOW);
        stored(transfer(RECEIVER, NOW, null), after);
        nextPickup(DELIVERY_ID);
        Receipt receipt = new Receipt(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                DRIVER_ID, UUID.randomUUID(), NOW.plusSeconds(1680));
        when(transfers.confirmReceipt(DELIVERY_ID, NOW)).thenReturn(receipt);

        assertEquals(after, handler.confirmReceipt("account-1", DELIVERY_ID));
        verify(activity).routeStarted(DRIVER_ID);
        verify(events).transferConfirmed(DELIVERY_ID, receipt, NOW);

        // The answer to a repeated confirmation, without another message.
        assertEquals(after, handler.confirmReceipt("account-1", DELIVERY_ID));
        verify(transfers, times(1)).confirmReceipt(any(), any());
        verifyNoMoreInteractions(events);
    }

    @Test
    void refusesTheReceiptBeforeTheHandoverOrAnotherStop() {

        stored(transfer(RECEIVER, null, null), transfer(RECEIVER, NOW, null));
        nextPickup(UUID.randomUUID());

        assertThrows(HandoverNotConfirmedException.class,
                () -> handler.confirmReceipt("account-1", DELIVERY_ID));
        assertThrows(StopNotNextException.class,
                () -> handler.confirmReceipt("account-1", DELIVERY_ID));
        nothingSaved();
        verifyNoInteractions(activity);
    }

    @Test
    void refusesTheReceiptBeforeTheAcknowledgementOfTheRoute() {

        stored(transfer(RECEIVER, NOW, null), transfer(RECEIVER, NOW, null));
        nextPickup(DELIVERY_ID);
        when(transfers.awaitsAcknowledgement(DRIVER_ID)).thenReturn(true);

        assertThrows(RouteUpdateNotAcknowledgedException.class,
                () -> handler.confirmReceipt("account-1", DELIVERY_ID));
        nothingSaved();
        verifyNoInteractions(activity);
    }

    @Test
    void refusesAReceiverWhoIsNotOnShift() {

        stored(transfer(RECEIVER, NOW, null), transfer(RECEIVER, NOW, null));
        nextPickup(DELIVERY_ID);
        when(activity.routeStarted(DRIVER_ID)).thenThrow(new DriverOfflineException());

        assertThrows(DriverOfflineException.class,
                () -> handler.confirmReceipt("account-1", DELIVERY_ID));
        nothingSaved();
    }

    @Test
    void refusesTheOtherRoleAndAnUnknownTransfer() {

        stored(transfer(SENDER, NOW, null), transfer(RECEIVER, null, null));
        assertThrows(TransferNotFoundException.class,
                () -> handler.confirmReceipt("account-1", DELIVERY_ID));
        assertThrows(TransferNotFoundException.class,
                () -> handler.confirmHandover("account-1", DELIVERY_ID));

        UUID unknown = UUID.randomUUID();
        assertThrows(TransferNotFoundException.class,
                () -> handler.confirmHandover("account-1", unknown));
        nothingSaved();
    }
}
