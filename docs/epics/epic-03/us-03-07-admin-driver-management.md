# US-03-07 — Admin Driver Management

## 1. Objective

Let an administrator search, create, consult and edit the drivers
(ADM-04-B, ADM-04-D, ADM-04-E and ADM-04-G).

The [Driver Service Contract v1](../../contracts/driver-service/v1.md)
defines the API. The page follows the design of the
[delivery supervision](../epic-02/us-02-05-admin-delivery-management.md).

## 2. Page

Everything is on `/dashboard/drivers`.

| Area | Behavior |
|---|---|
| Search | Name, email, phone or license plate |
| Advanced filters | Account status and availability |
| Table | Sorted by last name, 6, 12 or 18 rows |
| `Add` | Creation form; the driver receives an invitation by email |
| Pencil, `Edit driver` | Same form with the current values |
| Activity | Route in progress, `Interrupted` after a breakdown, or `No activity` |
| Eye | Side panel: contact, depot, vehicle, capacity, current route, load and shift |
| `Resend invitation` | In the panel, until the driver first opens the application |

The URL holds the criteria. `driver` opens the details and `edit` opens
the form: neither is sent as a filter.

### Rules

- The administrator never enters or sees a password.
- `Save changes` is disabled until a value changes. `Cancel` and the cross
  save nothing.
- A `BUSY` driver cannot be edited.
- If the driver changed in the meantime, the update is refused. `Reload`
  shows the current data in the form.
- A success message disappears after 3 seconds. A problem, such as an
  invitation that was not sent, stays visible until it is closed.

## 3. BFF Calls

Reads run in the page, and changes in Server Actions. Both run on the
Next.js server, which adds the token: the browser never receives it.

| Function | Gateway request |
|---|---|
| `listDrivers`, `getDriver`, `listDepots` | `GET /api/drivers`, `/{id}`, `/depots` |
| `createDriver` | `POST /api/drivers` |
| `updateDriver` | `PUT /api/drivers/{id}` |
| `sendDriverInvitation` | `POST /api/drivers/{id}/invitation` |

Main files in `admin/src/`:

| File | Role |
|---|---|
| `app/dashboard/drivers/page.tsx` | List, details and form, chosen by the URL |
| `app/dashboard/drivers/actions.ts` | Server Actions: create, update, invite |
| `components/drivers/` | Table, filters, form and details |
| `lib/api/driver-queries.ts`, `driver-commands.ts` | Server functions listed above |
| `lib/api/drivers.ts` | Types, request paths and response validation |
| `lib/drivers/driver-form.ts` | Form checks and refusals |
| `lib/drivers/search-params.ts` | Conversion between the URL and the API filters |

## 4. Authorization and Errors

Only the `ADMIN` role can open the page. Each Server Action checks the
session again, because it can be called without the page. The Gateway and
the Driver Service then check the role.

| Situation | Result |
|---|---|
| Invalid value | Message under the field, nothing sent |
| Email or license plate already used | Message under the field, values kept |
| Driver changed in the meantime | Message with `Reload` |
| Driver became `BUSY` | Message, nothing saved |
| No answer to a change | Warns that it may have been saved: never sent twice |
| Unknown driver | Message in the panel, list still usable |

## 5. Validation

### Unit tests

From `admin/`, `npm test` runs 127 tests. Those of the drivers:

| File in `admin/tests/` | Scope | Tests |
|---|---|---:|
| `driver-form.test.mjs` | Form checks, changes and refusals | 12 |
| `drivers.test.mjs` | Request paths and response validation | 11 |
| `driver-search-params.test.mjs` | URL criteria, details and form links | 9 |
| `driver-format.test.mjs` | Labels, activity, load and shift | 5 |
| `driver-notices.test.mjs` | Success and invitation messages | 3 |
| `mock-drivers.test.mjs` | Mock data follows the contract | 3 |

### Integration test

The [driver management test](../../../tests/admin/README.md#admin-driver-management-test)
signs in with real accounts and sends the forms to the running
application. It runs locally, not in the CI.

### Results

| Validation | Services | Result | Evidence |
|---|---|---|---|
| Access, creation, consultation, update, invitation: 17 checks | Real | PASS | [07](../../screenshots/epic-03/us-03-07/07-admin-drivers-integration-tests.png) |
| List | Mock | PASS | [01](../../screenshots/epic-03/us-03-07/01-drivers-list.png) |
| Email already used | Real | PASS | [02](../../screenshots/epic-03/us-03-07/02-add-driver-error.png) |
| Driver created and invited | Real | PASS | [03](../../screenshots/epic-03/us-03-07/03-driver-created.png) |
| Filled form, `Save changes` disabled | Real | PASS | [04](../../screenshots/epic-03/us-03-07/04-edit-driver.png) |
| Conflict between two administrators | Real | PASS | [05](../../screenshots/epic-03/us-03-07/05-edit-driver-conflict.png) |
| Details panel | Real | PASS | [06](../../screenshots/epic-03/us-03-07/06-driver-details.png) |
| Current route of a driver | Mock | PASS | [08](../../screenshots/epic-03/us-03-07/08-driver-current-route.png) |

The [mock](../epic-02/us-02-05-admin-delivery-management.md#5-local-development-with-mock-data)
also serves drivers, in read-only mode.

## 6. Differences from the Specification

| SFD Admin | Current behavior | Reason |
|---|---|---|
| `Users` with two tabs | Direct `Drivers` entry | Client accounts belong to EPIC-08 |
| Vehicle type and capacities in the form | Displayed, not editable | Only `CAR`, 500 kg and 3 m³ |
| Vehicle type filter | Not displayed | Only one type |
| Email under the name in the table | In the details; the search finds it | One line per driver |
| 8 rows per page | 6, 12 or 18 | Same as the deliveries |

## 7. Limitations

- The activity and the load were added in EPIC-04. They are those of the
  last page load: the page does not refresh itself.
- Performance, incidents and suspension belong to EPIC-08, and
  `Live Operations` to EPIC-05.
- Components have no automated test: their browser interactions were
  checked manually.
