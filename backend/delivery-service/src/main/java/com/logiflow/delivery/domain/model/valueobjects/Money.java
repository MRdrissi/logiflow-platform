package com.logiflow.delivery.domain.model.valueobjects;

import java.math.BigDecimal;
import java.math.RoundingMode;

public record Money(BigDecimal amount, String currency) {

    public static final String MAD = "MAD";

    private static final int SCALE = 2;

    public Money {

        if (!MAD.equals(currency)) {
            throw new IllegalArgumentException("Currency must be " + MAD);
        }

        if (amount == null || amount.signum() < 0) {
            throw new IllegalArgumentException("Amount must be nonnegative");
        }

        if (amount.stripTrailingZeros().scale() > SCALE) {
            throw new IllegalArgumentException(
                    "Amount must have at most " + SCALE + " decimal places"
            );
        }

        // Canonical form: 35, 35.0 and 35.00 become 35.00.
        amount = amount.setScale(SCALE, RoundingMode.UNNECESSARY);
    }

    public static Money mad(BigDecimal amount) {
        return new Money(amount, MAD);
    }
}
