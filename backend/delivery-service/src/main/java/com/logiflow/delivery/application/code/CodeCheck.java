package com.logiflow.delivery.application.code;

import com.logiflow.delivery.domain.exception.code.CodeRefusedException;
import com.logiflow.delivery.domain.exception.code.CodeRefusedException.Reason;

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

    // For the commands that need a code. Their transaction must still commit.
    public void requireAccepted() {
        switch (result) {
            case ACCEPTED -> { }
            // The third error blocks the code at once.
            case WRONG -> throw new CodeRefusedException(
                    attemptsLeft == 0 ? Reason.BLOCKED : Reason.WRONG);
            case EXPIRED -> throw new CodeRefusedException(Reason.EXPIRED);
            case BLOCKED -> throw new CodeRefusedException(Reason.BLOCKED);
            case ALREADY_USED -> throw new CodeRefusedException(Reason.ALREADY_USED);
            case NOT_SENT -> throw new IllegalStateException("An arrival always sends a code");
        }
    }
}
