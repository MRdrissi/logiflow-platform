# US-01-07 — Integration Validation & CI Pipeline

## 1. Objective

Validate the integration of EPIC-01 and run the essential builds and
tests automatically, for this epic and the following ones.

## 2. Pipeline

`.github/workflows/ci.yml` runs on each push to `main` and `epic/**`.
A new push cancels the previous run of the same branch.

| Job | Checks |
|---|---|
| Backend (one per service) | Build, standard tests and security integration tests |
| Admin | Lint, types, tests and production build |
| Mobile | Static analysis, tests and Web build |
| Compose | `compose.yaml` and `.env.example` consistency |
| End-to-end | [Four scripts](../../../tests/e2e/README.md) on the real services: assignment, pickup, drop-off and messaging |

No repository secret is required.

## 3. Test Selection

| Tests | Pipeline | Local |
|---|---|---|
| `*Test.java`, `*Tests.java` | Yes | Yes |
| `*IT.java` tagged `@Tag("security")` | Yes | Yes |
| Other `*IT.java` (Oracle) | No | Yes |
| Next.js tests | Yes | Yes |
| Flutter unit and widget tests | Yes | Yes |
| Flutter integration tests (Keycloak) | Skipped | Yes |
| `tests/oidc/` (browser login) | No | Yes |

The security tests cover JWT validation, Keycloak role mapping and the
refusals between CLIENT, DRIVER and ADMIN.

## 4. Extending the Pipeline

- **New backend service:** every `backend/*/pom.xml` is detected
  automatically. The service must include the Maven Wrapper.
- **New security integration test:** add `@Tag("security")` if it runs
  without infrastructure.
- **Flutter upgrade:** change the version and checksum in
  `mobile/Dockerfile`, which the pipeline reads.
- **New required variable:** add it to `.env.example`.

## 5. Validation

| Scenario | Result |
|---|---|
| 8 containers healthy | PASS |
| Oracle and Keycloak data kept after a restart | PASS |
| Requests without a token rejected with HTTP 401 | PASS |
| CI pipeline, all jobs | PASS ([evidence](../../screenshots/epic-01/us-01-07/01-ci-pipeline.png)) |

The CLIENT, DRIVER and ADMIN journeys were validated in
[US-01-04](us-01-04-api-gateway-security.md),
[US-01-05](us-01-05-flutter-authentication.md) and
[US-01-06](us-01-06-nextjs-admin-authentication.md).

## 6. Limitations

- Oracle integration tests are not executed by the pipeline.
- Pushes made by the epic synchronization workflow do not start the
  pipeline. It runs on the next developer push to the target branch.
- The synchronization workflow does not wait for the pipeline result.
