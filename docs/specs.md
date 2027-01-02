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

## 4. CORS and Frontend API Access Strategy

- Centralize CORS configuration in the API Gateway.
- Process CORS requests before authentication and authorization.
- Use an explicit, environment-configurable origin allowlist.
- Restrict CORS to public API paths under `/api/**`.
- Allow Flutter Web origins for cross-origin API requests.
- Use direct Bearer token authentication for Flutter Mobile and Flutter Web.
- Use the Backend For Frontend (BFF) pattern for Next.js.
- Route all Next.js business API requests through its server-side BFF.
- Never call the API Gateway directly from the Next.js browser client.
- Keep Next.js access and refresh tokens on the server side.
- Use secure HttpOnly session cookies for Next.js browser sessions.
- Do not allow cross-origin cookies or wildcard origins in the API Gateway.
- Avoid duplicate CORS configurations in downstream services.
- Validate CORS behavior on authenticated and unauthorized responses.

### Next.js BFF Session Strategy

- Use stateful server-side sessions.
- Store OIDC tokens exclusively on the server.
- Send only opaque session identifiers to the browser.
- Use HttpOnly session cookies with appropriate
  Secure and SameSite attributes.
- Keep session storage separate from business persistence.
- Use an in-memory session store for single-instance
  deployments.
- Require shared session storage before horizontal scaling.
- Enforce session expiration and administrator authorization
  independently.
- Never cache or expose server-side session tokens.

## 5. Identity Management and Authentication UI Strategy

- Use Keycloak as the centralized Identity and Access
  Management (IAM) service.
- Develop custom authentication interfaces consistent
  with the LogiFlow design system.
- Implement application-level authentication screens
  in Flutter and Next.js.
- Develop and maintain custom Keycloak login themes
  matching the visual identity of both applications.
- Delegate credential validation, identity management,
  authentication sessions and token issuance to Keycloak.
- Use OpenID Connect Authorization Code Flow with PKCE S256.
- Use the system browser for native mobile authentication.
- Use browser redirects for web authentication.
- Never collect or store user passwords within Flutter,
  Next.js or business microservices.
- Keep Direct Access Grants and Implicit Flow disabled.
- Version custom Keycloak themes under infra/keycloak/themes/.
- Preserve support for MFA, password recovery and future
  authentication extensions.
- Require HTTPS outside isolated local development environments.

## 6. Flutter Cross-Platform Development Strategy

- Maintain a single Flutter codebase for Android, iOS
  and Web.
- Keep Android and iOS as the primary deployment targets.
- Use Flutter Web as the primary development and
  functional testing environment.
- Perform current manual and visual validations using
  Microsoft Edge, without requiring mobile emulators
  or physical devices.
- Share UI components, business logic, state management,
  networking and authentication logic across platforms.
- Use cross-platform dependencies whenever possible.
- Isolate platform-specific implementations only when
  technically required.
- Select platform-specific OIDC clients, redirect URIs
  and token storage mechanisms automatically.
- Externalize environment-specific configuration using
  Dart compile-time variables.
- Use real backend services and real authentication
  flows during integration testing.
- Avoid development-only implementations that must
  be replaced before deployment.
- Perform native compilation and device-specific
  validation before the final mobile release.
- Do not consider successful web tests sufficient
  evidence of native mobile compatibility.

## 7. Infrastructure Initialization Strategy

- Automate infrastructure initialization through Docker Compose.
- Use dedicated one-shot containers for initialization
  and configuration synchronization.
- Execute initialization only after dependent services
  become healthy.
- Integrate initialization services into the standard
  infrastructure startup workflow.
- Ensure initialization scripts are idempotent.
- Preserve existing data, credentials and persistent volumes.
- Version infrastructure configuration and synchronization
  scripts in Git.
- Avoid undocumented manual configuration changes.
- Verify successful initialization before using dependent
  applications.

## 8. Shared Design System

- Maintain a consistent visual identity across Flutter,
  Next.js and Keycloak.
- Use Inter as the shared application typeface.
- Use Lucide as the shared icon library.
- Use lucide-react for Next.js.
- Use lucide_icons_flutter for Flutter.
- Centralize visual decisions and component conventions.
- Maintain visual parity between equivalent components.
- Follow the shared [Design System](design.md).

## 9. Geographic Coordinates Strategy

- Require the client to select the pickup and destination
  locations on a map, with manual marker adjustment.
- Keep the street and city as descriptive text. Never derive
  coordinates from them: automatic geocoding does not locate
  Moroccan streets reliably.
- Reject a quote when the coordinates of either address
  are missing.
- Use openrouteservice only to calculate the road distance
  and duration between the selected locations, and the
  itinerary of a driver during the tour.
- Require valid geographic coordinates for delivery
  confirmation, creation, courier assignment and route
  optimization.
- Use the WGS84 geographic coordinate system.
- Persist both selected locations at creation and reuse them during replay.

## 10. Mock Data Strategy

- Store mock data in a `mock/` directory within the component
  that uses it, such as `admin/mock/`.
- Use mock data for local development and visual validation only.
- Use synthetic data only and follow the service contracts exactly.
- Serve mock data in place of the API Gateway, by overriding
  `API_GATEWAY_URL` for the current terminal only.
- Never import mock data or add mock-specific conditions in
  application code.
- Keep authentication and ADMIN authorization unchanged with mock data.
- Never insert mock data into Keycloak or Oracle.
- Do not consider a validation with mock data sufficient evidence
  of integration with the real services.

## 11. Backend Package Organization Strategy

- Apply these rules to the main and test code of every backend service.
- Keep at most three Java files directly in a package.
- Split a larger package into sub-packages named after their
  responsibility, for example `messaging.publisher` and
  `messaging.consumer`.
- Accept a sub-package with a single file.
- Keep a sealed interface and its permitted types in the same package.
- Make a type or method public only when another package needs it.
- Mirror the main package structure in unit tests.
- Keep integration tests under the `integration` package.
