package com.logiflow.delivery.domain.event;

public sealed interface DeliveryEvent
        permits DeliveryCreated, DeliveryCancelled {

    EventMetadata metadata();

    String eventType();

}