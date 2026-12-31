-- The delivery service has recorded the resumption. Until then, the receiver cannot leave
-- for the drop-off.
ALTER TABLE TRANSFERS ADD (
    RESUMED_AT TIMESTAMP(9) WITH TIME ZONE,
    CONSTRAINT CK_TRANSFERS_RESUMPTION CHECK (RESUMED_AT IS NULL OR RECEIVED_AT IS NOT NULL)
);
