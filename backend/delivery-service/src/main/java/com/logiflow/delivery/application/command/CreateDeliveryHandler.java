package com.logiflow.delivery.application.command;

import com.logiflow.delivery.application.idempotency.CommandFingerprint;
import com.logiflow.delivery.application.idempotency.CommandIdempotency;
import com.logiflow.delivery.application.idempotency.receipt.CommandReceipt;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.event.DeliveryCreated;
import com.logiflow.delivery.domain.exception.quote.QuoteInvalidException;
import com.logiflow.delivery.domain.model.entities.Delivery;
import com.logiflow.delivery.domain.model.entities.DeliveryQuote;
import com.logiflow.delivery.domain.model.valueobjects.location.RouteEstimate;
import com.logiflow.delivery.domain.repository.DeliveryEventStore;
import com.logiflow.delivery.domain.repository.DeliveryQuoteStore;
import com.logiflow.delivery.domain.repository.DeliveryReferenceGenerator;
import com.logiflow.delivery.domain.service.TransportRules;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class CreateDeliveryHandler {

    private static final String COMMAND_TYPE =
            "CreateDelivery";

    private final DeliveryEventStore eventStore;
    private final CommandIdempotency idempotency;
    private final DeliveryReferenceGenerator referenceGenerator;
    private final DeliveryQuoteStore quoteStore;
    private final Clock clock;

    public CreateDeliveryHandler(
            DeliveryEventStore eventStore,
            CommandIdempotency idempotency,
            DeliveryReferenceGenerator referenceGenerator,
            DeliveryQuoteStore quoteStore,
            Clock clock
    ) {
        this.eventStore = eventStore;
        this.idempotency = idempotency;
        this.referenceGenerator = referenceGenerator;
        this.quoteStore = quoteStore;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CommandResult handle(CreateDelivery command) {

        Objects.requireNonNull(command, "command");

        UUID deliveryId = UUID.randomUUID();

        String requestHash =
                CommandFingerprint.forCreate(command);

        CommandReceipt receipt = new CommandReceipt(
                command.actorId(),
                command.commandId(),
                COMMAND_TYPE,
                requestHash,
                deliveryId,
                1
        );

        Optional<CommandResult> replay =
                idempotency.reserveOrReplay(receipt);

        if (replay.isPresent()) {

            return replay.get();
        }

        // Everything below runs only for a fresh command: a retry keeps the original
        // reference and price, even if the quote has expired since.
        Instant occurredAt = clock.instant();

        DeliveryQuote quote = usableQuote(command, occurredAt);

        DeliveryCreated event = Delivery.create(
                command,
                deliveryId,
                referenceGenerator.nextReference(occurredAt),
                quote.price(),
                UUID.randomUUID(),
                occurredAt
        );

        eventStore.append(event);
        quoteStore.markUsed(quote.id(), deliveryId);

        Delivery delivery = Delivery.from(event);

        return new CommandResult(
                delivery,
                Optional.of(event)
        );
    }

    // The stored route is reused: the provider is not called again.
    private DeliveryQuote usableQuote(CreateDelivery command, Instant now) {

        DeliveryQuote quote = quoteStore.findForUpdate(command.quoteId())
                .orElseThrow(QuoteInvalidException::new);

        quote.checkUsableFor(
                command.actorId(),
                CommandFingerprint.forOrder(
                        command.pickup(), command.destination(), command.parcel()),
                command.parcel(),
                now
        );

        TransportRules.checkRequest(
                command.pickup(), command.destination(), command.parcel(), now);
        TransportRules.checkTrip(command.pickup(), command.destination(), new RouteEstimate(
                command.pickup().address(), command.destination().address(),
                quote.distanceKm(), quote.durationMinutes()));

        return quote;
    }
}
