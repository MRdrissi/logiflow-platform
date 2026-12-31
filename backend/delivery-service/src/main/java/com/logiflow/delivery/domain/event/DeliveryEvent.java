package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;

public sealed interface DeliveryEvent
        permits DeliveryCreated, DeliveryCancelled, DeliveryAssigned, DeliveryReassigned,
        DeliveryResumed, DeliveryExecutionEvent {

    EventMetadata metadata();

    String eventType();

}
