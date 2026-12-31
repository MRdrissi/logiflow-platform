-- Both confirmations of a transfer. The parcel changes hands with the second one.
-- Another receiver needs a new confirmation of the driver who holds the parcel.
ALTER TABLE TRANSFERS ADD (
    HANDED_OVER_AT TIMESTAMP(9) WITH TIME ZONE,
    RECEIVED_AT TIMESTAMP(9) WITH TIME ZONE,
    CONSTRAINT CK_TRANSFERS_CONFIRMATIONS CHECK (
        (HANDED_OVER_AT IS NULL OR TO_MISSION_ID IS NOT NULL)
        AND (RECEIVED_AT IS NULL OR HANDED_OVER_AT IS NOT NULL)
    )
);
