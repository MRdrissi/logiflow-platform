typedef Json = Map<String, dynamic>;

String utcInstant(DateTime time) =>
    time.toUtc().toIso8601String().replaceFirst('.000Z', 'Z');

DateTime parseInstant(String value) {
  final instant = DateTime.parse(value);
  if (!instant.isUtc) throw const FormatException('Missing time zone');
  return instant;
}

class Contact {
  final String fullName;
  final String phoneNumber;

  const Contact({required this.fullName, required this.phoneNumber});

  factory Contact.fromJson(Json json) => Contact(
    fullName: json['fullName'] as String,
    phoneNumber: json['phoneNumber'] as String,
  );

  Json toJson() => {'fullName': fullName, 'phoneNumber': phoneNumber};
}

class DeliveryAddress {
  final String street;
  final String city;
  final String? postalCode;
  final String countryCode;
  final double? latitude;
  final double? longitude;

  const DeliveryAddress({
    required this.street,
    required this.city,
    this.postalCode,
    required this.countryCode,
    required this.latitude,
    required this.longitude,
  });

  factory DeliveryAddress.fromJson(Json json) => DeliveryAddress(
    // The server no longer gives the street of a past mission to its driver.
    street: json['street'] as String? ?? '',
    city: json['city'] as String,
    postalCode: json['postalCode'] as String?,
    countryCode: json['countryCode'] as String,
    latitude: (json['latitude'] as num?)?.toDouble(),
    longitude: (json['longitude'] as num?)?.toDouble(),
  );

  Json toJson() {
    final lat = latitude;
    final lon = longitude;
    if (lat == null || lon == null || !(lat.abs() <= 90 && lon.abs() <= 180)) {
      throw ArgumentError('Select a valid map location');
    }
    return {
      'street': street,
      'city': city,
      'postalCode': postalCode,
      'countryCode': countryCode,
      'latitude': lat,
      'longitude': lon,
    };
  }
}

class TimeWindow {
  final DateTime startAt;
  final DateTime endAt;

  TimeWindow({required this.startAt, required this.endAt}) {
    if (endAt.difference(startAt) != const Duration(minutes: 30)) {
      throw const FormatException('Expected a 30-minute time window');
    }
  }

  factory TimeWindow.around(DateTime center) => TimeWindow(
    startAt: center.subtract(const Duration(minutes: 15)),
    endAt: center.add(const Duration(minutes: 15)),
  );

  /// The window of a stop, as the system planned it. A return lasts until the
  /// end of the day, and a transfer until its next stop.
  TimeWindow.ofStop(Json json)
    : startAt = parseInstant(json['startAt'] as String),
      endAt = parseInstant(json['endAt'] as String) {
    if (endAt.isBefore(startAt)) {
      throw const FormatException('Expected an end after the start');
    }
  }

  factory TimeWindow.fromJson(Json json) => TimeWindow(
    startAt: parseInstant(json['startAt'] as String),
    endAt: parseInstant(json['endAt'] as String),
  );

  Json toJson() => {'startAt': utcInstant(startAt), 'endAt': utcInstant(endAt)};
}

class DeliveryPoint {
  final Contact contact;
  final DeliveryAddress address;
  final TimeWindow timeWindow;
  final String? instructions;

  const DeliveryPoint({
    required this.contact,
    required this.address,
    required this.timeWindow,
    this.instructions,
  });

  factory DeliveryPoint.fromJson(Json json) => DeliveryPoint(
    contact: Contact.fromJson(json['contact'] as Json),
    address: DeliveryAddress.fromJson(json['address'] as Json),
    timeWindow: TimeWindow.fromJson(json['timeWindow'] as Json),
    instructions: json['instructions'] as String?,
  );

  Json toJson() => {
    'contact': contact.toJson(),
    'address': address.toJson(),
    'timeWindow': timeWindow.toJson(),
    'instructions': instructions,
  };
}

enum ParcelCategory { documents, books, electronics, clothing, food, other }

class Parcel {
  final ParcelCategory category;
  final String description;
  final bool fragile;
  final double weightKg;
  final double lengthCm;
  final double widthCm;
  final double heightCm;

  const Parcel({
    required this.category,
    required this.description,
    required this.fragile,
    required this.weightKg,
    required this.lengthCm,
    required this.widthCm,
    required this.heightCm,
  });

  factory Parcel.fromJson(Json json) => Parcel(
    category: ParcelCategory.values.byName(
      (json['category'] as String).toLowerCase(),
    ),
    description: json['description'] as String,
    fragile: json['fragile'] as bool,
    weightKg: (json['weightKg'] as num).toDouble(),
    lengthCm: (json['lengthCm'] as num).toDouble(),
    widthCm: (json['widthCm'] as num).toDouble(),
    heightCm: (json['heightCm'] as num).toDouble(),
  );

  Json toJson() {
    if ([
      weightKg,
      lengthCm,
      widthCm,
      heightCm,
    ].any((n) => !n.isFinite || n <= 0)) {
      throw ArgumentError('Parcel measurements must be positive');
    }
    return {
      'category': category.name.toUpperCase(),
      'description': description,
      'fragile': fragile,
      'weightKg': weightKg,
      'lengthCm': lengthCm,
      'widthCm': widthCm,
      'heightCm': heightCm,
    };
  }
}

/// Only client-owned inputs can be quoted and confirmed.
class DeliveryDraft {
  final DeliveryPoint pickup;
  final DeliveryPoint destination;
  final Parcel parcel;

  const DeliveryDraft({
    required this.pickup,
    required this.destination,
    required this.parcel,
  });

  factory DeliveryDraft.fromJson(Json json) => DeliveryDraft(
    pickup: DeliveryPoint.fromJson(json['pickup'] as Json),
    destination: DeliveryPoint.fromJson(json['destination'] as Json),
    parcel: Parcel.fromJson(json['parcel'] as Json),
  );

  Json toJson() => {
    'pickup': pickup.toJson(),
    'destination': destination.toJson(),
    'parcel': parcel.toJson(),
  };
}
