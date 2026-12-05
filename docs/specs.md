# Project Specifications

This document defines the key architectural and technical
decisions that all contributors must follow.

## 1. Database Access Strategy

- Use Spring JDBC (`JdbcTemplate`) as the primary persistence mechanism.
- Prefer explicit SQL over ORM-generated queries.
- Maintain direct control over SQL execution and transactions
  to support Oracle SQL Performance Tuning (execution plans,
  indexes, hints and query optimization).
- Use Spring JDBC for Event Sourcing and CQRS projections.
- Use dedicated Oracle APIs for TxEventQ integration.
- Introduce Spring Data JPA only if justified by specific requirements
  and agreed upon by both contributors.

## 2. Database Schema Management

- Use Flyway for all application schema changes.
- Store versioned SQL migrations in `db/migration/`.
- Never modify an applied migration; create a new version instead.
- Coordinate migration versions between contributors.
- Avoid manual schema changes outside Flyway.
- Keep schema optimizations and indexes versioned.
- Reserve administrative scripts for database provisioning.
