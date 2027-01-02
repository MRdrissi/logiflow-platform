-- Latest position of each driver, received from the tracking service. The meeting point of a
-- breakdown comes from it. Deleted after 24 hours, like the positions of the tours.
CREATE TABLE DRIVER_POSITIONS (
    DRIVER_ID VARCHAR2(36 CHAR) PRIMARY KEY,
    LATITUDE NUMBER(9, 6) NOT NULL,
    LONGITUDE NUMBER(9, 6) NOT NULL,
    MEASURED_AT TIMESTAMP(9) WITH TIME ZONE NOT NULL
);
