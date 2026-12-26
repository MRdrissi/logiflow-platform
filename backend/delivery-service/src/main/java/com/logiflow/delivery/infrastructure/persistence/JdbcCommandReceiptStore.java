package com.logiflow.delivery.infrastructure.persistence;

import com.logiflow.delivery.application.idempotency.receipt.CommandReceipt;
import com.logiflow.delivery.application.idempotency.receipt.CommandReceiptStore;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcCommandReceiptStore
        implements CommandReceiptStore {

    private static final String INSERT_RECEIPT = """
            INSERT INTO DELIVERY_COMMAND_RECEIPTS (
                ACTOR_ID,
                COMMAND_ID,
                COMMAND_TYPE,
                REQUEST_HASH,
                DELIVERY_ID,
                RESULT_VERSION
            )
            VALUES (?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT_RECEIPT = """
            SELECT
                ACTOR_ID,
                COMMAND_ID,
                COMMAND_TYPE,
                REQUEST_HASH,
                DELIVERY_ID,
                RESULT_VERSION
            FROM DELIVERY_COMMAND_RECEIPTS
            WHERE ACTOR_ID = ?
              AND COMMAND_ID = ?
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcCommandReceiptStore(
            JdbcTemplate jdbcTemplate
    ) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean tryReserve(CommandReceipt receipt) {

        try {

            jdbcTemplate.update(
                    INSERT_RECEIPT,
                    receipt.actorId(),
                    receipt.commandId().toString(),
                    receipt.commandType(),
                    receipt.requestHash(),
                    receipt.deliveryId().toString(),
                    receipt.resultVersion()
            );

            return true;

        } catch (DuplicateKeyException exception) {

            return false;
        }
    }

    @Override
    public Optional<CommandReceipt> find(
            String actorId,
            UUID commandId
    ) {

        return jdbcTemplate.query(
                SELECT_RECEIPT,
                (rs, rowNumber) -> new CommandReceipt(
                        rs.getString("ACTOR_ID"),

                        UUID.fromString(
                                rs.getString("COMMAND_ID")
                        ),

                        rs.getString("COMMAND_TYPE"),
                        rs.getString("REQUEST_HASH"),

                        UUID.fromString(
                                rs.getString("DELIVERY_ID")
                        ),

                        rs.getInt("RESULT_VERSION")
                ),
                actorId,
                commandId.toString()
        ).stream().findFirst();
    }
}