# US-03-04 · Automatic assignment

## Assignment flow (SDA-147 and SDA-148)

The delivery service owns the delivery lifecycle. V8 projects assignment IDs and the timeline. The driver service owns capacity and missions. Its V7 builds on the tables of V4 to V6 without redefining them. The migrations run in different schemas.

1. The driver subscriber locks a request by delivery ID. It registers the event ID and buffers gaps by version. A replay cannot propose work twice, including a new message ID for an old version.
2. For a new job it reads candidates under the same driver locks as shift commands. The active account must be AVAILABLE or BUSY. For now the pickup city must match the depot city in Morocco, ignoring case and accents.
3. The selector reserves a time window and publishes a proposal in the dequeue transaction. A pending job with no compatible candidate stays pending and is tried again. No assignment appears in the driver API yet.
4. The delivery subscriber checks the aggregate version, appends the assignment, updates its projection and publishes the result atomically. A cancellation that already won prevents the append.
5. A committed assignment inserts one ASSIGNED row in MISSIONS while the delivery becomes SCHEDULED. Reassignment sets REASSIGNED and REMOVED_AT on the old row and inserts the replacement in one transaction. Cancellation sets CANCELLED and REMOVED_AT. Both changes preserve the original mission, route reference, timestamps and acknowledgement, and delete the stops of the mission.

## Shared contract with US-03-05

Use the V4 fields through MissionStore. STATUS is the removal reason and REMOVED_AT is the event time. A unique index enforces one active mission per delivery. The volume goes to PARCEL_VOLUME_M3, created by V6. Compute volume as the product of three dimensions in cm divided by 1,000,000, using decimal arithmetic. The driver API exposes ASSIGNED for active missions. Only the delivery API uses SCHEDULED.

V5 owns acknowledgement. ASSIGNED and ACKNOWLEDGED both reserve the slot until REMOVED_AT is set. Cancellation and reassignment preserve ACKNOWLEDGED_AT. The delivery subscriber accepts DeliveryAcknowledged on the shared queue without advancing the delivery version. V7 leaves the V5 lifecycle constraint and UQ_MISSIONS_CURRENT unchanged.

ROUTES holds one route per driver and pickup day in Africa/Casablanca. V7 adds ROUTE_ID, the UUID published as `routeId`, and that uniqueness rule. The public RT number comes from the ROUTE_NUMBER sequence and can have gaps. A route is created with its first proposal, so it can exist without stops.

RouteStopWriter keeps ROUTE_STOPS in line with the current missions. Each change recomputes the ranks, DISTANCE_KM and ESTIMATED_ARRIVAL_AT of the stops not completed and increases ROUTE_VERSION. The rows of completed stops are never rewritten. DISTANCE_KM starts from the previous stop, or from the depot for the first one.

ASSIGNMENT_REQUESTS holds pending work and reservations, never a second list of missions.

## Route planning (SDA-149)

InsertionDriverSelection tries the new delivery in the route of each eligible driver, including the proposals not confirmed yet. RoutePlanner tests every place for the pickup and the drop-off. The other stops keep their order, and nothing is inserted before a completed stop.

| Subject | Rule |
|---|---|
| Load | At most 500 kg and 3 m³ on board, checked between stops |
| Time windows | Five minutes of service, finished before the window closes |
| Late route | Stays usable if the new delivery adds no delay |
| Best place | The shortest added driving time |
| Best driver | The shortest added driving time, then the fewest stops, then the UUID |
| Arrival time | Never before the window opens |

Two parcels with overlapping windows can now share a trip. A mission of another day's route still blocks its whole time window. Once the delivery service confirms a mission, it takes the best place even if the route changed meanwhile and a window is missed.

**Road data.** One openrouteservice matrix request returns the distances and durations between all the points. Only coordinates are sent. Durations carry the same 1.5 traffic margin as the quotes. Without a key, after a failure or above 50 points, the service uses the great-circle distance multiplied by 1.3, at 30 km/h, and logs a warning. An assignment never fails because of the provider.

**Limits.** The provider is called while the driver rows are locked, for at most about seven seconds. Arrival times are computed when the route changes, not from a live position. The insertion does not reorder existing stops.

## Withdrawal and departure (SDA-150)

A cancelled mission keeps its row, and its two stops leave the route. The other missions stay, with new ranks, distances and arrival times.

The client can cancel until the driver leaves for the pickup. The Delivery aggregate decides, because both changes need the same next version:

| First change saved | Result |
|---|---|
| Cancellation | The departure is refused, and the stops are removed |
| Departure | The delivery becomes PICKING_UP, and the cancellation gets a 409 |

- `StartPickup` is an internal command. The delivery service publishes `DeliveryPickupStarted`, and the driver service saves the time in `MISSIONS.PICKUP_STARTED_AT` (V8). The read model accepts the new status with V9 of the delivery service.
- After the departure, nothing is inserted before that pickup.
- EPIC-04 must call the command, wait for the answer of the delivery service before showing the departure, check the shift, the acknowledgement and the rank, and add PICKING_UP to the mobile and admin applications.

## No driver available (SDA-151)

AssignmentRetry tries every pending delivery again each minute (`logiflow.assignment.retry-interval`), the earliest pickup first. It uses the same locks and rules as the first attempt, in one transaction for each delivery.

| Situation | Result |
|---|---|
| A driver becomes compatible | The delivery is proposed at the next attempt |
| The client cancels first | The delivery is no longer tried |
| The pickup window closes | The attempts stop and the alert shows a missed pickup for seven days |
| A proposal has no answer | The alert appears once the delivery has waited for five minutes |

- V9 adds WAITING_SINCE and PICKUP_END_AT to ASSIGNMENT_REQUESTS.
- The administrator sees the alert on the dashboard home, from `GET /api/drivers/unassigned-deliveries`. The page shows the state at its last load. There is no email or push notification.
- Known road distances stay in memory, so waiting deliveries do not use up the openrouteservice quota.
- A missed pickup stays Pending for the client, who can cancel it. No status of the contract covers this case.

## Reference scenarios (SDA-152)

ReferenceScenarioTest fixes the results of the heuristic. It uses no network, no database and a fixed clock, so the CI gives the same result on every machine. EPIC-07 can replay the same inputs behind DriverSelection and compare its results.

Common settings: 13 December 2026, start at 08:00, Rabat depot, approximate distances, five minutes of service.

| Place | Latitude, longitude | Place | Latitude, longitude |
|---|---|---|---|
| Hay Riad | 33.957, -6.870 | Souissi | 33.975, -6.830 |
| Agdal | 34.000, -6.848 | Technopolis | 33.987, -6.727 |
| Hassan | 34.023, -6.827 | Salé | 34.038, -6.807 |
| Ocean | 34.027, -6.850 | Témara | 33.927, -6.912 |

| Delivery | Pickup | Drop-off | Weight, volume |
|---|---|---|---|
| 124 | Hay Riad, 09:30 to 10:00 | Salé, 11:00 to 11:30 | 4 kg, 0.02 m³ |
| 125 | Agdal, 09:45 to 10:15 | Technopolis, 10:45 to 11:15 | 2.5 kg, 0.01 m³ |
| 3 | Hassan, 09:30 to 10:00 | Témara, 10:30 to 11:00 | 120 kg, 0.8 m³ |
| 4 | Ocean, 09:30 to 10:30 | Salé, 10:30 to 11:30 | 450 kg, 2 m³ |
| 5 | Souissi, 10:00 to 10:30 | Hassan, 11:00 to 12:00 | 60 kg, 0.4 m³ |
| 6 | Agdal, 10:00 to 11:00 | Témara, 11:00 to 12:30 | 200 kg, 1.5 m³ |
| 7 | Hassan, 13:00 to 14:00 | Agdal, 14:00 to 15:00 | 300 kg, 1 m³ |
| 8 | Ocean, 13:00 to 13:30 | Hay Riad, 13:45 to 14:30 | 250 kg, 1 m³ |
| 9 | Hay Riad, 08:00 to 08:10 | Salé, 09:00 to 09:30 | 1 kg, 0.01 m³ |

**RT-038**, the route of the specifications, contains deliveries 124 and 125. The specifications give the places, the weights and the windows of 125. The coordinates, the volumes and the windows of 124 are assumptions.

| Result | Value |
|---|---|
| Order, whichever delivery arrives first | +124 +125 -125 -124, as in ADM-02-B and DRV-03 |
| Arrivals | 09:30:00, 09:48:31, 10:45:00, 11:14:12 |
| Total | 43.31 km, 5,200 seconds of driving, no delay |
| Third parcel on the same trip as 125 | Accepted at 493.5 kg, refused at 493.501 kg |

**Reference day**: the nine deliveries arrive in the order of the table, for three available drivers.

| Driver | Route |
|---|---|
| 1 | +124 +4 -4 -124 +8 -8 |
| 2 | +125 +5 -125 -5 +7 -7 |
| 3 | +3 +6 -3 -6 |
| None | 9, because the depot is too far for its pickup window |

Baseline for EPIC-07: 8 of 9 deliveries assigned, 97.44 km, 11,700 seconds of driving, no delay and no overload.

## Acceptance criteria

| Criterion | Tests |
|---|---|
| Pickup before drop-off, load under the capacity at each stop | RoutePlannerTest, ReferenceScenarioTest |
| Completed stops never move | RoutePlannerTest, AssignmentIT |
| Same input, same choice | InsertionDriverSelectionTest, ReferenceScenarioTest |
| First change saved wins between cancellation and departure | DeliveryWriteConsistencyIT |
| Without a driver, the delivery stays Pending with an alert | AssignmentIT, AssignmentRetryTest, UnassignedDeliveryControllerTest |
| A replay creates no second assignment | AssignmentIT, AssignmentConcurrencyIT |
| Two deliveries at the same moment never take the same place | AssignmentConcurrencyIT |

The CI has no Oracle database: AssignmentIT, AssignmentConcurrencyIT and DeliveryWriteConsistencyIT run locally before a push.

## Limits of the heuristic

- Deliveries are placed one by one, in their order of arrival. An assigned delivery never changes driver to improve the whole day.
- The existing stops keep their order, so the result can be longer than the optimum.
- A driver only receives pickups in the city of the depot.
- Travel times use a fixed margin, not the real traffic. EPIC-07 brings the optimization and the predicted durations.

## Remaining scope

The Driver body still returns an empty activity and load. The load on board stays at zero until EPIC-04 records the pickups.

An unassigned delivery is shown at once and tried until its pickup window closes. It is never closed automatically: this answers the open question of SDA-151 until the team decides otherwise.

A proposal without an answer after a permanent messaging failure is visible in the alert, but still needs an operator.

## Activation and verification

Set OPENROUTESERVICE_API_KEY in `.env`: Compose now passes it to both services. Deploy both consumers and clients together. Set LOGIFLOW_ASSIGNMENT_ENABLED=true for both services to consume queues. Compose leaves it false by default until rollout, because enabling it will also process existing queued events. Do not enable live consumers against a shared database while running queue integration tests. Rebuilding projections does not publish past events.

Run the unit tests in both Maven projects. Run AssignmentIT, AssignmentConcurrencyIT and MissionIT on a disposable Oracle database with the driver migrations. OpenRouteServiceTravelIT calls the real provider and runs only when the key is in the environment. AssignmentIT exercises the real transaction and mission reader with a mocked proposal publisher. Test the actual two-queue round trip separately on an isolated stack. To check a real assignment by hand, use `tests/driver/driver_missions.py`. Confirm one creation, one assignment, a single mission on replay and preservation of the mission after cancellation. Run Flutter and admin tests before enabling the new status.
