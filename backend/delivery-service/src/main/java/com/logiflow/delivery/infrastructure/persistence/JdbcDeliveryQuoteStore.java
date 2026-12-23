package com.logiflow.delivery.infrastructure.persistence;

import com.logiflow.delivery.domain.model.entities.DeliveryQuote;
import com.logiflow.delivery.domain.model.valueobjects.Money;
import com.logiflow.delivery.domain.repository.DeliveryQuoteStore;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcDeliveryQuoteStore
        implements DeliveryQuoteStore {

    private static final String INSERT_QUOTE = """
            INSERT INTO DELIVERY_QUOTES (
                QUOTE_ID,
                CLIENT_ID,
                ORDER_HASH,
                DISTANCE_KM,
                DURATION_MINUTES,
                PRICE_MAD,
                CREATED_AT
            )
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT_FOR_UPDATE = """
            SELECT
                QUOTE_ID,
                CLIENT_ID,
                ORDER_HASH,
                DISTANCE_KM,
                DURATION_MINUTES,
                PRICE_MAD,
                CREATED_AT,
                DELIVERY_ID
            FROM DELIVERY_QUOTES
            WHERE QUOTE_ID = ?
            FOR UPDATE
            """;

    private static final String MARK_USED = """
            UPDATE DELIVERY_QUOTES
            SET DELIVERY_ID = ?
            WHERE QUOTE_ID = ?
              AND DELIVERY_ID IS NULL
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcDeliveryQuoteStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void save(DeliveryQuote quote) {
        jdbcTemplate.update(INSERT_QUOTE, statement -> {
            statement.setString(1, quote.id().toString());
            statement.setString(2, quote.clientId());
            statement.setString(3, quote.orderHash());
            statement.setBigDecimal(4, quote.distanceKm());
            statement.setInt(5, quote.durationMinutes());
            statement.setBigDecimal(6, quote.price().amount());
            statement.setObject(7, quote.createdAt().atOffset(ZoneOffset.UTC),
                    Types.TIMESTAMP_WITH_TIMEZONE);
        });
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<DeliveryQuote> findForUpdate(UUID quoteId) {
        return jdbcTemplate.query(
                SELECT_FOR_UPDATE,
                (resultSet, rowNumber) -> mapQuote(resultSet),
                quoteId.toString()
        ).stream().findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void markUsed(UUID quoteId, UUID deliveryId) {
        int updated = jdbcTemplate.update(
                MARK_USED, deliveryId.toString(), quoteId.toString());

        if (updated != 1) {
            throw new IllegalStateException("Quote is not available: " + quoteId);
        }
    }

    private static DeliveryQuote mapQuote(ResultSet resultSet) throws SQLException {
        String deliveryId = resultSet.getString("DELIVERY_ID");

        return new DeliveryQuote(
                UUID.fromString(resultSet.getString("QUOTE_ID")),
                resultSet.getString("CLIENT_ID"),
                resultSet.getString("ORDER_HASH"),
                resultSet.getBigDecimal("DISTANCE_KM"),
                resultSet.getInt("DURATION_MINUTES"),
                Money.mad(resultSet.getBigDecimal("PRICE_MAD")),
                resultSet.getObject("CREATED_AT", OffsetDateTime.class).toInstant(),
                deliveryId == null ? null : UUID.fromString(deliveryId)
        );
    }
}
