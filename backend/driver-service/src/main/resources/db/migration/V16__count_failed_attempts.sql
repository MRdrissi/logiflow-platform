-- Attempts of the current operation: the pickup, then the drop-off. Both columns start
-- again at the collection.
ALTER TABLE MISSIONS ADD (
    FAILED_ATTEMPTS NUMBER(1) DEFAULT 0 NOT NULL,
    -- The driver may leave again from this time. Null after a failed attempt: no other
    -- attempt is planned and the operation has left the route.
    NEXT_ATTEMPT_AT TIMESTAMP(9) WITH TIME ZONE,
    CONSTRAINT CK_MISSIONS_ATTEMPTS CHECK (
        FAILED_ATTEMPTS BETWEEN 0 AND 2
        AND (NEXT_ATTEMPT_AT IS NULL OR FAILED_ATTEMPTS = 1)
    )
);

-- The number of a failed attempt and the time of the next one, when the step has them.
ALTER TABLE INCIDENT_STEPS ADD (
    ATTEMPT NUMBER(1),
    NEXT_ATTEMPT_AT TIMESTAMP(9) WITH TIME ZONE
);
