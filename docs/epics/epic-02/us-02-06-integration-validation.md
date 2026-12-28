# US-02-06 — Integration Validation

## 1. Objective

Confirm that the delivery domain works as a whole, from the quote in
Flutter to the supervision in Next.js, before EPIC-03 adds messaging.

No new test was needed: the tests of the previous user stories already
cover the acceptance criteria. This page links each criterion to its
evidence.

## 2. Acceptance Criteria

| Criterion | Evidence | Result |
|---|---|---|
| A refused trip creates nothing | `QuoteDeliveryHandlerTest` | PASS |
| A corrected order needs a new quote | `DeliveryQuoteIT`, [manual client journey](us-02-04-flutter-delivery-management.md#4-validation-record--sda-97) | PASS |
| A double confirmation creates one delivery | `DeliveryQuoteIT`, [quote to creation](../../screenshots/epic-02/us-02-07/08-quote-to-creation-tests.png) | PASS |
| A delivery created through the API is visible in Next.js | [Admin integration test](../../screenshots/epic-02/us-02-05/06-admin-integration-tests.png) | PASS |
| A cancellation appears in both applications | [Admin details](../../screenshots/epic-02/us-02-05/07-admin-real-delivery-details.png), [client record](us-02-04-flutter-delivery-management.md#4-validation-record--sda-97) | PASS |
| Commands give the same result after a restart | `DeliveryIdempotencyRecoveryIT`, with new instances on the same Oracle data | PASS |
| The projection can be rebuilt with the same data | `DeliveryCqrsIT`: list, prices, statuses and history are identical | PASS |
| Unauthorized access is refused | `DeliverySecurityIT`, [Gateway responses](../../screenshots/epic-02/us-02-01/06-gateway-delivery-security-responses.png) | PASS |
| The CI passes | [Run of 27 December 2026](https://github.com/MRdrissi/logiflow-platform/actions/runs/52143533541) | PASS |

## 3. Where the Tests Run

| Tests | CI | Local |
|---|---|---|
| Unit tests, lint and builds of the services, Next.js and Flutter | Yes | Yes |
| Security tests of the services | Yes | Yes |
| Oracle integration tests | No | Yes |
| Tests with the running services, in [tests/](../../../tests/) | No | Yes |

The CI has no Oracle database, and simulates the route provider. Run the
local tests before merging a change to the delivery domain. Their commands
are in the documentation of each user story.

## 4. Not Verified

- A restart of the containers, followed by a check of the same delivery,
  has no recorded evidence. The automated tests above cover the same rules.
- The client journey was checked in Brave, not in Edge.
- Android and iOS were not tested.
