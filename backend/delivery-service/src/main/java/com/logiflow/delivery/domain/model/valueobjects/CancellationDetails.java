package com.logiflow.delivery.domain.model.valueobjects;

import com.logiflow.delivery.domain.exception.validation.InvalidCancellationReasonException;
import com.logiflow.delivery.domain.model.enums.CancellationReason;

public record CancellationDetails(
        CancellationReason reason,
        String comment
) {

    public static final int MAX_COMMENT_LENGTH = 500;

    public CancellationDetails {

        if (reason == null) {
            throw new InvalidCancellationReasonException(
                    "Exactly one cancellation reason is required"
            );
        }

        if (comment != null) {
            comment = comment.strip();
        }

        if (comment != null && comment.length() > MAX_COMMENT_LENGTH) {
            throw new InvalidCancellationReasonException(
                    "Comment must not exceed " + MAX_COMMENT_LENGTH + " characters"
            );
        }

        boolean blank = comment == null || comment.isEmpty();

        if (reason == CancellationReason.OTHER && blank) {
            throw new InvalidCancellationReasonException(
                    "A comment is required for the OTHER reason"
            );
        }

        // An empty optional comment means no comment: "" and null are the same request.
        if (blank) {
            comment = null;
        }
    }
}
