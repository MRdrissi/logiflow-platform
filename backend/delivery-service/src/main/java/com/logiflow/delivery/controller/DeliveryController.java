package com.logiflow.delivery.controller;

import com.logiflow.delivery.application.command.CancelDeliveryHandler;
import com.logiflow.delivery.application.command.CreateDeliveryHandler;
import com.logiflow.delivery.application.query.DeliveryFilter;
import com.logiflow.delivery.application.query.DeliveryQueries;
import com.logiflow.delivery.domain.command.CancelDelivery;
import com.logiflow.delivery.domain.command.CreateDelivery;
import com.logiflow.delivery.domain.exception.validation.InvalidCancellationReasonException;
import com.logiflow.delivery.domain.model.enums.CancellationReason;
import com.logiflow.delivery.domain.model.enums.DeliveryAlert;
import com.logiflow.delivery.domain.model.enums.DeliveryStatus;
import com.logiflow.delivery.domain.model.valueobjects.CancellationDetails;
import com.logiflow.delivery.dto.DeliveryView;
import com.logiflow.delivery.dto.quote.QuoteRequest;

import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/deliveries")
public class DeliveryController {
    // Strict decoding applies to these commands only. Reject injected fields at every level.
    private static final JsonMapper COMMANDS = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .build();

    private final CreateDeliveryHandler create;
    private final CancelDeliveryHandler cancel;
    private final DeliveryQueries queries;

    public DeliveryController(CreateDeliveryHandler create, CancelDeliveryHandler cancel,
                              DeliveryQueries queries) {
        this.create = create;
        this.cancel = cancel;
        this.queries = queries;
    }

    private record Order(String quoteId, QuoteRequest.PointRequest pickup,
                         QuoteRequest.PointRequest destination, QuoteRequest.ParcelRequest parcel) {}
    private record Cancellation(Integer expectedVersion, String reason, String comment) {}

    @PostMapping(consumes = "application/json")
    public ResponseEntity<DeliveryView> create(
            @RequestHeader("Idempotency-Key") String key,
            @RequestBody byte[] body, JwtAuthenticationToken auth) {
        Order order = decode(body, Order.class);
        if (order.pickup() == null || order.destination() == null || order.parcel() == null) {
            throw new IllegalArgumentException("Both delivery points and parcel are required");
        }
        var command = new CreateDelivery(uuid(key), auth.getToken().getSubject(),
                uuid(order.quoteId()), order.pickup().toDomain(), order.destination().toDomain(),
                order.parcel().toDomain());
        var view = DeliveryView.from(create.handle(command).delivery());
        return ResponseEntity.created(URI.create("/api/deliveries/" + view.id())).body(view);
    }

    @PostMapping(path = "/{id}/cancel", consumes = "application/json")
    public DeliveryView cancel(@PathVariable String id,
            @RequestHeader("Idempotency-Key") String key,
            @RequestBody byte[] body, JwtAuthenticationToken auth) {
        Cancellation input = decode(body, Cancellation.class);
        if (input.expectedVersion() == null || input.expectedVersion() < 1
                || input.expectedVersion() == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid expected version");
        }
        CancellationReason reason;
        try {
            reason = input.reason() == null ? null : CancellationReason.valueOf(input.reason());
        } catch (IllegalArgumentException invalid) {
            throw new InvalidCancellationReasonException("Unknown cancellation reason");
        }
        var command = new CancelDelivery(uuid(key), uuid(id), auth.getToken().getSubject(),
                input.expectedVersion(), new CancellationDetails(reason, input.comment()));
        return DeliveryView.from(cancel.handle(command).delivery());
    }

    @GetMapping
    public DeliveryQueries.Page list(JwtAuthenticationToken auth,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "ALL") DeliveryFilter.Tab tab,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Set<DeliveryStatus> statuses,
            @RequestParam(required = false) Instant createdFrom,
            @RequestParam(required = false) Instant createdTo,
            @RequestParam(required = false) String clientId,
            @RequestParam(required = false) UUID driverId,
            @RequestParam(required = false) Set<DeliveryAlert> alerts,
            @RequestParam(defaultValue = "createdAt,desc") String sort) {
        return queries.list(reader(auth), new DeliveryFilter(page, size, tab, search, statuses,
                createdFrom, createdTo, clientId, driverId, alerts, sort));
    }

    @GetMapping("/{id}")
    public DeliveryView detail(@PathVariable String id, JwtAuthenticationToken auth) {
        return queries.detail(reader(auth), uuid(id));
    }

    @GetMapping("/{id}/history")
    public DeliveryQueries.History history(@PathVariable String id, JwtAuthenticationToken auth) {
        return queries.history(reader(auth), uuid(id));
    }

    // The own steps of a driver, contract section 6.10.
    @GetMapping("/{id}/driver-history")
    public DeliveryQueries.History driverHistory(@PathVariable String id, JwtAuthenticationToken auth) {
        return queries.driverHistory(auth.getToken().getSubject(), uuid(id));
    }

    private static DeliveryQueries.Reader reader(JwtAuthenticationToken auth) {
        return new DeliveryQueries.Reader(auth.getToken().getSubject(),
                auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN")));
    }

    private static UUID uuid(String value) {
        if (value == null || !value.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) {
            throw new IllegalArgumentException("A canonical UUID is required");
        }
        return UUID.fromString(value);
    }

    private static <T> T decode(byte[] body, Class<T> type) {
        try {
            T input = COMMANDS.readValue(body, type);
            if (input != null) {
                return input;
            }
        } catch (JacksonException malformed) {
            throw new IllegalArgumentException("Invalid delivery request", malformed);
        }
        throw new IllegalArgumentException("Missing delivery request");
    }
}
