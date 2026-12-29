-- Time of the arrival at the pickup, recorded by the delivery service.
ALTER TABLE MISSIONS ADD PICKUP_REACHED_AT TIMESTAMP(9) WITH TIME ZONE;
