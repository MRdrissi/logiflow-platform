package com.logiflow.driver.domain.model;

import java.math.BigDecimal;

public record Depot(
        String code,
        String name,
        String city,
        BigDecimal latitude,
        BigDecimal longitude
) {
}
