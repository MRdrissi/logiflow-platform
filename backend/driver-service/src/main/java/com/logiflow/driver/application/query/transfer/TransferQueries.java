package com.logiflow.driver.application.query.transfer;

import com.logiflow.driver.domain.exception.driver.DriverNotFoundException;
import com.logiflow.driver.domain.model.transfer.Transfer;
import com.logiflow.driver.domain.repository.DriverStore;
import com.logiflow.driver.domain.repository.transfer.TransferStore;

import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class TransferQueries {

    private final DriverStore drivers;
    private final TransferStore transfers;

    public TransferQueries(DriverStore drivers, TransferStore transfers) {
        this.drivers = drivers;
        this.transfers = transfers;
    }

    public List<Transfer> pending(String accountId) {
        return transfers.findPending(drivers.findByAccount(accountId)
                .orElseThrow(DriverNotFoundException::new).id());
    }
}
