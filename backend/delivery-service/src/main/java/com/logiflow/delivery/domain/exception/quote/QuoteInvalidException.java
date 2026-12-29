package com.logiflow.delivery.domain.exception.quote;

// The same message covers every cause, so another client's quote is never revealed.
public class QuoteInvalidException
        extends RuntimeException {

    public QuoteInvalidException() {
        super("The quote is unknown, expired or already used.");
    }
}
