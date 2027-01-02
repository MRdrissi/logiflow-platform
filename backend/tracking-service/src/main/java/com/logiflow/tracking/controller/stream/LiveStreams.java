package com.logiflow.tracking.controller.stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

// Each event holds the whole current state, so a new connection needs nothing from the last one.
@Component
public class LiveStreams {

    private static final Logger LOG = LoggerFactory.getLogger(LiveStreams.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final long RECONNECT_MILLIS = 3000;

    private final Set<Subscription> subscriptions = ConcurrentHashMap.newKeySet();

    private static final class Subscription {
        private final SseEmitter emitter;
        private final String event;
        private final Supplier<?> state;
        private String last;

        private Subscription(SseEmitter emitter, String event, Supplier<?> state) {
            this.emitter = emitter;
            this.event = event;
            this.state = state;
        }

        private synchronized void send() throws IOException {
            String current = JSON.writeValueAsString(state.get());
            if (current.equals(last)) {
                // Keeps the connection open, and reveals the ones that are gone.
                emitter.send(SseEmitter.event().comment("alive"));
            } else {
                emitter.send(SseEmitter.event().name(event).reconnectTime(RECONNECT_MILLIS)
                        .data(current, MediaType.TEXT_PLAIN));
                last = current;
            }
        }
    }

    // The state is read before the answer starts: a refusal keeps its normal error.
    public SseEmitter open(String event, Duration duration, Supplier<?> state) throws IOException {
        state.get();
        SseEmitter emitter = new SseEmitter(Math.max(1, duration.toMillis()));
        Subscription subscription = new Subscription(emitter, event, state);
        emitter.onCompletion(() -> subscriptions.remove(subscription));
        emitter.onTimeout(emitter::complete);
        emitter.onError(error -> subscriptions.remove(subscription));
        subscription.send();
        subscriptions.add(subscription);
        return emitter;
    }

    public void broadcast() {
        for (Subscription subscription : subscriptions) {
            try {
                subscription.send();
            } catch (IOException | IllegalStateException gone) {
                subscriptions.remove(subscription);
            } catch (RuntimeException exception) {
                // The client comes back by itself, and its access is checked again.
                LOG.warn("Stream closed: {}", exception.getClass().getSimpleName());
                subscriptions.remove(subscription);
                subscription.emitter.complete();
            }
        }
    }

    // Otherwise the server would wait for the open streams before it stops.
    @EventListener(ContextClosedEvent.class)
    public void close() {
        subscriptions.forEach(subscription -> subscription.emitter.complete());
    }
}
