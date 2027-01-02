package com.logiflow.notification.infrastructure.messaging.consumer;

import com.logiflow.notification.infrastructure.messaging.MessageEnvelope;

// Declare one bean per consumed queue. Without any handler, nothing is consumed.
public interface MessageHandler {

    // Qualified name, for example LOGIFLOW_MESSAGING.DRIVER_EVENTS_Q.
    String queue();

    String subscriber();

    // Runs in the consumer transaction. Throw an exception to reject the message,
    // including for an unknown type or version. Never quote the payload in it: it is logged.
    void handle(MessageEnvelope message);
}
