package com.logiflow.api.integration;

import com.logiflow.api.persistence.PersistenceValidationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "eureka.client.enabled=false"
)
class OracleTransactionIT {

    @Autowired
    private PersistenceValidationRepository repository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void shouldCommitTransaction() {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        Long id = transaction.execute(status -> {

            long recordId = repository.insert("CREATED");

            assertEquals(
                    1,
                    repository.updateStatus(recordId, "COMMITTED")
            );

            return recordId;
        });

        try {
            assertEquals(
                    "COMMITTED",
                    repository.findStatusById(id)
            );
        } finally {
            deleteRecord(id);
        }
    }

    @Test
    void shouldRollbackTransaction() {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        Long id = transaction.execute(status -> {

            long recordId = repository.insert("CREATED");

            assertEquals(
                    1,
                    repository.updateStatus(recordId, "UPDATED")
            );

            status.setRollbackOnly();

            return recordId;
        });

        try {
            assertThrows(
                    EmptyResultDataAccessException.class,
                    () -> repository.findStatusById(id)
            );
        } finally {
            deleteRecord(id);
        }
    }

    private void deleteRecord(long id) {
        jdbcTemplate.update(
                "DELETE FROM persistence_validation WHERE id = ?",
                id
        );
    }
}