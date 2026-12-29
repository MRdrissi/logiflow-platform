package com.logiflow.delivery.domain.service;

// Never log the text: it may contain a code.
public interface SmsSender {

    // Throws when the message was not accepted.
    void send(String phoneNumber, String text);
}
