package com.logiflow.delivery.domain.model.enums;

import java.util.Arrays;

public enum ParcelCategory {
    DOCUMENTS,
    BOOKS,
    ELECTRONICS,
    CLOTHING,
    FOOD,
    OTHER;

    public static boolean isSupported(String code) {
        return Arrays.stream(values()).anyMatch(category -> category.name().equals(code));
    }
}
