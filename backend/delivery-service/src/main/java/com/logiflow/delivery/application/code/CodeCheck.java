package com.logiflow.delivery.application.code;

public record CodeCheck(Result result, int attemptsLeft) {

    public enum Result {
        ACCEPTED,
        WRONG,
        EXPIRED,
        // Three errors: only a new code can be used.
        BLOCKED,
        ALREADY_USED,
        NOT_SENT
    }

    public boolean accepted() {
        return result == Result.ACCEPTED;
    }
}
