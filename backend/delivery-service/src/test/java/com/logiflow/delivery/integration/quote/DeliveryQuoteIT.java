package com.logiflow.delivery.integration.quote;

import com.logiflow.delivery.application.command.CommandResult;
import com.logiflow.delivery.application.command.CreateDeliveryHandler;
import com.logiflow.delivery.application.command.quote.QuoteDeliveryHandler;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.exception.quote.QuoteInvalidException;
import com.logiflow.delivery.domain.exception.quote.QuoteMismatchException;
import com.logiflow.delivery.domain.model.entities.DeliveryQuote;
import com.logiflow.delivery.domain.model.valueobjects.location.RouteEstimate;
import com.logiflow.delivery.domain.repository.DeliveryQuoteStore;
import com.logiflow.delivery.infrastructure.messaging.publisher.DeliveryEventPublisher;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.logiflow.delivery.DeliveryFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Quote storage and its verification at creation, committed in Oracle.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class DeliveryQuoteIT {

    // These tests commit: a real message would outlive its deleted delivery.
    @MockitoBean
    private DeliveryEventPublisher publisher;

    @Autowired
    private CreateDeliveryHandler handler;

    @Autowired
    private DeliveryQuoteStore quoteStore;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final String clientId = UUID.randomUUID().toString();

    private CreateDelivery order(UUID quoteId) {
        return new CreateDelivery(
                UUID.randomUUID(), clientId, quoteId, PICKUP, DESTINATION, PARCEL);
    }

    private CreateDelivery quotedOrder(Duration age) {
        CreateDelivery order = order(UUID.randomUUID());
        quoteStore.save(quoteFor(order, Instant.now().minus(age)));
        return order;
    }

    private DeliveryQuote stored(UUID quoteId) {
        return new TransactionTemplate(transactionManager)
                .execute(status -> quoteStore.findForUpdate(quoteId).orElseThrow());
    }

    private int count(String table, String column) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE " + column + " = ?",
                Integer.class, clientId);
    }

    private void assertNothingCreated() {
        assertEquals(0, count("DELIVERY_EVENTS", "ACTOR_ID"));
        assertEquals(0, count("DELIVERY_COMMAND_RECEIPTS", "ACTOR_ID"));
    }

    @Test
    void shouldRestoreStoredQuote() {
        DeliveryQuote quote = quoteFor(
                order(UUID.randomUUID()), Instant.parse("2027-01-10T12:00:00.123456789Z"));

        quoteStore.save(quote);

        assertEquals(quote, stored(quote.id()));
    }

    @Test
    void shouldCreateAtQuotedPriceAndBindTheQuote() {
        CreateDelivery order = quotedOrder(Duration.ZERO);

        CommandResult result = handler.handle(order);

        assertEquals(PRICE, result.delivery().price());
        assertEquals(result.delivery().id(), stored(order.quoteId()).deliveryId());
    }

    @Test
    void shouldCreateOneDeliveryFromARealQuoteSubmittedTwice() {
        // Only the route provider is simulated.
        DeliveryQuote quote = new QuoteDeliveryHandler(
                (pickup, destination) -> new RouteEstimate(
                        pickup, destination, new BigDecimal("6.4"), 24),
                quoteStore, Clock.systemUTC()
        ).handle(clientId, PICKUP, DESTINATION, PARCEL);

        assertNothingCreated();

        CreateDelivery order = order(quote.id());
        CommandResult first = handler.handle(order);
        CommandResult second = handler.handle(order);

        assertEquals(quote.price(), first.delivery().price());
        assertTrue(second.replayed());
        assertEquals(first.delivery().id(), second.delivery().id());
        assertEquals(1, count("DELIVERY_EVENTS", "ACTOR_ID"));
    }

    @Test
    void shouldRefuseAnotherClientsQuote() {
        CreateDelivery owned = quotedOrder(Duration.ZERO);
        String otherClient = UUID.randomUUID().toString();
        CreateDelivery stolen = new CreateDelivery(UUID.randomUUID(), otherClient,
                owned.quoteId(), PICKUP, DESTINATION, PARCEL);

        assertThrows(QuoteInvalidException.class, () -> handler.handle(stolen));

        assertEquals(0, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM DELIVERY_EVENTS WHERE ACTOR_ID = ?",
                Integer.class, otherClient));
        assertFalse(stored(owned.quoteId()).used());
    }

    @Test
    void shouldRefuseUnknownExpiredOrChangedOrder() {
        CreateDelivery fresh = quotedOrder(Duration.ZERO);
        CreateDelivery changed = new CreateDelivery(UUID.randomUUID(), clientId,
                fresh.quoteId(), PICKUP, DESTINATION, parcel("0.600"));

        assertThrows(QuoteInvalidException.class, () -> handler.handle(order(UUID.randomUUID())));
        assertThrows(QuoteInvalidException.class, () ->
                handler.handle(quotedOrder(Duration.ofMinutes(15))));
        assertThrows(QuoteMismatchException.class, () -> handler.handle(changed));

        assertNothingCreated();
        assertFalse(stored(fresh.quoteId()).used());
    }

    @Test
    void shouldReplayIdenticalRetryAfterExpiry() {
        CreateDelivery order = quotedOrder(Duration.ZERO);
        CommandResult first = handler.handle(order);

        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                jdbcTemplate.update("""
                        UPDATE DELIVERY_QUOTES
                        SET CREATED_AT = CREATED_AT - INTERVAL '1' HOUR
                        WHERE QUOTE_ID = ?
                        """, order.quoteId().toString()));

        CommandResult retry = handler.handle(order);

        assertTrue(retry.replayed());
        assertEquals(first.delivery().id(), retry.delivery().id());
    }

    @Test
    void shouldUseAQuoteOnlyOnceUnderConcurrency() throws Exception {
        CreateDelivery first = quotedOrder(Duration.ZERO);
        CreateDelivery second = order(first.quoteId());

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CyclicBarrier start = new CyclicBarrier(2);

        try {
            List<Future<Boolean>> attempts = List.of(
                    executor.submit(attempt(first, start)),
                    executor.submit(attempt(second, start)));

            boolean firstCreated = attempts.get(0).get(60, TimeUnit.SECONDS);
            boolean secondCreated = attempts.get(1).get(60, TimeUnit.SECONDS);

            assertTrue(firstCreated ^ secondCreated);
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(30, TimeUnit.SECONDS));
        }

        assertEquals(1, count("DELIVERY_EVENTS", "ACTOR_ID"));
        assertEquals(1, count("DELIVERY_COMMAND_RECEIPTS", "ACTOR_ID"));
    }

    private Callable<Boolean> attempt(CreateDelivery order, CyclicBarrier start) {
        return () -> {
            start.await(30, TimeUnit.SECONDS);
            try {
                handler.handle(order);
                return true;
            } catch (QuoteInvalidException exception) {
                return false;
            }
        };
    }

    @AfterEach
    void cleanup() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            jdbcTemplate.update(
                    "DELETE FROM DELIVERY_COMMAND_RECEIPTS WHERE ACTOR_ID = ?", clientId);
            jdbcTemplate.update("DELETE FROM DELIVERY_READ_MODEL WHERE CLIENT_ID = ?", clientId);
            jdbcTemplate.update("DELETE FROM DELIVERY_EVENTS WHERE ACTOR_ID = ?", clientId);
            jdbcTemplate.update("DELETE FROM DELIVERY_QUOTES WHERE CLIENT_ID = ?", clientId);
        });
    }
}
