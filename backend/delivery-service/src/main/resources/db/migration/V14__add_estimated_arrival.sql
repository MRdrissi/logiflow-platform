-- Expected arrival at the recipient, known when a delivery resumes with another driver.
ALTER TABLE DELIVERY_TIMELINE ADD ESTIMATED_ARRIVAL_AT TIMESTAMP(9) WITH TIME ZONE;
