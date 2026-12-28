package com.logiflow.delivery.infrastructure.persistence;

import com.logiflow.delivery.domain.repository.DeliveryReferenceGenerator;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

@Repository
public class JdbcDeliveryReferenceGenerator
        implements DeliveryReferenceGenerator {

    private static final String NEXT_VALUE =
            "SELECT DELIVERY_REFERENCE_SEQ.NEXTVAL FROM DUAL";

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);

    private final JdbcTemplate jdbcTemplate;

    public JdbcDeliveryReferenceGenerator(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public String nextReference(Instant createdAt) {

        Objects.requireNonNull(createdAt, "createdAt");

        Long number = jdbcTemplate.queryForObject(NEXT_VALUE, Long.class);

        return "LF-" + DATE.format(createdAt) + "-" + String.format("%04d", number);
    }
}
