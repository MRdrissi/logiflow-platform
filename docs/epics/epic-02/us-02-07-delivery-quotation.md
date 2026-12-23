# US-02-07 — Delivery Pricing and Feasibility

## 1. Objective

Give the client a price in MAD, or the data to correct, before the delivery is confirmed (CLI-02 and CLI-03). The server checks the quote again at creation and keeps the confirmed price.

The [Delivery Service Contract v2](../../contracts/delivery-service/v2.md) defines the exact rules, formats and error codes. This document explains how they are implemented.

## 2. From Quote to Creation

| Step | Quote | Creation |
|---|---|---|
| 1 | Check time windows, category and parcel limits | Replay an identical retry, without checking the quote again |
| 2 | Estimate the trip with openrouteservice | Lock the quote; check its owner, age and use |
| 3 | Check that the trip fits the time windows | Compare the order and the current tariff with the quote |
| 4 | Calculate the price | Check time windows and limits again, with the stored trip |
| 5 | Store the quote | Append `DeliveryCreated` at the quoted price and bind the quote |

A quote creates no delivery and no event. The creation runs in one transaction: a refusal leaves no event and no receipt, and the quote stays unused.

`POST /api/deliveries/quote` is available. The creation is implemented in `CreateDeliveryHandler`; its HTTP endpoint belongs to ST-02-03-04.

## 3. Rules

**Price** = 15 + 3 × km + 1 × billable kg + 10 if fragile, rounded half up to the whole dirham. The billable weight is the greater of the actual weight and length × width × height ÷ 5000.

| Example | Price |
|---|---:|
| 6.4 km, 0.5 kg, 32 × 24 × 2 cm | 35 MAD |
| 14 km, 3 kg, 30 × 20 × 15 cm | 60 MAD |
| Same order, fragile | 70 MAD |
| 10 km, 2 kg, 50 × 40 × 30 cm (12 kg volumetric) | 57 MAD |

| Constraint | Rule |
|---|---|
| Parcel | At most 500 kg, 3 m³ and 170 cm on its longest side |
| Category | `DOCUMENTS`, `BOOKS`, `ELECTRONICS`, `CLOTHING`, `FOOD` or `OTHER` |
| Pickup | Must not start in the past |
| Trip | Leaving when the pickup window opens must allow arrival before the destination window closes |
| Quote | Valid for less than 15 minutes, for one client and one delivery |

These rules apply to quotes and new deliveries only. Replayed events are never checked against them.

## 4. Route Provider

openrouteservice calculates the road distance and duration between the two points.

- **No geocoding.** The client selects both points on a map. Tests with the provider did not locate Moroccan streets reliably ([specs, section 9](../../specs.md#9-geographic-coordinates-strategy)).
- **Traffic margin.** The provider duration is multiplied by 1.5 and rounded up to the minute. This is an estimate, not a measurement.
- **Failure.** A timeout or an unusable answer returns `503 ROUTING_SERVICE_UNAVAILABLE`. No approximate price is given.
- **Key.** Set `OPENROUTESERVICE_API_KEY` in `.env`. Without it the service starts, but quotes are unavailable.

## 5. Implementation

Paths are relative to `com.logiflow.delivery` in `backend/delivery-service`.

| Component | Role |
|---|---|
| `controller/DeliveryQuoteController` | Quote endpoint |
| `controller/ApiExceptionHandler` | Contract error codes, without internal details |
| `application/command/QuoteDeliveryHandler` | Quote steps |
| `application/command/CreateDeliveryHandler` | Creation steps |
| `domain/service/TransportRules`, `DeliveryPricing` | Constraints and price |
| `domain/model/entities/DeliveryQuote` | Ownership, validity, single use and match with the order |
| `infrastructure/routing/OpenRouteServiceEstimator` | Provider client |
| `infrastructure/persistence/JdbcDeliveryQuoteStore` | `DELIVERY_QUOTES` table, created by migration V5 |

**Stored data.** The quote keeps the client ID, the trip, the price and a SHA-256 hash of the order. It stores no name, phone number or address.

**Access.** Only the `CLIENT` role may request a quote. Another client's quote returns the same `QUOTE_INVALID` error as an unknown one.

## 6. Automated Tests

| Test class | Scope | Tests |
|---|---|---:|
| `TransportRulesTest` | Time windows, category and parcel limits | 15 |
| `DeliveryPricingTest` | Reference prices, rounding, volumetric weight | 11 |
| `RouteEstimateTest` | Distance and duration rounding | 5 |
| `DeliveryQuoteTest` | Expiry, ownership, changed order or tariff | 4 |
| `OpenRouteServiceEstimatorTest` | Simulated provider: answers, failures, timeout | 17 |
| `QuoteDeliveryHandlerTest` | Quote steps and refusals | 4 |
| `CreateDeliveryHandlerTest` | Quote to creation, changed orders, double submission | 8 |
| `DeliveryQuoteControllerTest` | JSON format and error codes | 13 |
| `DeliverySecurityIT` | Roles and tokens, including the quote endpoint | 18 |
| `DeliveryQuoteIT` | Oracle: storage, single use under concurrency, retries | 7 |
| `OpenRouteServiceEstimatorIT` | Real provider, skipped without a key | 1 |

The CI runs every class except the last two. Run them locally as described in [US-02-02](us-02-02-delivery-event-sourcing.md#7-automated-tests).

A real quote through the Gateway can be checked with the [delivery test script](../../../tests/delivery/README.md#real-quote).

## 7. Validation Results

| Validation | Result | Evidence |
|---|---|---|
| Real trip from Rabat to Salé | PASS | [02](../../screenshots/epic-02/us-02-07/02-openrouteservice-real-trip.png) |
| Transport rules | PASS | [03](../../screenshots/epic-02/us-02-07/03-transport-rules-unit-tests.png) |
| Pricing | PASS | [04](../../screenshots/epic-02/us-02-07/04-delivery-pricing-unit-tests.png) |
| Real quote through the Gateway: 32 MAD, 5.6 km, 11 min | PASS | [07](../../screenshots/epic-02/us-02-07/07-delivery-quote-gateway.png) |
| Refusals: category, weight, `ADMIN` role | PASS | [07](../../screenshots/epic-02/us-02-07/07-delivery-quote-gateway.png) |
| Quote to creation, single event after a double submission | PASS | [08](../../screenshots/epic-02/us-02-07/08-quote-to-creation-tests.png) |

## 8. Limitations

- `POST /api/deliveries` is not exposed yet, so the creation is tested without HTTP.
- CLI-02 must provide a map to select both points.
- A feasible trip does not mean that a courier is available.
- Changing a tariff or a limit requires a new version of the service.
- Expired quotes stay in the database. No cleanup is implemented.
