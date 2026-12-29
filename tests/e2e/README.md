# End-to-End Test of the Assignment

Plays the scenario of EPIC-03 with the real services: Keycloak, API Gateway,
Delivery Service, Driver Service, Oracle TxEventQ and Mailpit. No browser is
needed.

| Step | Checks |
|---|---|
| Driver | Created by the administrator, invited, password chosen from the email |
| Shift | Account activated, shift started, then ended |
| Delivery | Quote, creation, repeated creation without effect |
| Assignment | `Scheduled`, contact for the client, mission, route, administrator view |
| Security | A client reads no mission, a driver reads no delivery |
| Acknowledgement | Recorded once, delivery still `Scheduled` |
| Cancellation | Accepted once, mission `CANCELLED`, stops removed, history |

```text
ALL TESTS PASSED: 25/25
```

## In the CI

The `End-to-end (assignment)` job starts a new platform on each push to `main`
and `epic/**`. `compose.e2e.yaml` gives it its own project, network and volumes, and
replaces openrouteservice with `routing_provider.py`. No repository secret is needed.

## On the local platform

Requires the running services, `LOGIFLOW_ASSIGNMENT_ENABLED=true`,
`OPENROUTESERVICE_API_KEY`, and the passwords of `client1` and `admin1` in `.env`.
Flutter can keep running.

```powershell
python -B .\tests\e2e\test_assignment_journey.py
```

If a password was changed in Keycloak, set `KEYCLOAK_TEST_ADMIN_PASSWORD` or
`KEYCLOAK_TEST_CLIENT_PASSWORD` in the terminal: it replaces the value of `.env`.

- The script uses a depot without any driver on shift or waiting delivery, and stops
  if there is none. Your own data is not changed.
- Each run adds a driver, with its Keycloak account, and a cancelled delivery. The API
  does not delete them.
- After a failure, the script cancels its delivery and ends the shift.

## Not covered

The Flutter and Next.js screens have their own tests. Restarts and duplicated messages
belong to SDA-173. The departure for the pickup belongs to EPIC-04.
