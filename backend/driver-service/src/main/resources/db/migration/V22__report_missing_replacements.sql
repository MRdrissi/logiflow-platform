-- Set when the first search after a breakdown finds no driver, so that it is published once.
ALTER TABLE ASSIGNMENT_REQUESTS ADD NO_REPLACEMENT_AT TIMESTAMP(9) WITH TIME ZONE;
