-- Departure and arrival at the drop-off. The driver asks for the departure, then the
-- delivery service records both steps.
ALTER TABLE MISSIONS ADD (
    DROP_OFF_REQUESTED_AT TIMESTAMP(9) WITH TIME ZONE,
    DROP_OFF_STARTED_AT TIMESTAMP(9) WITH TIME ZONE,
    DROP_OFF_REACHED_AT TIMESTAMP(9) WITH TIME ZONE
);
