// Synthetic examples from docs/contracts/driver-service/v1.md, sections 6.2–6.12.
const deliveryId = 'a18a512b-7f91-44ac-8f07-c5e29e2db311';

const transferredId = 'b27c613c-80a2-45bd-9f18-d6f30a3ec422';

const driver = <String, dynamic>{
  "id": "5d0c4f0e-3f0b-4a53-9d0e-0b8f5a4c7e21",
  "firstName": "Youssef",
  "lastName": "Test",
  "email": "youssef.test@example.com",
  "phoneNumber": "+212600000003",
  "depot": {
    "code": "SALE",
    "name": "Salé depot",
    "city": "Salé",
    "latitude": 34.0531,
    "longitude": -6.7985,
  },
  "vehicle": {
    "type": "CAR",
    "brand": "Renault",
    "model": "Kangoo",
    "registrationNumber": "41235-A-1",
    "maxWeightKg": 500,
    "maxVolumeM3": 3,
  },
  "accountStatus": "ACTIVE",
  "availability": "OFFLINE",
  "shiftStartedAt": null,
  "activity": null,
  "load": {"parcelCount": 0, "weightKg": 0, "volumeM3": 0},
  "version": 1,
  "createdAt": "2027-01-10T12:00:00Z",
  "updatedAt": "2027-01-10T12:00:00Z",
};

const pickup = <String, dynamic>{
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
};

const destination = <String, dynamic>{
  "address": {
    "street": "Avenue Hassan II",
    "city": "Salé",
    "postalCode": null,
    "countryCode": "MA",
    "latitude": 34.038,
    "longitude": -6.807,
  },
  "timeWindow": {
    "startAt": "2027-01-11T10:45:00Z",
    "endAt": "2027-01-11T11:15:00Z",
  },
};

const mission = <String, dynamic>{
  "deliveryId": deliveryId,
  "reference": "LF-20270110-0042",
  "status": "ASSIGNED",
  "route": {"reference": "RT-038", "date": "2027-01-11"},
  "pickup": pickup,
  "destination": destination,
  "parcel": {"category": "DOCUMENTS", "weightKg": 0.5, "fragile": false},
  "assignedAt": "2027-01-10T12:01:00Z",
  "acknowledgedAt": null,
  "pickupRequestedAt": null,
  "pickupStartedAt": null,
  "dropOffRequestedAt": null,
  "dropOffStartedAt": null,
  "returnRequiredAt": null,
  "nextAttemptAt": null,
  "completedAt": null,
  "removedAt": null,
};

/// Section 6.21, as read by Omar.
const transfer = <String, dynamic>{
  "deliveryId": deliveryId,
  "deliveryReference": "LF-20270110-0042",
  "incidentReference": "INC-014",
  "role": "SENDER",
  "status": "AWAITING_HANDOVER",
  "from": {
    "firstName": "Omar",
    "lastName": "Idrissi",
    "routeReference": "RT-032",
  },
  "to": {"firstName": "Sara", "lastName": "Amrani", "routeReference": "RT-041"},
  "meetingPoint": {
    "street": "Meeting point INC-014",
    "city": "Rabat",
    "postalCode": null,
    "countryCode": "MA",
    "latitude": 34.01,
    "longitude": -6.85,
  },
  "parcel": {"category": "DOCUMENTS", "weightKg": 0.5, "fragile": false},
  "openedAt": "2027-01-11T10:21:00Z",
  "handedOverAt": null,
  "receivedAt": null,
  "resumedAt": null,
};

/// Section 6.25, as read by Omar after the transfer.
const historyDetails = <String, dynamic>{
  "deliveryId": deliveryId,
  "reference": "LF-20270110-0042",
  "outcome": "TRANSFERRED",
  "endedAt": "2027-01-11T10:31:00Z",
  "route": {"reference": "RT-032", "date": "2027-01-11"},
  "pickupCity": "Rabat",
  "destinationCity": "Salé",
  "incidents": [
    {
      "incidentId": "4c1d7e2a-9b35-4f60-8a17-2e6d5c0b9f38",
      "reference": "INC-014",
      "reason": "VEHICLE_BREAKDOWN",
      "reportedAt": "2027-01-11T10:20:00Z",
    },
  ],
  "transfer": {
    "incidentReference": "INC-014",
    "role": "SENDER",
    "from": {
      "firstName": "Omar",
      "lastName": "Idrissi",
      "routeReference": "RT-032",
    },
    "to": {
      "firstName": "Sara",
      "lastName": "Amrani",
      "routeReference": "RT-041",
    },
    "receivedAt": "2027-01-11T10:31:00Z",
  },
};

/// Delivery Service contract, section 6.7, before the departure.
const pickupStep = <String, dynamic>{
  "deliveryId": deliveryId,
  "reference": "LF-20270110-0042",
  "status": "SCHEDULED",
  "arrivedAt": null,
  "collectedAt": null,
  "parcel": {
    "category": "ELECTRONICS",
    "description": "Camera",
    "fragile": true,
    "weightKg": 2.5,
    "lengthCm": 40,
    "widthCm": 30,
    "heightCm": 10,
  },
  "contact": {"fullName": "Amal Test", "phoneNumber": "+212600000001"},
  "instructions": "Call on arrival.",
  "code": null,
};

/// Delivery Service contract, section 6.8, before the departure.
final dropOffStep = <String, dynamic>{
  ...pickupStep,
  "status": "IN_TRANSIT",
  "startedAt": null,
  "verifiedAt": null,
  "deliveredAt": null,
  "contact": {"fullName": "Salma Test", "phoneNumber": "+212600000002"},
  "instructions": null,
};

/// Delivery Service contract, section 6.9, before the departure.
final returnStep = <String, dynamic>{
  ...pickupStep,
  "status": "IN_TRANSIT",
  "requiredAt": "2027-01-11T11:50:00Z",
  "startedAt": null,
  "returnedAt": null,
};

/// Section 6.12: the pickup is done and the drop-off is next.
const startedRoute = <String, dynamic>{
  "reference": "RT-038",
  "date": "2027-01-11",
  "version": 3,
  "completedStops": 1,
  "totalStops": 2,
  "remainingDistanceKm": 8.4,
  "load": {"parcelCount": 1, "weightKg": 0.5, "volumeM3": 0.001536},
  "stops": [
    {
      "rank": 1,
      "type": "PICKUP",
      "status": "COMPLETED",
      "deliveryId": deliveryId,
      "deliveryReference": "LF-20270110-0042",
      "acknowledged": true,
      ...pickup,
      "estimatedArrivalAt": "2027-01-11T10:00:00Z",
      "completedAt": "2027-01-11T10:08:00Z",
    },
    {
      "rank": 2,
      "type": "DROP_OFF",
      "status": "NEXT",
      "deliveryId": deliveryId,
      "deliveryReference": "LF-20270110-0042",
      "acknowledged": true,
      ...destination,
      "estimatedArrivalAt": "2027-01-11T10:58:00Z",
      "completedAt": null,
    },
  ],
};
