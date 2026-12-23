package com.logiflow.delivery.domain.exception;

public class QuoteMismatchException
        extends RuntimeException {

    public QuoteMismatchException() {
        super("The order or its price no longer matches the quote.");
    }
}
