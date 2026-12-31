# US-03-02 — Driver Service and Profiles

## 1. Objective

Let administrators create, find and edit drivers and their vehicles, so that deliveries can later be assigned. Each driver receives an invitation, chooses their own password and opens only their own profile.

## 2. Architecture

```text
Next.js BFF / Flutter → API Gateway → driver-service (6066)
                                        ├── Oracle LOGIFLOW_DRIVER   profiles, depots
                                        ├── DRIVER_EVENTS_Q          driver events
                                        └── Keycloak Admin API       accounts → invitation email
```

- Spring Boot, Spring JDBC and Flyway, like `delivery-service`.
- Eureka publishes the route `/api/drivers/**`.
- Profiles are relational rows with a version number. They are not event-sourced.
- `driver-service` calls Keycloak with its own service account, limited to `manage-users`.

## 3. Data

Migration `V2__create_depots_and_drivers.sql` creates two tables.

| Table | Content |
|---|---|
| `DEPOTS` | Rabat, Salé and Temara. Fixed list, read-only in the API. |
| `DRIVERS` | Identity, depot, vehicle, account status, availability and version |

Unique constraints protect the email, the registration number and the Keycloak account. Every vehicle is a `CAR` limited to 500 kg and 3 m³: this capacity is fixed in the code and is not stored.

## 4. API

Base path `/api/drivers`. Fields, rules and errors are in the [Driver Service Contract v1](../../contracts/driver-service/v1.md).

| Method and path | Role | Use |
|---|---|---|
| `GET /depots` | ADMIN | Depots for the forms |
| `POST /` | ADMIN | Create a driver and send the invitation |
| `GET /` | ADMIN | Search, filters and pagination |
| `GET /{id}` | ADMIN | Details |
| `PUT /{id}` | ADMIN | Edit the profile, depot and vehicle |
| `POST /{id}/invitation` | ADMIN | Send the invitation again |
| `GET /me` | DRIVER | Own profile, found from the token only |

## 5. Account and Invitation

| Status | Meaning |
|---|---|
| `PENDING` | Profile saved, invitation not sent yet |
| `SENT` | Account created with the `DRIVER` role, invitation sent |
| `ACTIVE` | The driver has opened the application at least once |
| `SUSPENDED` | Reserved for EPIC-08 |

1. The profile is saved in Oracle before Keycloak is called.
2. Keycloak creates the account, then sends a link valid for 72 hours.
3. The driver chooses a password. No password goes through `driver-service`.
4. The first call to `/me` changes the status to `ACTIVE`.

| Failure | Result |
|---|---|
| Keycloak or email unavailable | The driver stays `PENDING`. The administrator sends the invitation again. |
| Email already used in Keycloak | `409`, and the profile is removed |

## 6. Update

One Oracle transaction locks the driver, checks the version, saves the profile and publishes the event. Keycloak is called last, only if the name or email changes: if it refuses, everything is rolled back.

| Case | Result |
|---|---|
| Two administrators save the same version | The first succeeds, the second receives `VERSION_CONFLICT` |
| Driver `BUSY` | `DRIVER_BUSY`: nothing can be edited during a route |
| New email before the first access | Status back to `PENDING`, then a new invitation to the new address |

## 7. Published Events

| Event | Published when |
|---|---|
| `DriverCreated` | The driver gets a Keycloak account for the first time |
| `DriverUpdated` | The profile of a driver with an account is saved |

Both carry the complete published state of the driver, without the email. [US-03-03](us-03-03-driver-availability.md) adds `DriverAvailabilityChanged`. The format is in the [Messaging Contract v1](../../contracts/messaging/v1.md#4-driver-events), and the queue in [US-03-01](us-03-01-txeventq-messaging.md).

## 8. Operation

### Configuration

| Variable in `.env` | Use |
|---|---|
| `ORACLE_DRIVER_PASSWORD` | Oracle schema of the service |
| `DRIVER_SERVICE_CLIENT_SECRET` | Keycloak service account, at least 32 characters |
| `MAILPIT_PORT` | Local mailbox, 8025 by default |

Generate the Keycloak secret once per computer:

```powershell
$b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); Add-Content .env "`nDRIVER_SERVICE_CLIENT_SECRET=$(-join ($b | ForEach-Object { $_.ToString('x2') }))"
```

### Start

```powershell
docker compose up -d --build --wait driver-service
```

`keycloak-init` configures the service account and the mail server. Emails never leave the computer: they are displayed in [Mailpit](http://localhost:8025).

### Common problems

| Symptom | Cause and action |
|---|---|
| Compose requires `DRIVER_SERVICE_CLIENT_SECRET` | Add it to `.env` |
| Drivers stay `PENDING` | Search the service logs for `Driver saved without invitation` or `Driver updated without invitation` |
| `Keycloak refused the request: HTTP 401` | Since version 26.8.2, Keycloak requires the `kc-admin-api` scope. Run `docker compose up -d --force-recreate keycloak-init`. |
| `404` without an error code from the Gateway | Eureka or the service has just restarted. Wait until the Gateway refreshes its routes. |
| `/me` returns `DRIVER_NOT_FOUND` | The account has no driver profile. This is normal for `driver1`, which exists in Keycloak only. |

## 9. Automated Tests

| Scope | Tests | Runs in CI |
|---|---:|---|
| Unit and API, with a simulated Keycloak | 101 | Yes |
| Security (`DriverSecurityIT`) | 21 | Yes |
| Oracle | 22 | No |

| Oracle test class | Scope | Tests |
|---|---|---:|
| `OracleConnectionIT` | Schema and migrations | 7 |
| `JdbcDriverStoreIT` | Storage and unique constraints | 5 |
| `DriverSearchIT` | Search, filters, totals and activation | 5 |
| `DriverPublicationIT` | Events, rollback and simultaneous updates | 5 |

The CI pipeline has no Oracle database. Run these tests before pushing a change, from the repository root:

```powershell
foreach ($name in 'ORACLE_DELIVERY_PASSWORD', 'ORACLE_DRIVER_PASSWORD') { Set-Item "Env:$name" ((Get-Content .env | Where-Object { $_ -match "^$name=" }) -replace "^$name=", '') }

.\backend\driver-service\mvnw.cmd -f .\backend\driver-service\pom.xml test "-Dtest=OracleConnectionIT,JdbcDriverStoreIT,DriverSearchIT,DriverPublicationIT"

Remove-Item Env:ORACLE_DELIVERY_PASSWORD, Env:ORACLE_DRIVER_PASSWORD
```

Three scripts check the running platform through the Gateway, with the real Keycloak and Mailpit. They are described in [tests/driver](../../../tests/driver/README.md).

## 10. Validation Results

| Validation | Result |
|---|---|
| Roles through the Gateway | PASS |
| Driver created and invited, password chosen by the driver | PASS |
| Email already used refused, in Oracle and in Keycloak | PASS |
| One message per saved change, none after a rollback | PASS |
| Search, filters and totals | PASS |
| Account activated at the first access | PASS |
| Driver limited to their own profile | PASS |
| Only one of two simultaneous updates accepted | PASS |

## 11. Screenshots

All validation evidence is available in the [screenshots directory](../../screenshots/epic-03/us-03-02/).

- [Service tests](../../screenshots/epic-03/us-03-02/01-driver-service-tests.png)
- [Roles through the Gateway](../../screenshots/epic-03/us-03-02/02-driver-roles-gateway.png)
- [Creation tests](../../screenshots/epic-03/us-03-02/03-driver-creation-tests.png)
- [Invitation email](../../screenshots/epic-03/us-03-02/04-driver-invitation-email.png)
- [Publication tests](../../screenshots/epic-03/us-03-02/05-driver-publication-tests.png)
- [Own profile](../../screenshots/epic-03/us-03-02/06-driver-own-profile.png)

## 12. Limitations

- `delivery-service` consumes the driver events only when `LOGIFLOW_ASSIGNMENT_ENABLED=true`. It keeps the contact and the vehicle model.
- No driver is `BUSY` until EPIC-04 starts the routes. The transitions are described in [US-03-03](us-03-03-driver-availability.md).
- Activity and load are filled only for an administrator, since EPIC-04: see the [contract](../../contracts/driver-service/v1.md#activity).
- The invitation uses the default English text of Keycloak.
- Mailpit is for local development only. A real mail server is required before deployment.
- If Oracle fails just after Keycloak accepted an update, the name or email differs between both. Saving the driver again corrects it.
- The test scripts leave their drivers in Oracle and Keycloak.

## 13. Conclusion

Administrators can manage drivers from creation to the first access, and each driver opens only their own profile. Profile changes are published in the transaction that saves them. US-03-03 can now add shifts and availability.
