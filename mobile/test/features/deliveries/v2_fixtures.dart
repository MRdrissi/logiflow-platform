// Synthetic examples from docs/contracts/delivery-service/v2.md, sections 6.1–6.6.
const id = 'a18a512b-7f91-44ac-8f07-c5e29e2db311';

const draft = <String, dynamic>{
  "pickup": {
    "contact": {"fullName": "Amal Test", "phoneNumber": "+212600000001"},
    "address": {
      "street": "Avenue Mohammed V",
      "city": "Rabat",
      "postalCode": "10000",
      "countryCode": "MA",
      "latitude": 34.016,
      "longitude": -6.835,
    },
    "timeWindow": {
      "startAt": "2027-01-11T09:45:00Z",
      "endAt": "2027-01-11T10:15:00Z",
    },
    "instructions": "Call before arrival",
  },
  "destination": {
    "contact": {"fullName": "Sami Test", "phoneNumber": "+212600000002"},
    "address": {
      "street": "Avenue Hassan II",
      "city": "Salé",
      "postalCode": "11000",
      "countryCode": "MA",
      "latitude": 34.038,
      "longitude": -6.807,
    },
    "timeWindow": {
      "startAt": "2027-01-11T10:45:00Z",
      "endAt": "2027-01-11T11:15:00Z",
    },
    "instructions": null,
  },
  "parcel": {
    "category": "DOCUMENTS",
    "description": "Signed documents",
    "fragile": false,
    "weightKg": 0.5,
    "lengthCm": 32,
    "widthCm": 24,
    "heightCm": 2,
  },
};

const quote = <String, dynamic>{
  "quoteId": "09cb28f9-56af-4847-9286-21450964b61a",
  "price": {"amount": 35, "currency": "MAD"},
  "distanceKm": 6.4,
  "estimatedDurationMinutes": 24,
};

const notFeasible = <String, dynamic>{
  "status": 422,
  "code": "DELIVERY_NOT_FEASIBLE",
  "message": "The route cannot fit the selected time windows.",
  "path": "/api/deliveries/quote",
  "timestamp": "2027-01-10T11:58:00Z",
};

const confirmation = <String, dynamic>{
  ...draft,
  "quoteId": "09cb28f9-56af-4847-9286-21450964b61a",
};

const requested = <String, dynamic>{
  ...draft,
  "id": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
  "reference": "LF-20270110-0042",
  "clientId": "915fdde0-75ed-41d3-8884-bc9fa540312e",
  "price": {"amount": 35, "currency": "MAD"},
  "status": "REQUESTED",
  "cancellation": null,
  "version": 1,
  "createdAt": "2027-01-10T12:00:00Z",
  "updatedAt": "2027-01-10T12:00:00Z",
};

final scheduled = <String, dynamic>{
  ...requested,
  "status": "SCHEDULED",
  "version": 2,
  "updatedAt": "2027-01-10T12:01:00Z",
  "assignment": {
    "driverId": "5d0c4f0e-3f0b-4a53-9d0e-0b8f5a4c7e21",
    "routeId": "7e0a1c52-0b8d-4f5e-9a41-3c6d2b9f8e10",
  },
  "driver": {
    "name": "Youssef A.",
    "phoneNumber": "+212600000004",
    "vehicle": "Renault Kangoo",
  },
};

final pickingUp = <String, dynamic>{
  ...scheduled,
  "status": "PICKING_UP",
  "version": 3,
  "updatedAt": "2027-01-11T09:20:00Z",
};

final inTransit = <String, dynamic>{
  ...pickingUp,
  "status": "IN_TRANSIT",
  "version": 5,
  "updatedAt": "2027-01-11T10:08:00Z",
};

/// The assignment and the contact end with the handover.
final delivered = <String, dynamic>{
  ...inTransit,
  "status": "DELIVERED",
  "version": 9,
  "updatedAt": "2027-01-11T11:02:00Z",
  "assignment": null,
  "driver": null,
};

final failed = <String, dynamic>{...delivered, "status": "FAILED"};

const emptyPage = <String, dynamic>{
  "content": [],
  "page": 0,
  "size": 2,
  "totalElements": 0,
  "totalPages": 0,
};

final page = <String, dynamic>{
  ...emptyPage,
  'content': [requested],
  'totalElements': 1,
  'totalPages': 1,
};

const cancellation = <String, dynamic>{
  "expectedVersion": 1,
  "reason": "OTHER",
  "comment": "The recipient is unavailable.",
};

final cancelled = <String, dynamic>{
  ...requested,
  "status": "CANCELLED",
  "cancellation": {
    "reason": "OTHER",
    "comment": "The recipient is unavailable.",
  },
  "version": 2,
  "updatedAt": "2027-01-10T12:15:00Z",
};

const conflict = <String, dynamic>{
  "status": 409,
  "code": "VERSION_CONFLICT",
  "message": "The delivery has changed. Refresh its details.",
  "path": "/api/deliveries/a18a512b-7f91-44ac-8f07-c5e29e2db311/cancel",
  "timestamp": "2027-01-10T12:15:01Z",
};

const history = <String, dynamic>{
  "deliveryId": "a18a512b-7f91-44ac-8f07-c5e29e2db311",
  "events": [
    {
      "type": "DeliveryCancelled",
      "status": "CANCELLED",
      "version": 2,
      "occurredAt": "2027-01-10T12:15:00Z",
    },
    {
      "type": "DeliveryCreated",
      "status": "REQUESTED",
      "version": 1,
      "occurredAt": "2027-01-10T12:00:00Z",
    },
  ],
};
