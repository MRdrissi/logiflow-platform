package com.logiflow.tracking.controller.stream;

import com.logiflow.tracking.application.live.LiveQueries;
import com.logiflow.tracking.controller.TrackingController;

import org.springframework.http.MediaType;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import java.util.function.Supplier;

// From the system to the screens only. The positions arrive by PositionController.
@RestController
@RequestMapping(path = "/api/tracking", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
public class StreamController {

    private final LiveQueries queries;
    private final LiveStreams streams;
    private final Clock clock;

    public StreamController(LiveQueries queries, LiveStreams streams, Clock clock) {
        this.queries = queries;
        this.streams = streams;
        this.clock = clock;
    }

    @GetMapping("/deliveries/{deliveryId}/stream")
    public SseEmitter delivery(@PathVariable UUID deliveryId, JwtAuthenticationToken user) throws IOException {
        return open("delivery", user, () -> queries.delivery(
                deliveryId, user.getToken().getSubject(), TrackingController.isAdmin(user)));
    }

    @GetMapping("/me/stream")
    public SseEmitter ownTour(JwtAuthenticationToken user) throws IOException {
        return open("tour", user, () -> queries.ownTour(user.getToken().getSubject()));
    }

    @GetMapping("/tours/stream")
    public SseEmitter tours(JwtAuthenticationToken user) throws IOException {
        return open("tours", user, queries::tours);
    }

    // A stream never outlives the token that opened it.
    private SseEmitter open(String event, JwtAuthenticationToken user, Supplier<?> state) throws IOException {
        return streams.open(event, Duration.between(clock.instant(), user.getToken().getExpiresAt()), state);
    }
}
