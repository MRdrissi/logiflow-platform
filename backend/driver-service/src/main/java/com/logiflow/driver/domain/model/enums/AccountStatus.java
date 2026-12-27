package com.logiflow.driver.domain.model.enums;

public enum AccountStatus {
    PENDING,
    SENT,
    ACTIVE,
    SUSPENDED;

    // The invitation can be sent again until the driver uses the account.
    public boolean awaitsFirstAccess() {
        return this == PENDING || this == SENT;
    }
}
