package com.logiflow.delivery.domain.exception.code;

public class CodeResendRefusedException extends RuntimeException {

    public enum Reason {
        TOO_SOON,
        LIMIT_REACHED,
        ALREADY_USED
    }

    private final Reason reason;

    public CodeResendRefusedException(Reason reason) {
        super("The code cannot be sent again: " + reason);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
