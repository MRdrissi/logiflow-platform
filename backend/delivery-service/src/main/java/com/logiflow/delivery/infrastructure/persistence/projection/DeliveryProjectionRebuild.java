package com.logiflow.delivery.infrastructure.persistence.projection;

import com.logiflow.delivery.infrastructure.persistence.event.EventSchemaCompatibilityCheck;
import com.logiflow.delivery.infrastructure.persistence.event.JdbcDeliveryEventStore;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class DeliveryProjectionRebuild implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final JdbcDeliveryEventStore store;
    private final EventSchemaCompatibilityCheck schemas;
    private final boolean requested;

    public DeliveryProjectionRebuild(JdbcTemplate jdbc, JdbcDeliveryEventStore store,
            EventSchemaCompatibilityCheck schemas,
            @Value("${delivery.projection.rebuild:false}") boolean requested) {
        this.jdbc = jdbc;
        this.store = store;
        this.schemas = schemas;
        this.requested = requested;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        // An empty V6 table on an existing installation needs its initial backfill.
        if (requested || Integer.valueOf(1).equals(jdbc.queryForObject("""
                SELECT CASE WHEN EXISTS (SELECT 1 FROM DELIVERY_EVENTS)
                    AND NOT EXISTS (SELECT 1 FROM DELIVERY_READ_MODEL)
                    THEN 1 ELSE 0 END FROM DUAL
                """, Integer.class))) {
            rebuild();
        }
    }

    @Transactional
    public void rebuild() {
        jdbc.execute("LOCK TABLE DELIVERY_EVENTS IN SHARE MODE NOWAIT");
        jdbc.execute("LOCK TABLE DELIVERY_READ_MODEL IN EXCLUSIVE MODE NOWAIT");
        schemas.verify();
        // DELETE is transactional on Oracle. TRUNCATE would commit the old state.
        jdbc.update("DELETE FROM DELIVERY_READ_MODEL");
        store.replayIntoProjection();
        LoggerFactory.getLogger(getClass()).info("Replayed delivery projections");
    }
}
