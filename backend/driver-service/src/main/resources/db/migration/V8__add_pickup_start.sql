-- Time the driver left for the pickup, once the delivery service has accepted it.
-- From then on, no stop is planned before this pickup.
ALTER TABLE MISSIONS ADD PICKUP_STARTED_AT TIMESTAMP(9) WITH TIME ZONE;
