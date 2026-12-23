CREATE TABLE persistence_validation (
    id NUMBER(19) NOT NULL,
    status VARCHAR2(30 CHAR) NOT NULL,
    created_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL,

    CONSTRAINT pk_persistence_validation PRIMARY KEY (id)
);