package com.logiflow.delivery.domain.repository;

import com.logiflow.delivery.domain.model.entities.DeliveryQuote;

import java.util.Optional;
import java.util.UUID;

public interface DeliveryQuoteStore {

    void save(DeliveryQuote quote);

    // Locks the quote until the end of the transaction, so it is used only once.
    Optional<DeliveryQuote> findForUpdate(UUID quoteId);

    void markUsed(UUID quoteId, UUID deliveryId);
}
