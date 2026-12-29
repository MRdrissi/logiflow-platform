package com.logiflow.delivery.domain.repository;

import com.logiflow.delivery.domain.model.entities.OneTimeCode;

import java.util.List;
import java.util.UUID;

public interface OneTimeCodeStore {

    // Every code of the delivery, locked until the end of the transaction,
    // so that simultaneous attempts are counted one by one.
    List<OneTimeCode> lock(UUID deliveryId);

    void insert(OneTimeCode code);

    void update(OneTimeCode code);
}
