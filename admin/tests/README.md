# LogiFlow Admin — Tests

## 1. Testing Framework

Use the native Node.js test runner (`node:test`)
and `node:assert/strict`.

No additional testing framework is required for
the current server-side unit tests.

## 2. Organization

- Store application-specific tests in `admin/tests/`.
- Organize tests by feature when necessary.
- Name test files using the `*.test.mjs` convention.
- Reserve the root `tests/` directory for cross-component
  and end-to-end tests.

## 3. Execution

From the `admin/` directory, run all unit tests:

```powershell
npm test
```

Run a specific test file:

```powershell
node --conditions=react-server --test tests/session-store.test.mjs
```

New test files are automatically discovered.

The `react-server` condition allows testing modules
that import `server-only`.

## 4. Testing Guidelines

- Keep unit tests independent and repeatable.
- Use synthetic data and mock external dependencies.
- Do not require running infrastructure for unit tests.
- Execute integration tests separately.
- Test successful, invalid and failure scenarios.
- Never use real credentials, tokens or secrets.

Follow the shared [Testing Conventions](../../docs/conventions/tests.md).