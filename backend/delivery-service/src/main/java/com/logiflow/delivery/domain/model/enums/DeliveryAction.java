package com.logiflow.delivery.domain.model.enums;

import java.util.ArrayList;
import java.util.List;

// What the owner of a delivery may do now. An administrator only reads.
public enum DeliveryAction {

    CANCEL,
    CONTACT_DRIVER;

    // The commands still check their own rules: this list only guides the screens.
    public static List<DeliveryAction> ofOwner(DeliveryStatus status, boolean driverKnown) {
        List<DeliveryAction> actions = new ArrayList<>();
        if (status.isCancellable()) {
            actions.add(CANCEL);
        }
        if (driverKnown) {
            actions.add(CONTACT_DRIVER);
        }
        return List.copyOf(actions);
    }
}
