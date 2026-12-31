package com.logiflow.driver.domain.repository.transfer;

import com.logiflow.driver.domain.model.transfer.Transfer;

import java.util.List;
import java.util.UUID;

public interface TransferStore {

    // Transfers that this driver has to give or to receive, oldest first.
    List<Transfer> findPending(UUID driverId);
}
