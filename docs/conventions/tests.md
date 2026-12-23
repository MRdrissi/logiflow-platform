# Testing Conventions

## Organization

- Keep component-specific tests within their respective modules.
- Store Java integration tests in the `integration` package under `src/test/java/`.
- Reserve the root `tests/` directory for cross-component, system and end-to-end tests.

## Naming

- Standard tests: `*Test.java` or `*Tests.java`.
- Integration tests: `*IT.java`.

## Execution

- Standard tests must not require external services or secrets.
- Integration tests may require running infrastructure.
- Execute integration tests separately from the standard Docker build.
- Add `@Tag("security")` to security integration tests that run without
  infrastructure: the CI pipeline executes only these integration tests.

## Test Data

- Keep tests independent and repeatable.
- Roll back or clean up temporary test data.
- Never commit credentials or sensitive test data.