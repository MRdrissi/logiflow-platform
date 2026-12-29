package com.logiflow.delivery.domain.exception.code;

// Thrown after the error is counted: the transaction must still commit.
public class CodeRefusedException extends RuntimeException {

    public enum Reason {
        WRONG,
        EXPIRED,
        BLOCKED,
        ALREADY_USED
    }

    private final Reason reason;

    public CodeRefusedException(Reason reason) {
        super("The code is refused: " + reason);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
