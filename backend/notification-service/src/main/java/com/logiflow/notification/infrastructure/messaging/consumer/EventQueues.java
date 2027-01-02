package com.logiflow.notification.infrastructure.messaging.consumer;

import com.logiflow.notification.application.NotificationEvents;
import com.logiflow.notification.infrastructure.messaging.MessageEnvelope;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.Consumer;

// The Notification Service has its own subscriber on each queue: it never takes a message
// from the other services.
@Configuration
@ConditionalOnProperty(name = "logiflow.notifications.enabled", havingValue = "true")
class EventQueues {

    @Bean
    MessageHandler deliveryEvents(NotificationEvents events) {
        return new Subscription("LOGIFLOW_MESSAGING.DELIVERY_EVENTS_Q", events::deliveryEvent);
    }

    @Bean
    MessageHandler driverEvents(NotificationEvents events) {
        return new Subscription("LOGIFLOW_MESSAGING.DRIVER_EVENTS_Q", events::driverEvent);
    }

    private record Subscription(String queue, Consumer<MessageEnvelope> events) implements MessageHandler {

        @Override
        public String subscriber() {
            return "NOTIFICATION_SERVICE";
        }

        @Override
        public void handle(MessageEnvelope message) {
            events.accept(message);
        }
    }
}
