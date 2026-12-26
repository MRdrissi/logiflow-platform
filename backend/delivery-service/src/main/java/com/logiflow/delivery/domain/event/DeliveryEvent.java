package com.logiflow.delivery.domain.event;

import com.logiflow.delivery.domain.event.metadata.EventMetadata;

public sealed interface DeliveryEvent
        permits DeliveryCreated, DeliveryCancelled {

    EventMetadata metadata();

    String eventType();

}