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

## 3. Service Discovery and API Routing Strategy

- Use Netflix Eureka as the central service registry.
- Use Spring Cloud Gateway as the public API entry point.
- Use Spring Cloud LoadBalancer for dynamic instance selection.
- Generate routes automatically using the Discovery Locator.
- Avoid explicit service routes and hardcoded service addresses in the API Gateway.
- Use Eureka instance metadata to define service exposure:
  - `gateway-public`: indicates whether a service can be exposed through the Gateway.
  - `gateway-path`: defines the public API path pattern.
- Expose business endpoints under `/api/**` without including technical service names in public URLs.
- Preserve the original request path when forwarding requests to microservices.
- Prevent route conflicts between services.
- Keep routing metadata consistent across all instances of the same service.
- Do not expose infrastructure services, internal endpoints or Actuator endpoints through automatic routing.
- Enforce authentication and authorization independently of routing metadata.
