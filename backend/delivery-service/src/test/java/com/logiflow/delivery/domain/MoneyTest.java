package com.logiflow.delivery.domain;

import com.logiflow.delivery.domain.model.valueobjects.Money;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class MoneyTest {

    @Test
    void acceptsNonnegativeMadAmountsWithTwoDecimalsAtMost() {
        assertEquals(new BigDecimal("35.00"), Money.mad(new BigDecimal("35")).amount());
        assertEquals(new BigDecimal("0.00"), Money.mad(BigDecimal.ZERO).amount());
        assertEquals(new BigDecimal("12.50"), Money.mad(new BigDecimal("12.5")).amount());
        assertEquals("MAD", Money.mad(BigDecimal.ONE).currency());
    }

    @Test
    void normalizesEquivalentAmounts() {
        assertEquals(Money.mad(new BigDecimal("35")), Money.mad(new BigDecimal("35.000")));
        assertEquals(Money.mad(new BigDecimal("30")), Money.mad(new BigDecimal("3E+1")));
        assertEquals("30.00", Money.mad(new BigDecimal("3E+1")).amount().toPlainString());
    }

    @Test
    void rejectsInvalidAmounts() {
        assertThrows(IllegalArgumentException.class, () -> Money.mad(null));
        assertThrows(IllegalArgumentException.class, () -> Money.mad(new BigDecimal("-0.01")));
        assertThrows(IllegalArgumentException.class, () -> Money.mad(new BigDecimal("35.001")));
    }

    @Test
    void rejectsCurrenciesOtherThanMad() {
        assertThrows(IllegalArgumentException.class, () -> new Money(BigDecimal.TEN, "EUR"));
        assertThrows(IllegalArgumentException.class, () -> new Money(BigDecimal.TEN, "mad"));
        assertThrows(IllegalArgumentException.class, () -> new Money(BigDecimal.TEN, null));
    }
}
