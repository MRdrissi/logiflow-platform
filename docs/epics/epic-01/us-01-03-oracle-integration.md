# US-01-03 — Oracle Database Integration

## 1. Objective

Integrate Oracle Database as the primary business database of LogiFlow, with persistent storage, secure JDBC connectivity, versioned schema migrations and transaction validation.

## 2. Infrastructure

| Component | Configuration |
|---|---|
| Database | Oracle AI Database 26ai Free |
| Docker image | `container-registry.oracle.com/database/free:23.26.3.0` |
| Docker service | `oracle-db` |
| Pluggable database | `FREEPDB1` |
| Application schema | `LOGIFLOW_APP` |
| Host port | `1521` |
| Docker network | `sda-net` |
| Persistent volume | `oracle-data` |
| Database access | Spring JDBC |
| Connection pool | HikariCP |
| Schema migrations | Flyway |

Oracle is dedicated to business data. Keycloak uses its own PostgreSQL database.

## 3. Database Initialization

Configure the following variables in the local `.env` file:

- `ORACLE_PORT`
- `ORACLE_ADMIN_PASSWORD`
- `ORACLE_APP_PASSWORD`

The application password must contain exactly 64 lowercase
hexadecimal characters.

Start Oracle and initialize the application schema:

```powershell
docker compose up -d --wait --wait-timeout 900 oracle-db
docker compose run --rm --no-deps oracle-init
```

The initialization script creates the application user,
assigns a 1 GiB tablespace quota and grants the required privileges:

- `CREATE SESSION`
- `CREATE TABLE`
- `CREATE SEQUENCE`

Schema provisioning is centralized in the `oracle-init`
one-shot container using `init-schemas.sh`.

The initialization is automatic during standard Docker Compose
startup, idempotent and preserves existing data and passwords.

## 4. JDBC Connectivity

Spring Boot uses Spring JDBC and HikariCP to access Oracle.

| Environment | JDBC URL |
|---|---|
| Local development | `jdbc:oracle:thin:@//localhost:1521/FREEPDB1` |
| Docker Compose | `jdbc:oracle:thin:@//oracle-db:1521/FREEPDB1` |

Docker Compose injects the application connection settings at runtime.

HikariCP configuration:

| Property | Value |
|---|---|
| Pool name | `LogiFlowPool` |
| Minimum idle connections | 1 |
| Maximum pool size | 5 |
| Connection timeout | 10 seconds |

Start the API:

```powershell
docker compose up -d --build --wait --wait-timeout 900 api
```

Verify application health:

```powershell
curl.exe -i http://localhost:6060/actuator/health
```

Expected status: `UP`.

## 5. Schema Migrations

Flyway manages application schema changes automatically at Spring Boot startup.

Migration directory:

`backend/api/src/main/resources/db/migration/`

| Version | Migration |
|---|---|
| V1 | `V1__create_validation_sequence.sql` |
| V2 | `V2__create_validation_table.sql` |

Applied migrations are tracked in `FLYWAY_SCHEMA_HISTORY`.

Existing migrations must never be modified after application. New schema changes must introduce new migration versions.

Flyway schema cleaning is disabled.

## 6. Persistence and Transactions

`PersistenceValidationRepository` uses `JdbcTemplate` and explicit parameterized SQL to validate:

- INSERT operations using an Oracle sequence.
- SELECT operations.
- UPDATE operations.
- Transaction commit and rollback.

The validation table is `PERSISTENCE_VALIDATION`.

Database access follows the architectural decisions defined in [Project Specifications](../../specs.md).

## 7. Automated Tests

Standard tests remain independent of Oracle and are executed during the Docker build.

Oracle integration tests are located in:

`backend/api/src/test/java/com/logiflow/api/integration/`

| Test class | Tests |
|---|---:|
| `OracleConnectionIT` | 3 |
| `PersistenceValidationIT` | 1 |
| `OracleTransactionIT` | 2 |
| **Total** | **6** |

Run the integration tests from the repository root:

```powershell
docker compose up -d --wait oracle-db

docker compose run --rm --no-deps oracle-init

$env:ORACLE_APP_PASSWORD = ((Get-Content .env |
    Where-Object { $_ -match '^ORACLE_APP_PASSWORD=' }) -replace '^ORACLE_APP_PASSWORD=', '')

cd backend/api

.\mvnw.cmd "-Dtest=*IT" test

Remove-Item Env:ORACLE_APP_PASSWORD

cd ../..
```

## 8. Validation Results

| Validation | Result |
|---|---|
| Oracle container and application schema | PASS |
| JDBC connectivity and HikariCP | PASS |
| Flyway versioned migrations | PASS |
| INSERT, SELECT and UPDATE | PASS |
| Transaction commit and rollback | PASS |
| Data persistence after Oracle restart | PASS |
| Database connection failure detection | PASS |
| Connection recovery without API restart | PASS |

## 9. Screenshots

All validation evidence is available in the [screenshots directory](../../screenshots/epic-01/us-01-03/).

Key evidence:

- [Oracle container health](../../screenshots/epic-01/us-01-03/01-oracle-container-healthy.png)
- [Schema initialization](../../screenshots/epic-01/us-01-03/04-oracle-schema-initialization.png)
- [JDBC integration tests](../../screenshots/epic-01/us-01-03/06-oracle-jdbc-integration-tests.png)
- [Flyway migration history](../../screenshots/epic-01/us-01-03/10-flyway-schema-history.png)
- [Persistence integration tests](../../screenshots/epic-01/us-01-03/15-persistence-integration-tests.png)
- [Transaction integration tests](../../screenshots/epic-01/us-01-03/16-oracle-transaction-integration-tests.png)
- [Connection failure](../../screenshots/epic-01/us-01-03/18-oracle-connection-failure.png)
- [Connection recovery](../../screenshots/epic-01/us-01-03/19-oracle-connection-recovery.png)
- [Persistence after restart](../../screenshots/epic-01/us-01-03/20-oracle-persistence-after-restart.png)

## 10. Conclusion

Oracle Database is integrated into the LogiFlow infrastructure, with reproducible schema initialization, secure runtime configuration, automated migrations, persistent storage and validated JDBC transaction management.
