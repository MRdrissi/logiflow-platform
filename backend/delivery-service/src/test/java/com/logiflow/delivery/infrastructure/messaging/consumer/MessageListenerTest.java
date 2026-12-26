package com.logiflow.delivery.infrastructure.messaging.consumer;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MessageListenerTest {

    @Test
    void shouldIncreaseDelayUpToLimit() {

        List<Integer> delays = IntStream.rangeClosed(1, 7)
                .map(MessageListener::delaySeconds)
                .boxed()
                .toList();

        assertEquals(List.of(1, 2, 4, 8, 16, 16, 16), delays);
    }
}
