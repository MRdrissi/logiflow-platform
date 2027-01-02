package com.logiflow.notification.domain.model;

// The SMS codes are not here: they never leave the Delivery Service.
public enum Channel {

    // Sent by a provider, which may fail.
    PUSH,
    // Read in the application: saving the notification delivers it.
    IN_APP
}
