package com.logiflow.delivery.domain.repository;

import java.time.Instant;

public interface DeliveryReferenceGenerator {

    // Returns a unique public reference for a delivery created at the given instant.
    String nextReference(Instant createdAt);
}
