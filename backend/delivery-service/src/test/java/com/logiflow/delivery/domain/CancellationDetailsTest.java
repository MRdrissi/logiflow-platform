package com.logiflow.delivery.domain;

import com.logiflow.delivery.domain.exception.InvalidCancellationReasonException;
import com.logiflow.delivery.domain.model.enums.CancellationReason;
import com.logiflow.delivery.domain.model.valueobjects.CancellationDetails;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.*;

class CancellationDetailsTest {

    @Test
    void supportsTheFiveReasonsOfCli07() {
        assertArrayEquals(new String[] {
                "NO_LONGER_NEEDED", "INCORRECT_INFORMATION", "CHANGE_OF_PLANS",
                "TIMING_NO_LONGER_WORKS", "OTHER"
        }, java.util.Arrays.stream(CancellationReason.values()).map(Enum::name).toArray());
    }

    @Test
    void requiresExactlyOneReason() {
        assertThrows(InvalidCancellationReasonException.class,
                () -> new CancellationDetails(null, "Comment"));
        assertThrows(IllegalArgumentException.class, () -> CancellationReason.valueOf("UNKNOWN"));
    }

    @ParameterizedTest
    @EnumSource(value = CancellationReason.class, names = "OTHER", mode = EnumSource.Mode.EXCLUDE)
    void makesCommentOptionalForListedReasons(CancellationReason reason) {
        assertNull(new CancellationDetails(reason, null).comment());
        assertNull(new CancellationDetails(reason, "   ").comment());
        assertEquals("Precise", new CancellationDetails(reason, "Precise").comment());
    }

    @Test
    void requiresNonblankCommentForOther() {
        assertThrows(InvalidCancellationReasonException.class,
                () -> new CancellationDetails(CancellationReason.OTHER, null));
        assertThrows(InvalidCancellationReasonException.class,
                () -> new CancellationDetails(CancellationReason.OTHER, " \t "));
        assertEquals("The recipient is unavailable.", new CancellationDetails(
                CancellationReason.OTHER, "The recipient is unavailable.").comment());
    }

    @Test
    void limitsCommentTo500Characters() {
        String max = "a".repeat(500);
        assertEquals(max, new CancellationDetails(CancellationReason.OTHER, max).comment());
        assertThrows(InvalidCancellationReasonException.class,
                () -> new CancellationDetails(CancellationReason.OTHER, max + "a"));
        assertThrows(InvalidCancellationReasonException.class,
                () -> new CancellationDetails(CancellationReason.CHANGE_OF_PLANS, max + "a"));
    }

    @Test
    void stripsSurroundingWhitespaceAndKeepsInnerText() {
        assertEquals("Leading and  inner  spaces", new CancellationDetails(
                CancellationReason.OTHER, " \t Leading and  inner  spaces \n").comment());
    }

    @Test
    void limitsStrippedCommentTo500Characters() {
        String max = "a".repeat(500);
        assertEquals(max, new CancellationDetails(
                CancellationReason.OTHER, "  " + max + "  ").comment());
    }
}
