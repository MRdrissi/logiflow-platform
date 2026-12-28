# US-03-04 · Automatic assignment

## SDA-147 and SDA-148

The delivery service owns the delivery lifecycle. V8 projects assignment IDs and the timeline. The driver service owns capacity and missions. Its V7 builds on the tables of V4 to V6 without redefining them. The migrations run in different schemas.

1. The driver subscriber locks a request by delivery ID. It registers the event ID and buffers gaps by version. A replay cannot propose work twice, including a new message ID for an old version.
2. For a new job it reads candidates under the same driver locks as shift commands. The active account must be AVAILABLE or BUSY. For now the pickup city must match the depot city in Morocco, ignoring case and accents.
3. The selector reserves a time window and publishes a proposal in the dequeue transaction. A pending job with no compatible candidate remains available for SDA-151. No assignment appears in the driver API yet.
4. The delivery subscriber checks the aggregate version, appends the assignment, updates its projection and publishes the result atomically. A cancellation that already won prevents the append.
5. A committed assignment inserts one ASSIGNED row in MISSIONS while the delivery becomes SCHEDULED. Reassignment sets REASSIGNED and REMOVED_AT on the old row and inserts the replacement in one transaction. Cancellation sets CANCELLED and REMOVED_AT. Both changes preserve the original mission, route reference, timestamps and acknowledgement, and delete the stops of the mission.

## Shared contract with US-03-05

Use the V4 fields through MissionStore. STATUS is the removal reason and REMOVED_AT is the event time. A unique index enforces one active mission per delivery. The volume goes to PARCEL_VOLUME_M3, created by V6. Compute volume as the product of three dimensions in cm divided by 1,000,000, using decimal arithmetic. The driver API exposes ASSIGNED for active missions. Only the delivery API uses SCHEDULED.

V5 owns acknowledgement. ASSIGNED and ACKNOWLEDGED both reserve the slot until REMOVED_AT is set. Cancellation and reassignment preserve ACKNOWLEDGED_AT. The delivery subscriber accepts DeliveryAcknowledged on the shared queue without advancing the delivery version. V7 leaves the V5 lifecycle constraint and UQ_MISSIONS_CURRENT unchanged.

ROUTES holds one route per driver and pickup day in Africa/Casablanca. V7 adds ROUTE_ID, the UUID published as `routeId`, and that uniqueness rule. The public RT number comes from the ROUTE_NUMBER sequence and can have gaps. A route is created with its first proposal, so it can exist without stops.

RouteStopWriter keeps ROUTE_STOPS in line with the current missions. Each confirmed mission adds a pickup directly followed by its drop-off, placed by pickup time and never before a completed stop. Each change recomputes the ranks and DISTANCE_KM and increases ROUTE_VERSION. DISTANCE_KM starts from the previous stop, or from the depot for the first one. It is a straight-line distance for now, lower than the road distance. ESTIMATED_ARRIVAL_AT stays null.

 ASSIGNMENT_REQUESTS holds pending work and reservations, never a second list of missions.

## Selection assumptions and remaining scope

WindowDriverSelection is replaceable via DriverSelection. It checks 500 kg and 3 m³ inclusively, accounts for reserved and confirmed windows, and excludes overlapping windows even if carrying both parcels might be possible. Travel is estimated at 30 km/h over great-circle distance with five minutes at each stop. These are provisional engineering assumptions. The earliest feasible completion wins, then the fewest reservations, then the lexical UUID. There is no route optimizer or live vehicle position in this version.

SDA-149 replaces the simple stop order with route insertion, road distances, arrival estimates and load calculations between stops. SDA-150 covers the race between a withdrawal and the departure. The deletion of the stops of a withdrawn mission is already done. SDA-151 adds automatic retry and alerts. Stalled proposals after permanent messaging failures require operational review.

## Activation and verification

Deploy both consumers and clients together. Set LOGIFLOW_ASSIGNMENT_ENABLED=true for both services to consume queues. Compose leaves it false by default until rollout, because enabling it will also process existing queued events. Do not enable live consumers against a shared database while running queue integration tests. Rebuilding projections does not publish past events.

Run the unit tests in both Maven projects. Run AssignmentIT and MissionIT on a disposable Oracle database with the driver migrations. AssignmentIT exercises the real transaction and mission reader with a mocked proposal publisher. Test the actual two-queue round trip separately on an isolated stack. Confirm one creation, one assignment, a single mission on replay and preservation of the mission after cancellation. Run Flutter and admin tests before enabling the new status.
