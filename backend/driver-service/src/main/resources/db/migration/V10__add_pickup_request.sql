-- Time the driver asked to leave for the pickup. The delivery service answers with
-- its departure, or with the cancellation that was saved first.
ALTER TABLE MISSIONS ADD PICKUP_REQUESTED_AT TIMESTAMP(9) WITH TIME ZONE;
