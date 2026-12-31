-- Existing rows get both values with a rebuild of the projection.
-- The driver of each step stays known after the end of the delivery.
ALTER TABLE DELIVERY_TIMELINE ADD DRIVER_ID VARCHAR2(36 CHAR);
CREATE INDEX IX_DELIVERY_TIMELINE_DRIVER ON DELIVERY_TIMELINE (DRIVER_ID, DELIVERY_ID);

-- Only the latest alert of a delivery in progress. The history keeps the earlier ones.
ALTER TABLE DELIVERY_READ_MODEL ADD CURRENT_ALERT VARCHAR2(20 CHAR);
ALTER TABLE DELIVERY_READ_MODEL ADD CONSTRAINT CK_DELIVERY_READ_ALERT CHECK (
    CURRENT_ALERT IS NULL
    OR (CURRENT_ALERT IN ('INTERRUPTED', 'ABSENCE', 'DELAYED')
        AND STATUS IN ('PICKING_UP', 'IN_TRANSIT'))
);
