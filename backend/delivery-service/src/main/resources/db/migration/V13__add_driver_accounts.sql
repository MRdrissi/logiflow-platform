-- Subject of the driver's token, to recognize the driver who calls the pickup routes.
-- Null until the next event of the driver.
ALTER TABLE DRIVER_CONTACTS ADD ACCOUNT_ID VARCHAR2(255 CHAR);
CREATE INDEX IX_DRIVER_CONTACTS_ACCOUNT ON DRIVER_CONTACTS (ACCOUNT_ID);
